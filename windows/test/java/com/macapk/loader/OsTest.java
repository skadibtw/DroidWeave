// OsTest -- android.system.Os's calls on the shim's own functions (com.macapk.loader.OsCalls), as an app
// makes them: files by name and by descriptor, a pipe through Os and through java.io's streams, poll,
// shared memory, TCP, UDP and AF_UNIX sockets with their addresses and options, names, the process and its
// user; what each refuses, with the errno an app is given; and libcore's Os, which answers the same.
//
//   winapk-runtime --java-test <class path> com.macapk.loader.OsTest <scratch dir>
//
// Prints PASS/FAIL per check and "ALL PASSED" at the end; exits 1 on a failure.
package com.macapk.loader;

import static android.system.OsConstants.*;

import android.system.ErrnoException;
import android.system.GaiException;
import android.system.Int32Ref;
import android.system.Int64Ref;
import android.system.Os;
import android.system.StructAddrinfo;
import android.system.StructCapUserData;
import android.system.StructCapUserHeader;
import android.system.StructCmsghdr;
import android.system.StructIfaddrs;
import android.system.StructLinger;
import android.system.StructMsghdr;
import android.system.StructPasswd;
import android.system.StructPollfd;
import android.system.StructRlimit;
import android.system.StructTimeval;
import android.system.UnixSocketAddress;
import java.io.File;
import java.io.FileDescriptor;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Objects;
import java.util.concurrent.Callable;

public class OsTest {
    static int failures;

    static void eq(String name, Object want, Object got) {
        boolean ok = Objects.equals(want, got);
        System.out.println((ok ? "PASS " : "FAIL ") + name + " (want " + want + ", got " + got + ")");
        if (!ok) failures++;
    }

    interface Call { void run() throws Exception; }

    /** What `c` throws: an ErrnoException as "function errno", another as "Class: message"; "done" for none. */
    static Object outcome(Call c) {
        try {
            c.run();
            return "done";
        } catch (ErrnoException e) {
            return e.getMessage().substring(0, e.getMessage().indexOf(' ')) + " " + errnoName(e.errno);
        } catch (Throwable t) {
            return t.getClass().getSimpleName() + ": " + t.getMessage();
        }
    }

    static byte[] bytes(String s) { return s.getBytes(StandardCharsets.UTF_8); }
    static String text(byte[] b, int n) { return new String(b, 0, Math.max(0, n), StandardCharsets.UTF_8); }

    static StructPollfd polled(FileDescriptor fd, int events) {
        StructPollfd p = new StructPollfd();
        p.fd = fd;
        p.events = (short) events;
        return p;
    }

