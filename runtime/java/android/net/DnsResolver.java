// android.net.DnsResolver
//
// The API 29+ async DNS API. AOSP resolves via the system resolver; we back it
// with the host JDK InetAddress resolver on a background thread, posting
// results/errors to the supplied Executor + Callback. The address queries ignore
// the Network and resolve as the host does; a raw query goes to the network's DNS
// servers, as netd's resolver sends it: UDP, and TCP for an answer cut short.
// Mirrors frameworks/base/core/java/android/net/DnsResolver.java public API.
package android.net;

import android.os.CancellationSignal;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.concurrent.ThreadLocalRandom;

public final class DnsResolver {

    public static final int CLASS_IN = 1;

    public static final int TYPE_A = 1;
    public static final int TYPE_AAAA = 28;

    public static final int FLAG_EMPTY = 0;
    public static final int FLAG_NO_RETRY = 1;
    public static final int FLAG_NO_CACHE_STORE = 2;
    public static final int FLAG_NO_CACHE_LOOKUP = 4;

    public static final int ERROR_PARSE = 0;
    public static final int ERROR_SYSTEM = 1;

    private static final DnsResolver INSTANCE = new DnsResolver();

    private DnsResolver() {}

    public static DnsResolver getInstance() { return INSTANCE; }

    /** AOSP (@hide): a raw answer; AOSP's NetworkUtils (lib/aosp-app.jar) names the type. */
    public static final class DnsResponse {
        public final byte[] answerbuf;
        public final int rcode;

        public DnsResponse(byte[] answerbuf, int rcode) {
            this.answerbuf = answerbuf;
            this.rcode = rcode;
        }
    }

    public interface Callback<T> {
        void onAnswer(T answer, int rcode);
        void onError(DnsException error);
    }

    public static class DnsException extends Exception {
        public final int code;
        public DnsException(int code, Throwable cause) { super(cause); this.code = code; }
    }

    /** AOSP query(network, domain, flags, executor, cancellationSignal, callback)
     *  -> List<InetAddress>. We resolve via the JDK resolver off-thread. */
    public void query(Network network, String domain, int flags, Executor executor,
            CancellationSignal cancellationSignal, Callback<? super List<InetAddress>> callback) {
        run(executor, cancellationSignal, callback, () -> {
            callbackAnswer(executor, cancellationSignal, callback, Arrays.asList(InetAddress.getAllByName(domain)));
        });
    }

    /** The addresses of one type: TYPE_A or TYPE_AAAA. */
    public void query(Network network, String domain, int nsType, int flags, Executor executor,
            CancellationSignal cancellationSignal, Callback<? super List<InetAddress>> callback) {
        run(executor, cancellationSignal, callback, () -> {
            List<InetAddress> ofType = new ArrayList<>();
            for (InetAddress a : InetAddress.getAllByName(domain)) {
                if ((a instanceof Inet6Address) == (nsType == TYPE_AAAA)) ofType.add(a);
            }
            callbackAnswer(executor, cancellationSignal, callback, ofType);
        });
    }

    /** AOSP: a question of any type and class; the callback gets the server's whole message. */
    public void rawQuery(Network network, String domain, int nsClass, int nsType, int flags, Executor executor,
            CancellationSignal cancellationSignal, Callback<? super byte[]> callback) {
        final byte[] query;
        try {
            query = question(domain, nsClass, nsType);
        } catch (IOException e) {
            executor.execute(() -> callback.onError(new DnsException(ERROR_SYSTEM, e)));
            return;
        }
        rawQuery(network, query, flags, executor, cancellationSignal, callback);
    }

    public void rawQuery(Network network, byte[] query, int flags, Executor executor,
            CancellationSignal cancellationSignal, Callback<? super byte[]> callback) {
        run(executor, cancellationSignal, callback, () -> {
            byte[] answer = ask(network, query, (flags & FLAG_NO_RETRY) != 0);
            executor.execute(() -> {
                if (!canceled(cancellationSignal)) callback.onAnswer(answer, answer[3] & 0xF);
            });
        });
    }

    private interface Work {
        void run() throws IOException;
    }