    static void files(File dir) throws Exception {
        File f = new File(dir, "os.txt");
        String path = f.getPath();
        Files.deleteIfExists(f.toPath());
        eq("access of no file", "access ENOENT", outcome(() -> Os.access(path, F_OK)));
        FileDescriptor fd = Os.open(path, O_RDWR | O_CREAT, 0600);
        eq("access", true, Os.access(path, R_OK | W_OK));
        eq("isatty of a file", false, Os.isatty(fd));

        Object[] parts = {bytes("xhello"), ByteBuffer.allocateDirect(6).put(bytes(" world"))};
        eq("writev", 11, Os.writev(fd, parts, new int[] {1, 0}, new int[] {5, 6}));
        ByteBuffer direct = ByteBuffer.allocateDirect(8);
        direct.position(1).limit(6);
        eq("pread to a direct buffer", 5, Os.pread(fd, direct, 6));
        eq("pread moves the buffer", 6, direct.position());
        eq("pread's bytes", (byte) 'w', direct.get(1));
        ByteBuffer heap = ByteBuffer.wrap(bytes("..HELLO"), 2, 5).slice();
        eq("pwrite from an array's slice", 5, Os.pwrite(fd, heap, 0));
        eq("pwrite moves the buffer", 5, heap.position());
        eq("the descriptor's position", 11L, Os.lseek(fd, 0, SEEK_CUR));
        Os.lseek(fd, 0, SEEK_SET);
        byte[] a = new byte[7];
        ByteBuffer b = ByteBuffer.allocateDirect(20);
        eq("readv", 11, Os.readv(fd, new Object[] {a, b}, new int[] {1, 2}, new int[] {6, 18}));
        eq("readv's first", "\0HELLO ", text(a, 7));
        eq("readv's second", (byte) 'd', b.get(6));
        eq("pread past the end", 0, Os.pread(fd, ByteBuffer.allocate(4), 100));

        eq("fcntl F_GETFL", O_RDWR, Os.fcntlVoid(fd, F_GETFL) & O_ACCMODE);
        Os.fcntlInt(fd, F_SETFD, FD_CLOEXEC);
        eq("fcntl F_SETFD", FD_CLOEXEC, Os.fcntlVoid(fd, F_GETFD));
        eq("fcntl of no descriptor", "fcntl EBADF", outcome(() -> Os.fcntlVoid(new FileDescriptor(), F_GETFL)));

        long at = Os.mmap(0, 4096, PROT_READ | PROT_WRITE, MAP_SHARED, fd, 0);
        eq("mmap", "HELLO world", text(copyOf(at, 11), 11));
        NativeOs.memoryAt(at, 1).put(0, (byte) 'J');
        Os.msync(at, 4096, MS_SYNC);
        eq("a shared mapping's write", 1, Os.pread(fd, ByteBuffer.wrap(a, 0, 1), 0));
        eq("in the file", (byte) 'J', a[0]);
        byte[] resident = new byte[1];
        Os.mincore(at, 4096, resident);
        eq("mincore", 1, resident[0] & 1);
        Os.munmap(at, 4096);
        long memory = Os.mmap(0, 65536, PROT_READ | PROT_WRITE, MAP_PRIVATE | MAP_ANONYMOUS, null, 0);
        eq("anonymous memory", (byte) 0, NativeOs.memoryAt(memory, 65536).get(65535));
        eq("mlock", "done", outcome(() -> { Os.mlock(memory, 4096); Os.munlock(memory, 4096); }));
        Os.munmap(memory, 65536);
        eq("mmap of no length", "mmap EINVAL",
                outcome(() -> Os.mmap(0, 0, PROT_READ, MAP_PRIVATE | MAP_ANONYMOUS, null, 0)));

        File to = new File(dir, "os-copy.txt");
        FileDescriptor out = Os.open(to.getPath(), O_RDWR | O_CREAT | O_TRUNC, 0600);
        Int64Ref offset = new Int64Ref(6);
        eq("sendfile", 5L, Os.sendfile(out, fd, offset, 100));
        eq("sendfile's offset", 11L, offset.value);
        Os.close(out);
        eq("what it copied", "world", Files.readString(to.toPath()));
        Os.close(fd);

        // A file's streams are the JDK's, on Os's descriptor too.
        try (FileOutputStream more = new FileOutputStream(to, true)) {
            more.write('!');
            more.write(bytes("?end"), 1, 3);
        }
        FileDescriptor again = Os.open(to.getPath(), O_RDONLY, 0);
        FileInputStream in = new FileInputStream(again);
        eq("a file's stream", "w 8 2 l", (char) in.read() + " " + in.available() + " " + in.skip(2) + " "
                + (char) in.read());
        eq("to its end", "d!end", text(in.readAllBytes(), 5));
        in.close();
        eq("closed", "IOException: Stream Closed", outcome(in::read));
        Os.close(again);

        File hard = new File(dir, "os-link.txt");
        Files.deleteIfExists(hard.toPath());
        Object linked = outcome(() -> Os.link(path, hard.getPath()));
        eq("link", "done", linked);
        eq("the link's bytes", "JELLO world", Files.readString(hard.toPath()));
        eq("link over a file", "link EEXIST", outcome(() -> Os.link(path, hard.getPath())));
        String real = Os.realpath(new File(dir, "../" + dir.getName() + "/os.txt").getPath());
        eq("realpath", true, real.endsWith("os.txt") && !real.contains(".."));
        eq("realpath of no file", "realpath ENOENT", outcome(() -> Os.realpath(path + ".none")));

        eq("umask", "Invalid umask: 4096", ((String) outcome(() -> Os.umask(010000))).substring(26));
        int mask = Os.umask(022);
        eq("umask is a mask", true, (mask & ~0777) == 0);
        // No extended attribute is kept: the file system of a phone without them says the same.
        eq("setxattr", "setxattr EOPNOTSUPP", unsupported(outcome(() -> Os.setxattr(path, "user.x", bytes("1"), 0))));
        eq("getxattr", "getxattr EOPNOTSUPP", unsupported(outcome(() -> Os.getxattr(path, "user.x"))));
    }

    static Object unsupported(Object outcome) { return outcome.toString().replace("ENOTSUP", "EOPNOTSUPP"); }

    static byte[] copyOf(long address, int n) {
        byte[] b = new byte[n];
        NativeOs.memoryAt(address, n).get(0, b);
        return b;
    }

    static void pipes() throws Exception {
        FileDescriptor[] p = Os.pipe();
        eq("poll of an empty pipe", 0, Os.poll(new StructPollfd[] {polled(p[0], POLLIN)}, 0));
        long start = System.nanoTime();
        eq("poll that times out", 0, Os.poll(new StructPollfd[] {polled(p[0], POLLIN)}, 50));
        eq("after its time", true, System.nanoTime() - start > 40_000_000L);
        eq("write", 5, Os.write(p[1], bytes("hello"), 0, 5));
        StructPollfd[] both = {polled(p[0], POLLIN), polled(p[1], POLLOUT)};
        eq("poll", 2, Os.poll(both, 1000));
        eq("poll's revents", POLLIN | POLLOUT << 16, both[0].revents | both[1].revents << 16);
        eq("ioctl FIONREAD", 5, Os.ioctlInt(p[0], FIONREAD));

        // java.io's streams on the same descriptors.
        FileInputStream in = new FileInputStream(p[0]);
        FileOutputStream out = new FileOutputStream(p[1]);
        eq("a stream's available", 5, in.available());
        byte[] b = new byte[16];
        eq("a stream's read", "hello", text(b, in.read(b)));
        out.write('a');
        out.write(bytes("bcdef"), 1, 4);
        eq("a stream's one byte", (int) 'a', in.read());
        eq("a stream's skip", 1L, in.skip(1));
        Os.close(p[1]);
        eq("a stream to its end", "def", text(in.readAllBytes(), 3));
        eq("and past it", -1, in.read());
        in.close();
        eq("a closed stream", "IOException: Stream Closed", outcome(() -> in.read(b)));

        FileDescriptor[] q = Os.pipe2(O_CLOEXEC | O_NONBLOCK);
        eq("pipe2's flags", O_NONBLOCK, Os.fcntlVoid(q[0], F_GETFL) & O_NONBLOCK);
        eq("pipe2 O_CLOEXEC", FD_CLOEXEC, Os.fcntlVoid(q[0], F_GETFD));
        eq("read of an empty one", "read EAGAIN", outcome(() -> Os.read(q[0], b, 0, 1)));
        Os.close(q[0]);
        eq("write with no reader", "write EPIPE", outcome(() -> Os.write(q[1], b, 0, 1)));
        eq("a stream's", "IOException: write failed: EPIPE (Broken pipe)",
                outcome(() -> new FileOutputStream(q[1]).write(b)));
        Os.close(q[1]);
    }