    /** The work on a thread of its own, its failure told on the executor; nothing once cancelled. */
    private static void run(Executor executor, CancellationSignal signal, Callback<?> callback, Work work) {
        if (canceled(signal)) return;
        Thread t = new Thread(() -> {
            try {
                work.run();
            } catch (IOException e) {
                executor.execute(() -> {
                    if (!canceled(signal)) callback.onError(new DnsException(ERROR_SYSTEM, e));
                });
            }
        }, "DnsResolver");
        t.setDaemon(true);
        t.start();
    }

    private static void callbackAnswer(Executor executor, CancellationSignal signal,
            Callback<? super List<InetAddress>> callback, List<InetAddress> answer) {
        executor.execute(() -> {
            if (!canceled(signal)) callback.onAnswer(answer, 0 /* NOERROR */);
        });
    }

    private static boolean canceled(CancellationSignal signal) { return signal != null && signal.isCanceled(); }

    /** A DNS message that asks one question, with recursion (RFC 1035, 4.1). */
    static byte[] question(String domain, int nsClass, int nsType) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(bytes);
        out.writeShort(ThreadLocalRandom.current().nextInt(1 << 16));
        out.writeShort(0x0100);  // RD
        out.writeShort(1);
        out.writeShort(0);
        out.writeShort(0);
        out.writeShort(0);
        String name = domain.endsWith(".") ? domain.substring(0, domain.length() - 1) : domain;
        for (String label : name.isEmpty() ? new String[0] : name.split("\\.", -1)) {
            byte[] b = label.getBytes(StandardCharsets.UTF_8);
            if (b.length == 0 || b.length > 63) throw new IOException("not a domain name: " + domain);
            out.writeByte(b.length);
            out.write(b);
        }
        out.writeByte(0);
        if (bytes.size() > 12 + 255) throw new IOException("not a domain name: " + domain);
        out.writeShort(nsType);
        out.writeShort(nsClass);
        return bytes.toByteArray();
    }

    private static byte[] ask(Network network, byte[] query, boolean once) throws IOException {
        if (query.length < 12) throw new IOException("not a DNS message");
        LinkProperties lp = new ConnectivityManager().getLinkProperties(network);
        List<InetAddress> servers = lp == null ? new ArrayList<>() : lp.getDnsServers();
        IOException last = new IOException("the network has no DNS server");
        for (int round = 0; round < (once ? 1 : 2); round++) {
            for (InetAddress server : servers) {
                try {
                    return ask(network, new InetSocketAddress(server, 53), query);
                } catch (IOException e) {
                    last = e;
                }
                if (once) throw last;
            }
        }
        throw last;
    }

    /** One server's answer to the query, five seconds given to it as netd's resolver does. */
    static byte[] ask(Network network, InetSocketAddress server, byte[] query) throws IOException {
        try (DatagramSocket udp = new DatagramSocket()) {
            if (network != null) network.bindSocket(udp);
            udp.connect(server);
            udp.send(new DatagramPacket(query, query.length));
            DatagramPacket in = new DatagramPacket(new byte[8192], 8192);
            final long until = System.nanoTime() + 5_000_000_000L;
            do {
                long left = (until - System.nanoTime()) / 1_000_000;
                if (left <= 0) throw new SocketTimeoutException("no answer from " + server);
                udp.setSoTimeout((int) left);
                in.setLength(8192);
                udp.receive(in);
            } while (!answers(in.getData(), in.getLength(), query));
            if ((in.getData()[2] & 0x02) == 0) return Arrays.copyOf(in.getData(), in.getLength());
        }
        try (Socket tcp = new Socket()) {  // TC: the answer did not fit
            if (network != null) network.bindSocket(tcp);
            tcp.connect(server, 5000);
            tcp.setSoTimeout(5000);
            DataOutputStream out = new DataOutputStream(tcp.getOutputStream());
            byte[] framed = new byte[query.length + 2];
            framed[0] = (byte) (query.length >> 8);
            framed[1] = (byte) query.length;
            System.arraycopy(query, 0, framed, 2, query.length);
            out.write(framed);
            DataInputStream in = new DataInputStream(tcp.getInputStream());
            byte[] answer = new byte[in.readUnsignedShort()];
            in.readFully(answer);
            if (!answers(answer, answer.length, query)) throw new IOException("not an answer from " + server);
            return answer;
        }
    }

    private static boolean answers(byte[] message, int length, byte[] query) {
        return length >= 12 && message[0] == query[0] && message[1] == query[1] && (message[2] & 0x80) != 0;
    }
}