    static void tcp(InetAddress loopback) throws Exception {
        String name = loopback instanceof Inet4Address ? "IPv4 " : "IPv6 ";
        FileDescriptor server = Os.socket(loopback instanceof Inet4Address ? AF_INET : AF_INET6, SOCK_STREAM, 0);
        Os.setsockoptInt(server, SOL_SOCKET, SO_REUSEADDR, 1);
        Os.bind(server, loopback, 0);
        Os.listen(server, 5);
        InetSocketAddress at = (InetSocketAddress) Os.getsockname(server);
        eq(name + "getsockname", loopback, at.getAddress());
        eq(name + "a port", true, at.getPort() > 0);

        FileDescriptor client = Os.socket(loopback instanceof Inet4Address ? AF_INET : AF_INET6, SOCK_STREAM, 0);
        eq(name + "getpeername of none", "getpeername ENOTCONN", outcome(() -> Os.getpeername(client)));
        Os.connect(client, at);
        InetSocketAddress peer = new InetSocketAddress(0);
        FileDescriptor accepted = Os.accept(server, peer);
        eq(name + "accept's peer", Os.getsockname(client), peer);
        eq(name + "getpeername", at, Os.getpeername(client));

        eq(name + "SO_TYPE", SOCK_STREAM, Os.getsockoptInt(client, SOL_SOCKET, SO_TYPE));
        Os.setsockoptInt(client, IPPROTO_TCP, TCP_NODELAY, 1);
        eq(name + "TCP_NODELAY", true, Os.getsockoptInt(client, IPPROTO_TCP, TCP_NODELAY) != 0);
        Os.setsockoptLinger(client, SOL_SOCKET, SO_LINGER, new StructLinger(1, 7));
        StructLinger linger = Os.getsockoptLinger(client, SOL_SOCKET, SO_LINGER);
        eq(name + "SO_LINGER", true, linger.isOn() && linger.l_linger == 7);
        Os.setsockoptLinger(client, SOL_SOCKET, SO_LINGER, new StructLinger(0, 0));
        Os.setsockoptTimeval(client, SOL_SOCKET, SO_RCVTIMEO, StructTimeval.fromMillis(60));
        eq(name + "SO_RCVTIMEO", 60L, Os.getsockoptTimeval(client, SOL_SOCKET, SO_RCVTIMEO).toMillis());
        eq(name + "a timeval of another option",
                "IllegalArgumentException: getsockoptTimeval() unsupported with level 1 and option 4",
                outcome(() -> Os.getsockoptTimeval(client, SOL_SOCKET, SO_ERROR)));
        byte[] b = new byte[16];
        eq(name + "a receive that times out", "recvfrom EAGAIN", outcome(() -> Os.recvfrom(client, b, 0, 16, 0, null)));

        eq(name + "sendto", 4, Os.sendto(client, bytes("ping"), 0, 4, 0, null, 0));
        eq(name + "recvfrom peeks", 4, Os.recvfrom(accepted, b, 0, 16, MSG_PEEK, null));
        ByteBuffer d = ByteBuffer.allocateDirect(16);
        eq(name + "recvfrom", 4, Os.recvfrom(accepted, d, 0, null));
        eq(name + "recvfrom moves the buffer", 4, d.position());
        FileOutputStream out = new FileOutputStream(accepted);
        out.write(bytes("pong"));
        eq(name + "a stream's bytes", "pong", text(b, new FileInputStream(client).read(b)));
        Os.shutdown(client, SHUT_WR);
        eq(name + "shutdown", 0, Os.recvfrom(accepted, b, 0, 16, 0, null));
        Os.close(client);
        Os.close(accepted);
        Os.close(server);
        FileDescriptor refused = Os.socket(loopback instanceof Inet4Address ? AF_INET : AF_INET6, SOCK_STREAM, 0);
        eq(name + "connect to nobody", "connect ECONNREFUSED", outcome(() -> Os.connect(refused, at)));
        Os.close(refused);
    }

    static void sockets(InetAddress four, InetAddress six) throws Exception {
        tcp(four);
        if (six != null) tcp(six);

        FileDescriptor a = Os.socket(AF_INET, SOCK_DGRAM, 0), b = Os.socket(AF_INET, SOCK_DGRAM, 0);
        Os.bind(a, new InetSocketAddress(four, 0));
        Os.bind(b, four, 0);
        InetSocketAddress at = (InetSocketAddress) Os.getsockname(a), from = new InetSocketAddress(1);
        ByteBuffer three = ByteBuffer.wrap(bytes("one"));
        eq("a datagram", 3, Os.sendto(b, three, 0, at.getAddress(), at.getPort()));
        eq("moves its buffer", 3, three.position());
        byte[] got = new byte[16];
        eq("received", "one", text(got, Os.recvfrom(a, got, 0, 16, 0, from)));
        eq("from", Os.getsockname(b), from);
        eq("a datagram by SocketAddress", 3, Os.sendto(b, bytes("two"), 0, 3, 0, at));
        InetSocketAddress named = new InetSocketAddress(1);
        ByteBuffer in1 = ByteBuffer.allocateDirect(2), in2 = ByteBuffer.allocate(8);
        StructMsghdr in = new StructMsghdr(named, new ByteBuffer[] {in1, in2}, null, 0);
        eq("recvmsg", 3, Os.recvmsg(a, in, 0));
        eq("recvmsg's name", Os.getsockname(b), named);
        eq("recvmsg's buffers", "two", "" + (char) in1.get(0) + (char) in1.get(1) + (char) in2.get(0));
        eq("sendmsg", 5, Os.sendmsg(b, new StructMsghdr(at,
                new ByteBuffer[] {ByteBuffer.wrap(bytes("th")), ByteBuffer.wrap(bytes("ree"))}, null, 0), 0));
        eq("sendmsg's bytes", "three", text(got, Os.recvfrom(a, got, 0, 16, 0, null)));
        if (six != null) {
            eq("an IPv6 address on an IPv4 socket", "connect EAFNOSUPPORT", outcome(() -> Os.connect(a, six, 9)));
        }
        eq("bind to no address", "NullPointerException: null", outcome(() -> Os.bind(a, (InetAddress) null, 0)));
        eq("bind to a port in use", "bind EADDRINUSE",
                outcome(() -> Os.bind(Os.socket(AF_INET, SOCK_DGRAM, 0), at)));
        eq("a socket call on a pipe", "listen ENOTSOCK", outcome(() -> Os.listen(Os.pipe()[0], 1)));
        Os.close(a);
        Os.close(b);
        eq("a closed socket", "getsockname EBADF", outcome(() -> Os.getsockname(a)));

        // An IPv6 socket takes an IPv4 address as the mapped one, as Android's do.
        if (six != null) {
            FileDescriptor dual = Os.socket(AF_INET6, SOCK_DGRAM, 0);
            Os.bind(dual, InetAddress.getByName("0.0.0.0"), 0);
            eq("bind to 0.0.0.0 on IPv6", true, Os.getsockname(dual) instanceof InetSocketAddress);
            Os.close(dual);
        }
    }

    static void unix(File dir) throws Exception {
        File f = new File(dir, "os-sent.txt");
        Files.writeString(f.toPath(), "sent");
        FileDescriptor one = new FileDescriptor(), two = new FileDescriptor();
        Os.socketpair(AF_UNIX, SOCK_STREAM, 0, one, two);
        eq("socketpair", 2, Os.write(one, bytes("hi"), 0, 2));
        byte[] b = new byte[8];
        eq("its other end", "hi", text(b, Os.read(two, b, 0, 8)));
        eq("socketpair of none", "NullPointerException: null fd1",
                outcome(() -> Os.socketpair(AF_UNIX, SOCK_STREAM, 0, null, two)));
        eq("SO_PEERCRED", Os.getpid(), Os.getsockoptUcred(one, SOL_SOCKET, 17).pid);

        // A descriptor sent with a message (SCM_RIGHTS).
        FileDescriptor file = Os.open(f.getPath(), O_RDONLY, 0);
        byte[] number = ByteBuffer.allocate(4).order(java.nio.ByteOrder.nativeOrder())
                .putInt(NativeOs.fdOf(file)).array();
        StructMsghdr out = new StructMsghdr(null, new ByteBuffer[] {ByteBuffer.wrap(bytes("fd"))},
                new StructCmsghdr[] {new StructCmsghdr(SOL_SOCKET, 1, number)}, 0);
        eq("sendmsg of a descriptor", 2, Os.sendmsg(one, out, 0));
        StructMsghdr in = new StructMsghdr(null, new ByteBuffer[] {ByteBuffer.allocateDirect(8)},
                new StructCmsghdr[] {new StructCmsghdr(0, 0, new byte[4])}, 0);
        eq("recvmsg of it", 2, Os.recvmsg(two, in, 0));
        eq("its control message", SOL_SOCKET + " 1 4", in.msg_control[0].cmsg_level + " "
                + in.msg_control[0].cmsg_type + " " + in.msg_control[0].cmsg_data.length);
        FileDescriptor sent = NativeOs.wrap(ByteBuffer.wrap(in.msg_control[0].cmsg_data)
                .order(java.nio.ByteOrder.nativeOrder()).getInt());
        Os.close(file);
        eq("the descriptor received", "sent", text(b, Os.read(sent, b, 0, 8)));
        for (FileDescriptor d : new FileDescriptor[] {sent, one, two}) Os.close(d);

        if (outcome(() -> Os.close(Os.socket(AF_UNIX, SOCK_STREAM, 0))).equals("socket EAFNOSUPPORT")) {
            System.out.println("no AF_UNIX sockets here (Wine, a Windows before 10 1803): their checks are left out");
            return;
        }
        FileDescriptor server = Os.socket(AF_UNIX, SOCK_STREAM, 0), client = Os.socket(AF_UNIX, SOCK_STREAM, 0);
        UnixSocketAddress name = UnixSocketAddress.createAbstract("winapk-os-test-" + Os.getpid());
        Os.bind(server, name);
        Os.listen(server, 1);
        Os.connect(client, name);
        FileDescriptor accepted = Os.accept(server, (java.net.SocketAddress) null);
        eq("an abstract socket", 2, Os.write(client, bytes("ok"), 0, 2));
        eq("its bytes", "ok", text(b, Os.read(accepted, b, 0, 8)));
        for (FileDescriptor d : new FileDescriptor[] {accepted, client, server}) Os.close(d);
        eq("an address of another kind", "UnsupportedOperationException: unsupported SocketAddress subclass",
                outcome(() -> Os.connect(Os.socket(AF_UNIX, SOCK_STREAM, 0), new java.net.SocketAddress() {})));
    }

    static void names(InetAddress four, InetAddress six) throws Exception {
        eq("inet_pton", four, Os.inet_pton(AF_INET, "127.0.0.1"));
        eq("inet_pton IPv6", InetAddress.getByName("2001:db8::1"), Os.inet_pton(AF_INET6, "2001:db8::1"));
        eq("inet_pton of a name", null, Os.inet_pton(AF_INET, "localhost"));
        StructAddrinfo hints = new StructAddrinfo();
        hints.ai_flags = AI_NUMERICHOST;
        hints.ai_socktype = SOCK_STREAM;
        eq("getaddrinfo", Arrays.asList(four), Arrays.asList(Os.android_getaddrinfo("127.0.0.1", hints, 0)));
        eq("getaddrinfo of no address", "GaiException EAI_NONAME",
                gai(() -> Os.android_getaddrinfo("no name", hints, 0)));
        eq("gai_strerror", false, Os.gai_strerror(EAI_NONAME).isEmpty());
        eq("getnameinfo", "127.0.0.1", Os.getnameinfo(four, NI_NUMERICHOST));

        StructIfaddrs loopback = null;
        for (StructIfaddrs i : Os.getifaddrs()) {
            if (i.ifa_addr != null && i.ifa_addr.equals(four)) loopback = i;
        }
        eq("getifaddrs has the loopback", true, loopback != null);
        if (loopback != null) {
            eq("its flags", IFF_UP | IFF_LOOPBACK, loopback.ifa_flags & (IFF_UP | IFF_LOOPBACK));
            eq("its netmask", InetAddress.getByName("255.0.0.0"), loopback.ifa_netmask);
            int index = Os.if_nametoindex(loopback.ifa_name);
            eq("if_nametoindex", true, index > 0);
            eq("if_indextoname", loopback.ifa_name, Os.if_indextoname(index));
        }
        eq("no interface", null, Os.if_indextoname(0x7ffffff0));
        eq("no interface's index", 0, Os.if_nametoindex("nosuch0"));
    }

    static Object gai(Callable<?> c) throws Exception {
        try {
            return c.call();
        } catch (GaiException e) {
            return "GaiException " + gaiName(e.error);
        }
    }

    static void process() throws Exception {
        int uid = Os.getuid();
        eq("getpgid", true, Os.getpgid(0) > 0);
        eq("kill 0", "done", outcome(() -> Os.kill(Os.getpid(), 0)));
        eq("kill of nobody", "kill ESRCH", outcome(() -> Os.kill(0x7ffffff0, 0)));
        eq("waitpid with no child", "waitpid ECHILD", outcome(() -> Os.waitpid(-1, new Int32Ref(0), WNOHANG)));
        eq("execv of no file", "execv ENOENT", outcome(() -> Os.execv("/no/such/program", new String[] {"x"})));
        eq("execve of no file", "execve ENOENT",
                outcome(() -> Os.execve("/no/such/program", new String[] {"x"}, new String[] {"A=1"})));
        Os.setenv("WINAPK_OS_TEST", "עברית", true);
        eq("environ", true, Arrays.asList(Os.environ()).contains("WINAPK_OS_TEST=עברית"));
        StructPasswd root = Os.getpwuid(0);
        eq("getpwuid", "root 0 0", root.pw_name + " " + root.pw_uid + " " + root.pw_gid);
        eq("getpwnam", 0, Os.getpwnam("root").pw_uid);
        eq("the app's user", uid, Os.getpwuid(uid).pw_uid);
        eq("getpwnam of nobody", true, outcome(() -> Os.getpwnam("no such user")).toString().startsWith("getpwnam_r"));
        StructRlimit files = Os.getrlimit(RLIMIT_NOFILE);
        eq("getrlimit", true, files.rlim_cur > 0 && files.rlim_max >= files.rlim_cur);
        eq("strsignal", "Terminated", Os.strsignal(SIGTERM));
        eq("seteuid to root", "seteuid EPERM", outcome(() -> Os.seteuid(0)));
        eq("setreuid to root", "setreuid EPERM", outcome(() -> Os.setreuid(0, 0)));
        eq("seteuid to itself", "done", outcome(() -> Os.seteuid(uid)));
        StructCapUserHeader header = new StructCapUserHeader(_LINUX_CAPABILITY_VERSION_3, 0);
        StructCapUserData[] none = Os.capget(header);
        eq("capget", "2 0", none.length + " " + (none[0].effective | none[1].effective));
        eq("capset of root's", "capset EPERM", outcome(() -> Os.capset(header,
                new StructCapUserData[] {new StructCapUserData(1, 1, 0), new StructCapUserData(0, 0, 0)})));
        eq("capset of one part", "IllegalArgumentException: Unsupported input length 1 (expected 2)",
                outcome(() -> Os.capset(header, new StructCapUserData[] {new StructCapUserData(0, 0, 0)})));
    }

    static void libcore(File dir) throws Exception {
        libcore.io.Os os = libcore.io.Libcore.os;
        FileDescriptor[] p = os.pipe2(0);
        eq("libcore's write", 1, os.write(p[1], new byte[1], 0, 1));
        eq("libcore's ioctlInt", 1, os.ioctlInt(p[0], FIONREAD));
        os.close(p[0]);
        os.close(p[1]);
        eq("libcore's access", "access ENOENT", outcome(() -> os.access(new File(dir, "none").getPath(), F_OK)));
        eq("libcore's strsignal", "Terminated", os.strsignal(SIGTERM));
    }

    static InetAddress loopback6() {
        try {
            InetAddress six = InetAddress.getByName("::1");
            FileDescriptor fd = Os.socket(AF_INET6, SOCK_STREAM, 0);
            try {
                Os.bind(fd, six, 0);
                return six;
            } finally {
                Os.close(fd);
            }
        } catch (Exception e) {
            System.out.println("no IPv6 loopback here (" + e + "): its checks are left out");
            return null;
        }
    }

    static void group(String name, Call c) {
        try {
            c.run();
        } catch (Throwable t) {
            failures++;
            System.out.println("FAIL " + name + " stopped");
            t.printStackTrace(System.out);
        }
    }

    public static void main(String[] args) throws Exception {
        File dir = new File(args[0]);
        dir.mkdirs();
        InetAddress four = InetAddress.getByName("127.0.0.1"), six = loopback6();
        group("files", () -> files(dir));
        group("pipes", OsTest::pipes);
        group("sockets", () -> sockets(four, six));
        group("AF_UNIX", () -> unix(dir));
        group("names", () -> names(four, six));
        group("the process", OsTest::process);
        group("libcore", () -> libcore(dir));
        System.out.println(failures == 0 ? "ALL PASSED" : failures + " FAILED");
        System.exit(failures == 0 ? 0 : 1);
    }
}
