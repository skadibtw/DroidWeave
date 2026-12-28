// OsCalls -- the calls of android.system.Os that libcore's natives (libcore_io_Linux.cpp) make: the
// same call on the shim's own Bionic function, by name (NativeOs.callInt, callLong, callPointer), with the
// Linux structures it takes laid out here, in memory of this thread's.
//
// What each call throws, retries (EINTR) and writes back is AOSP 14's: an ErrnoException named after the
// system call, a GaiException for the resolver's. A call the shim refuses comes back with the errno an app
// gets there: setuid to another user EPERM, an extended attribute ENOTSUP, a terminal's call ENOTTY.
package com.macapk.loader;

import android.system.ErrnoException;
import android.system.GaiException;
import android.system.Int32Ref;
import android.system.Int64Ref;
import android.system.NetlinkSocketAddress;
import android.system.OsConstants;
import android.system.PacketSocketAddress;
import android.system.StructAddrinfo;
import android.system.StructCapUserData;
import android.system.StructCapUserHeader;
import android.system.StructCmsghdr;
import android.system.StructGroupReq;
import android.system.StructIfaddrs;
import android.system.StructLinger;
import android.system.StructMsghdr;
import android.system.StructPasswd;
import android.system.StructPollfd;
import android.system.StructRlimit;
import android.system.StructTimeval;
import android.system.StructUcred;
import android.system.UnixSocketAddress;
import android.system.VmSocketAddress;
import java.io.FileDescriptor;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.net.Inet4Address;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.SocketAddress;
import java.net.SocketException;
import java.net.UnknownHostException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

public final class OsCalls {
    private OsCalls() {}

    // --- memory a call reads and writes ----------------------------------------------------------------

    /** The memory of one call: pieces of a block each thread keeps, given back when the call returns. A
     *  piece too large for the block is memory of its own. */
    private static final class Memory implements AutoCloseable {
        private static final int BLOCK = 80 * 1024;  // the largest datagram, and the structures beside it
        private static final ThreadLocal<Memory> MINE = ThreadLocal.withInitial(Memory::new);
        private final ByteBuffer block = ByteBuffer.allocateDirect(BLOCK);
        private final long base = NativeOs.addressOf(block);
        private int used;
        private int[] marks = new int[8];
        private int depth;
        private final List<ByteBuffer> large = new ArrayList<>();

        static Memory open() {
            Memory m = MINE.get();
            if (m.depth == m.marks.length) m.marks = java.util.Arrays.copyOf(m.marks, m.depth * 2);
            m.marks[m.depth++] = m.used;
            return m;
        }

        @Override public void close() {
            used = marks[--depth];
            if (depth == 0) large.clear();
        }

        /** `size` bytes, as they were left. */
        Piece data(int size) {
            int at = (used + 15) & ~15;
            if (size > BLOCK - at) {
                ByteBuffer own = ByteBuffer.allocateDirect(size).order(ByteOrder.nativeOrder());
                large.add(own);
                return new Piece(own, NativeOs.addressOf(own));
            }
            used = at + size;
            return new Piece(block.slice(at, size).order(ByteOrder.nativeOrder()), base + at);
        }

        /** `size` bytes of zero. */
        Piece zeros(int size) {
            Piece p = data(size);
            for (int i = 0; i < size; i++) p.bytes.put(i, (byte) 0);
            return p;
        }

        /** `s` as a C string; a NUL inside it ends it, as one does for the call. */
        long string(String s) {
            byte[] utf8 = s.getBytes(StandardCharsets.UTF_8);
            Piece p = data(utf8.length + 1);
            p.bytes.put(0, utf8).put(utf8.length, (byte) 0);
            return p.address;
        }

        /** The strings and the NULL that ends them, as execve takes them. */
        long strings(String[] all) {
            Piece p = zeros((all.length + 1) * 8);
            for (int i = 0; i < all.length; i++) p.bytes.putLong(i * 8, string(all[i]));
            return p.address;
        }
    }

    private static final class Piece {
        final ByteBuffer bytes;
        final long address;
        Piece(ByteBuffer bytes, long address) {
            this.bytes = bytes;
            this.address = address;
        }
    }

    private static ByteBuffer at(long address, int size) {
        return NativeOs.memoryAt(address, size).order(ByteOrder.nativeOrder());
    }

    /** An app's bytes (a byte[] or a ByteBuffer) as a call takes them: a direct buffer's where they are,
     *  others copied to memory of the call's and, after a read, back. */
    private static final class AppBytes {
        final long address;
        private final Object target;
        private final int offset;
        private final Piece copy;  // null: the call used the app's own memory

        AppBytes(Memory m, Object bytes, int offset, int count, boolean read) {
            if (bytes == null) throw new NullPointerException("null buffer");
            this.target = bytes;
            this.offset = offset;
            if (bytes instanceof ByteBuffer b) {
                Objects.checkFromIndexSize(offset, count, b.capacity());
                if (read && b.isReadOnly()) throw new java.nio.ReadOnlyBufferException();
                if (b.isDirect()) {
                    copy = null;
                    address = NativeOs.addressOf(b) + offset;
                    return;
                }
                copy = m.data(count);
                if (!read) copy.bytes.put(0, b, offset, count);
            } else {
                byte[] b = (byte[]) bytes;
                Objects.checkFromIndexSize(offset, count, b.length);
                copy = m.data(count);
                if (!read) copy.bytes.put(0, b, offset, count);
            }
            address = copy.address;
        }

        void readBack(int count) {
            if (copy == null || count <= 0) return;
            if (target instanceof ByteBuffer b) b.put(offset, copy.bytes, 0, count);
            else copy.bytes.get(0, (byte[]) target, offset, count);
        }

        void keep() { java.lang.ref.Reference.reachabilityFence(target); }
    }

    // --- calls -----------------------------------------------------------------------------------------

    private static final int EINTR = OsConstants.EINTR;

    private static long arg(long[] a, int i) { return i < a.length ? a[i] : 0; }

    /** An int function's result, or -errno; asked again while a signal interrupts it. */
    private static int raw(String function, long... a) {
        int r;
        do {
            r = NativeOs.callInt(function, arg(a, 0), arg(a, 1), arg(a, 2), arg(a, 3), arg(a, 4), arg(a, 5), 0);
        } while (r == -EINTR);
        return r;
    }

    private static int call(String function, long... a) throws ErrnoException {
        int r = raw(function, a);
        if (r < 0) throw new ErrnoException(function, -r);
        return r;
    }

    private static long callLong(String function, long... a) throws ErrnoException {
        long r;
        do {
            r = NativeOs.callLong(function, arg(a, 0), arg(a, 1), arg(a, 2), arg(a, 3), arg(a, 4), arg(a, 5));
        } while (r == -EINTR);
        if (r < 0) throw new ErrnoException(function, (int) -r);
        return r;
    }

    private static String stringOf(String function, long... a) {
        long p = NativeOs.callPointer(function, arg(a, 0), arg(a, 1));
        return p > 0 ? NativeOs.stringAt(p) : null;
    }

    private static int fd(FileDescriptor d) { return NativeOs.fdOf(d); }

    // --- files and descriptors -------------------------------------------------------------------------

    public static boolean access(String path, int mode) throws ErrnoException {
        try (Memory m = Memory.open()) {
            return call("access", m.string(path), mode) == 0;
        }
    }

    public static String realpath(String path) throws ErrnoException {
        try (Memory m = Memory.open()) {
            Piece out = m.data(4096);  // PATH_MAX
            long r = NativeOs.callPointer("realpath", m.string(path), out.address);
            if (r <= 0) throw new ErrnoException("realpath", (int) -r);
            return NativeOs.stringAt(r);
        }
    }

    public static void link(String oldPath, String newPath) throws ErrnoException {
        try (Memory m = Memory.open()) {
            call("link", m.string(oldPath), m.string(newPath));
        }
    }

    public static boolean isatty(FileDescriptor d) { return raw("isatty", fd(d)) == 1; }

    public static void tcdrain(FileDescriptor d) throws ErrnoException { call("tcdrain", fd(d)); }

    public static void tcsendbreak(FileDescriptor d, int duration) throws ErrnoException {
        call("tcsendbreak", fd(d), duration);
    }

    public static int umask(int mask) {
        if ((mask & 0777) != mask) throw new IllegalArgumentException("Invalid umask: " + mask);
        return raw("umask", mask);
    }

    public static int fcntlInt(FileDescriptor d, int cmd, int arg) throws ErrnoException {
        return call("fcntl", fd(d), cmd, arg);
    }

    public static FileDescriptor[] pipe2(int flags) throws ErrnoException {
        try (Memory m = Memory.open()) {
            Piece fds = m.zeros(8);
            call("pipe2", fds.address, flags);
            return new FileDescriptor[] {NativeOs.wrap(fds.bytes.getInt(0)), NativeOs.wrap(fds.bytes.getInt(4))};
        }
    }

    /** pread64, pwrite64: `bytes` a byte[] or a ByteBuffer, from its element `offset`. */
    public static int transferAt(String function, FileDescriptor d, Object bytes, int offset, int count, long at)
            throws ErrnoException {
        try (Memory m = Memory.open()) {
            boolean read = function.startsWith("pread");
            AppBytes b = new AppBytes(m, bytes, offset, count, read);
            int n = (int) callLong(function, fd(d), b.address, count, at);
            if (read) b.readBack(n);
            b.keep();
            return n;
        }
    }

    public static int transferAt(String function, FileDescriptor d, ByteBuffer buffer, long at)
            throws ErrnoException {
        int position = buffer.position();
        int n = transferAt(function, d, buffer, position, buffer.remaining(), at);
        if (n > 0) buffer.position(position + n);
        return n;
    }

    /** readv, writev. */
    public static int transferAll(String function, FileDescriptor d, Object[] buffers, int[] offsets,
            int[] byteCounts) throws ErrnoException {
        try (Memory m = Memory.open()) {
            boolean read = function.equals("readv");
            Piece iov = m.zeros(Math.max(1, buffers.length) * 16);
            AppBytes[] all = new AppBytes[buffers.length];
            for (int i = 0; i < buffers.length; i++) {
                all[i] = new AppBytes(m, buffers[i], offsets[i], byteCounts[i], read);
                iov.bytes.putLong(i * 16, all[i].address).putLong(i * 16 + 8, byteCounts[i]);
            }
            int n = (int) callLong(function, fd(d), iov.address, buffers.length);
            int left = n;
            for (int i = 0; i < buffers.length; i++) {
                int here = Math.min(left, byteCounts[i]);
                if (read) all[i].readBack(here);
                left -= here;
                all[i].keep();
            }
            return n;
        }
    }

    public static int poll(StructPollfd[] fds, int timeoutMs) throws ErrnoException {
        try (Memory m = Memory.open()) {
            Piece all = m.zeros(Math.max(1, fds.length) * 8);
            int count = 0;  // the first without a descriptor ends the list, as in libcore
            while (count < fds.length && fds[count] != null && fds[count].fd != null) {
                all.bytes.putInt(count * 8, fd(fds[count].fd)).putShort(count * 8 + 4, fds[count].events);
                count++;
            }
            int r, left = timeoutMs;
            long end = System.nanoTime() + timeoutMs * 1_000_000L;
            while ((r = NativeOs.callInt("poll", all.address, count, left, 0, 0, 0, 0)) == -EINTR) {
                if (timeoutMs <= 0) continue;
                left = (int) ((end - System.nanoTime()) / 1_000_000L);
                if (left <= 0) {
                    r = 0;
                    break;
                }
            }
            if (r < 0) throw new ErrnoException("poll", -r);
            for (int i = 0; i < count; i++) fds[i].revents = all.bytes.getShort(i * 8 + 6);
            return r;
        }
    }

    private static Piece offset(Memory m, Int64Ref ref) {
        if (ref == null) return null;
        Piece p = m.data(8);
        p.bytes.putLong(0, ref.value);
        return p;
    }

    private static long address(Piece p) { return p == null ? 0 : p.address; }

    public static long sendfile(FileDescriptor out, FileDescriptor in, Int64Ref offset, long byteCount)
            throws ErrnoException {
        try (Memory m = Memory.open()) {
            Piece at = offset(m, offset);
            long n = callLong("sendfile", fd(out), fd(in), address(at), byteCount);
            if (at != null) offset.value = at.bytes.getLong(0);
            return n;
        }
    }

    public static long splice(FileDescriptor in, Int64Ref offIn, FileDescriptor out, Int64Ref offOut, long len,
            int flags) throws ErrnoException {
        try (Memory m = Memory.open()) {
            Piece from = offset(m, offIn), to = offset(m, offOut);
            long n = callLong("splice", fd(in), address(from), fd(out), address(to), len, flags);
            if (from != null) offIn.value = from.bytes.getLong(0);
            if (to != null) offOut.value = to.bytes.getLong(0);
            return n;
        }
    }

    // --- extended attributes ---------------------------------------------------------------------------

    /** getxattr or, with a null name, listxattr: the size asked, then the value, again when it grew. */
    private static byte[] attribute(String function, String path, String name) throws ErrnoException {
        while (true) {
            try (Memory m = Memory.open()) {
                long p = m.string(path), n = name == null ? 0 : m.string(name);
                int size = (int) (name == null ? callLong(function, p, 0, 0) : callLong(function, p, n, 0, 0));
                Piece out = m.data(size);
                int got = (int) (name == null ? callLong(function, p, out.address, size)
                        : callLong(function, p, n, out.address, size));
                byte[] value = new byte[got];
                out.bytes.get(0, value);
                return value;
            } catch (ErrnoException e) {
                if (e.errno != OsConstants.ERANGE) throw e;
            }
        }
    }

    public static byte[] getxattr(String path, String name) throws ErrnoException {
        return attribute("getxattr", path, Objects.requireNonNull(name));
    }

    public static String[] listxattr(String path) throws ErrnoException {
        byte[] all = attribute("listxattr", path, null);
        // Names each ended by a NUL; with none, libcore's split gives one empty name.
        String names = new String(all, 0, Math.max(0, all.length - 1), StandardCharsets.UTF_8);
        return names.split("\0", -1);
    }

    public static void setxattr(String path, String name, byte[] value, int flags) throws ErrnoException {
        try (Memory m = Memory.open()) {
            AppBytes v = new AppBytes(m, value, 0, value.length, false);
            call("setxattr", m.string(path), m.string(name), v.address, value.length, flags);
        }
    }

    public static void removexattr(String path, String name) throws ErrnoException {
        try (Memory m = Memory.open()) {
            call("removexattr", m.string(path), m.string(name));
        }
    }

    // --- memory ----------------------------------------------------------------------------------------

    public static long mmap(long address, long byteCount, int prot, int flags, FileDescriptor d, long offset)
            throws ErrnoException {
        return callLong("mmap", address, byteCount, prot, flags, fd(d), offset);
    }

    /** munmap, mlock, munlock, and msync with its flags. */
    public static void range(String function, long address, long byteCount, int flags) throws ErrnoException {
        call(function, address, byteCount, flags);
    }

    public static void mincore(long address, long byteCount, byte[] vector) throws ErrnoException {
        try (Memory m = Memory.open()) {
            // Never more than the call writes: a byte a page.
            int pages = (int) Math.min(Integer.MAX_VALUE - 8, Math.max(0, (byteCount + 4095) / 4096));
            Piece out = m.zeros(pages);
            call("mincore", address, byteCount, out.address);
            out.bytes.get(0, vector, 0, Math.min(pages, vector.length));
        }
    }

    // --- socket addresses ------------------------------------------------------------------------------

    private static final int AF_UNIX = OsConstants.AF_UNIX, AF_INET = OsConstants.AF_INET;
    private static final int AF_INET6 = OsConstants.AF_INET6, AF_NETLINK = OsConstants.AF_NETLINK;
    private static final int AF_PACKET = OsConstants.AF_PACKET, AF_VSOCK = OsConstants.AF_VSOCK;
    private static final int STORAGE = 128;  // sizeof(struct sockaddr_storage)

    /** A sockaddr and its length; length 0 and a null address for none. */
    private record Address(Piece piece, int length) {
        long pointer() { return length == 0 ? 0 : piece.address; }
    }
    private static final Address NO_ADDRESS = new Address(null, 0);

    /** A port, or any 16-bit number in the network's byte order. */
    private static void putNet16(ByteBuffer b, int at, int value) {
        b.put(at, (byte) (value >> 8)).put(at + 1, (byte) value);
    }
    private static int net16(ByteBuffer b, int at) { return (b.get(at) & 0xff) << 8 | (b.get(at + 1) & 0xff); }

    /** libcore's inetAddressToSockaddr: an IPv4 address as itself or, `mapped`, as an IPv6 socket names it. */
    private static Address inet(Memory m, InetAddress address, int port, boolean mapped) {
        byte[] ip = address.getAddress();
        Piece p = m.zeros(STORAGE);
        putNet16(p.bytes, 2, port);
        if (ip.length == 4 && !mapped) {
            p.bytes.putShort(0, (short) AF_INET).put(4, ip);
            return new Address(p, 16);
        }
        p.bytes.putShort(0, (short) AF_INET6);
        if (ip.length == 16) {
            p.bytes.put(8, ip).putInt(24, ((Inet6Address) address).getScopeId());
        } else {
            p.bytes.put(20, ip);
            // 0.0.0.0 is ::, any address of either family.
            if (!address.isAnyLocalAddress()) p.bytes.putShort(18, (short) 0xffff);
        }
        return new Address(p, 28);
    }

    /** The same for socket `fd`. libcore tries the mapped form and then, on EAFNOSUPPORT, the IPv4 one:
     *  an IPv4 socket takes that. Here the socket is asked for its family first (Winsock has other errors
     *  for the wrong one), and an IPv6 address on an IPv4 socket is the EAFNOSUPPORT it is on Linux. */
    private static Address inetFor(Memory m, String function, int fd, InetAddress address, int port)
            throws ErrnoException {
        Piece family = m.zeros(4), size = m.zeros(4);
        size.bytes.putInt(0, 4);
        boolean four = raw("getsockopt", fd, OsConstants.SOL_SOCKET, OsConstants.SO_DOMAIN, family.address,
                size.address) == 0 && family.bytes.getInt(0) == AF_INET;
        if (four && address.getAddress().length != 4) throw new ErrnoException(function, OsConstants.EAFNOSUPPORT);
        return inet(m, address, port, !four);
    }

    private static Address socketAddress(Memory m, String function, int fd, SocketAddress address)
            throws ErrnoException {
        if (address == null) throw new NullPointerException();
        if (address instanceof InetSocketAddress a) {
            if (a.getAddress() == null) throw new NullPointerException();  // unresolved
            return inetFor(m, function, fd, a.getAddress(), a.getPort());
        }
        Piece p = m.zeros(STORAGE);
        ByteBuffer b = p.bytes;
        if (address instanceof NetlinkSocketAddress a) {
            b.putShort(0, (short) AF_NETLINK).putInt(4, a.getPortId()).putInt(8, a.getGroupsMask());
            return new Address(p, 12);
        }
        if (address instanceof PacketSocketAddress a) {
            b.putShort(0, (short) AF_PACKET).putInt(4, a.sll_ifindex).putShort(8, (short) a.sll_hatype);
            putNet16(b, 2, a.sll_protocol);
            b.put(10, (byte) a.sll_pkttype);
            if (a.sll_addr != null) {
                int n = Math.min(8, a.sll_addr.length);
                b.put(11, (byte) n).put(12, a.sll_addr, 0, n);
            }
            return new Address(p, 20);
        }
        if (address instanceof UnixSocketAddress a) {
            byte[] path = a.getSunPath();
            if (path.length > 108) {
                throw new IllegalArgumentException("sun_path too long: max=108, is=" + path.length);
            }
            b.putShort(0, (short) AF_UNIX).put(2, path);
            return new Address(p, 2 + path.length);
        }
        if (address instanceof VmSocketAddress a) {
            b.putShort(0, (short) AF_VSOCK).putInt(4, a.getSvmPort()).putInt(8, a.getSvmCid());
            return new Address(p, 16);
        }
        throw new UnsupportedOperationException("unsupported SocketAddress subclass");
    }

    private static InetAddress inetAddress(ByteBuffer b) {
        int family = b.getShort(0);
        if (family != AF_INET && family != AF_INET6) {
            throw new IllegalArgumentException("sockaddrToInetAddress unsupported ss_family: " + family);
        }
        byte[] ip = new byte[family == AF_INET ? 4 : 16];
        b.get(family == AF_INET ? 4 : 8, ip);
        try {
            int scope = family == AF_INET ? 0 : b.getInt(24);
            // getByAddress gives an IPv4-mapped address as the IPv4 one, as libcore does.
            return scope == 0 ? InetAddress.getByAddress(ip) : Inet6Address.getByAddress(null, ip, scope);
        } catch (UnknownHostException e) {
            throw new IllegalArgumentException(e);
        }
    }

    private static byte[] sunPath(ByteBuffer b, int length) {
        if (b.getShort(0) != AF_UNIX) {
            throw new IllegalArgumentException("getUnixSocketPath unsupported ss_family: " + b.getShort(0));
        }
        byte[] path = new byte[Math.max(0, Math.min(length, STORAGE) - 2)];
        b.get(2, path);
        return path;
    }

    private static SocketAddress socketAddress(ByteBuffer b, int length) {
        int family = b.getShort(0);
        if (family == AF_INET || family == AF_INET6) return new InetSocketAddress(inetAddress(b), net16(b, 2));
        if (family == AF_UNIX) return make(UnixSocketAddress.class, new Class<?>[] {byte[].class}, sunPath(b, length));
        if (family == AF_NETLINK) return new NetlinkSocketAddress(b.getInt(4), b.getInt(8));
        if (family == AF_PACKET) {
            byte[] hardware = new byte[Math.min(8, b.get(11) & 0xff)];
            b.get(12, hardware);
            return new PacketSocketAddress(net16(b, 2), b.getInt(4), b.getShort(8) & 0xffff, b.get(10) & 0xff,
                    hardware);
        }
        throw new IllegalArgumentException("unsupported ss_family: " + family);
    }

    /** The address a call wrote, put into the caller's object: accept's and recvmsg's peer. */
    private static void fill(SocketAddress into, ByteBuffer b, int length) {
        if (into instanceof InetSocketAddress) {
            fillInet((InetSocketAddress) into, b);
        } else if (into instanceof UnixSocketAddress) {
            set(UnixSocketAddress.class, "sun_path", into, sunPath(b, length));
        } else if (into instanceof VmSocketAddress) {
            if (b.getShort(0) != AF_VSOCK) return;
            set(VmSocketAddress.class, "svmPort", into, b.getInt(4));
            set(VmSocketAddress.class, "svmCid", into, b.getInt(8));
        } else if (into != null) {
            throw new UnsupportedOperationException("unsupported SocketAddress subclass");
        }
    }

    private static void fillInet(InetSocketAddress into, ByteBuffer b) {
        InetAddress from = inetAddress(b);
        try {
            Field f = InetSocketAddress.class.getDeclaredField("holder");
            f.setAccessible(true);
            Object holder = f.get(into);
            set(holder.getClass(), "addr", holder, from);
            set(holder.getClass(), "port", holder, net16(b, 2));
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    // The members libcore's natives reach by JNI, which looks at no access.
    private static void set(Class<?> c, String field, Object of, Object value) {
        try {
            Field f = c.getDeclaredField(field);
            f.setAccessible(true);
            f.set(of, value);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }
    private static <T> T make(Class<T> c, Class<?>[] types, Object... values) {
        try {
            Constructor<T> k = c.getDeclaredConstructor(types);
            k.setAccessible(true);
            return k.newInstance(values);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    // --- sockets ---------------------------------------------------------------------------------------

    public static FileDescriptor socket(int domain, int type, int protocol) throws ErrnoException {
        if (domain == AF_PACKET) protocol = (protocol & 0xff) << 8 | (protocol >> 8 & 0xff);  // htons
        return NativeOs.wrap(call("socket", domain, type, protocol));
    }

    public static void socketpair(int domain, int type, int protocol, FileDescriptor fd1, FileDescriptor fd2)
            throws ErrnoException {
        if (fd1 == null) throw new NullPointerException("null fd1");
        if (fd2 == null) throw new NullPointerException("null fd2");
        try (Memory m = Memory.open()) {
            Piece fds = m.zeros(8);
            call("socketpair", domain, type, protocol, fds.address);
            NativeOs.setFd(fd1, fds.bytes.getInt(0));
            NativeOs.setFd(fd2, fds.bytes.getInt(4));
        }
    }

    /** bind, connect. */
    public static void withAddress(String function, FileDescriptor d, InetAddress address, int port)
            throws ErrnoException {
        if (address == null) throw new NullPointerException();
        try (Memory m = Memory.open()) {
            Address a = inetFor(m, function, fd(d), address, port);
            call(function, fd(d), a.pointer(), a.length);
        }
    }

    public static void withAddress(String function, FileDescriptor d, SocketAddress address) throws ErrnoException {
        try (Memory m = Memory.open()) {
            Address a = socketAddress(m, function, fd(d), address);
            call(function, fd(d), a.pointer(), a.length);
        }
    }

    public static void listen(FileDescriptor d, int backlog) throws ErrnoException { call("listen", fd(d), backlog); }

    public static void shutdown(FileDescriptor d, int how) throws ErrnoException { call("shutdown", fd(d), how); }

    public static FileDescriptor accept(FileDescriptor d, SocketAddress peer) throws ErrnoException {
        try (Memory m = Memory.open()) {
            Piece name = m.zeros(STORAGE), length = m.zeros(4);
            length.bytes.putInt(0, STORAGE);
            int client = call("accept", fd(d), peer == null ? 0 : name.address, peer == null ? 0 : length.address);
            try {
                fill(peer, name.bytes, length.bytes.getInt(0));
            } catch (RuntimeException e) {
                NativeOs.close(client);
                throw e;
            }
            return NativeOs.wrap(client);
        }
    }

    /** getsockname, getpeername. */
    public static SocketAddress nameOf(String function, FileDescriptor d) throws ErrnoException {
        try (Memory m = Memory.open()) {
            Piece name = m.zeros(STORAGE), length = m.zeros(4);
            length.bytes.putInt(0, STORAGE);
            call(function, fd(d), name.address, length.address);
            return socketAddress(name.bytes, length.bytes.getInt(0));
        }
    }

    /** `bytes` a byte[] or a ByteBuffer, from its element `offset`; a null address on a connected socket. */
    public static int sendto(FileDescriptor d, Object bytes, int offset, int count, int flags, InetAddress address,
            int port) throws ErrnoException {
        try (Memory m = Memory.open()) {
            Address to = address == null ? NO_ADDRESS : inetFor(m, "sendto", fd(d), address, port);
            return sendto(m, d, bytes, offset, count, flags, to);
        }
    }

    public static int sendto(FileDescriptor d, byte[] bytes, int offset, int count, int flags, SocketAddress address)
            throws ErrnoException {
        try (Memory m = Memory.open()) {
            Address to = address == null ? NO_ADDRESS : socketAddress(m, "sendto", fd(d), address);
            return sendto(m, d, bytes, offset, count, flags, to);
        }
    }

    private static int sendto(Memory m, FileDescriptor d, Object bytes, int offset, int count, int flags, Address to)
            throws ErrnoException {
        AppBytes b = new AppBytes(m, bytes, offset, count, false);
        int n = (int) callLong("sendto", fd(d), b.address, count, flags, to.pointer(), to.length);
        b.keep();
        return n;
    }

    public static int sendto(FileDescriptor d, ByteBuffer buffer, int flags, InetAddress address, int port)
            throws ErrnoException {
        int position = buffer.position();
        int n = sendto(d, buffer, position, buffer.remaining(), flags, address, port);
        if (n > 0) buffer.position(position + n);
        return n;
    }

    public static int recvfrom(FileDescriptor d, Object bytes, int offset, int count, int flags,
            InetSocketAddress from) throws ErrnoException {
        try (Memory m = Memory.open()) {
            Piece name = m.zeros(STORAGE), length = m.zeros(4);
            length.bytes.putInt(0, STORAGE);
            AppBytes b = new AppBytes(m, bytes, offset, count, true);
            int n = (int) callLong("recvfrom", fd(d), b.address, count, flags, from == null ? 0 : name.address,
                    from == null ? 0 : length.address);
            b.readBack(n);
            b.keep();
            int family = name.bytes.getShort(0);  // none from a stream or a peer that shut down
            if (from != null && (family == AF_INET || family == AF_INET6)) fillInet(from, name.bytes);
            return n;
        }
    }

    public static int recvfrom(FileDescriptor d, ByteBuffer buffer, int flags, InetSocketAddress from)
            throws ErrnoException {
        int position = buffer.position();
        int n = recvfrom(d, buffer, position, buffer.remaining(), flags, from);
        if (n > 0) buffer.position(position + n);
        return n;
    }

    // struct msghdr: name, namelen (int), iov, iovlen, control, controllen, flags (int).
    private static final int MSG_NAME = 0, MSG_NAMELEN = 8, MSG_IOV = 16, MSG_IOVLEN = 24, MSG_CONTROL = 32;
    private static final int MSG_CONTROLLEN = 40, MSG_FLAGS = 48, MSGHDR = 56;
    private static final int CMSGHDR = 16;  // len, level (int), type (int), then the data, padded to 8

    private static int padded(int n) { return (n + 7) & ~7; }

    /** What the message holds, without its name. libcore takes remaining() bytes of each buffer from its
     *  first one, whatever its position, and leaves the position. */
    private static AppBytes[] fillMessage(Memory m, Piece header, StructMsghdr msg, boolean read) {
        ByteBuffer[] buffers = msg.msg_iov;
        Piece iov = m.zeros(Math.max(1, buffers.length) * 16);
        AppBytes[] all = new AppBytes[buffers.length];
        for (int i = 0; i < buffers.length; i++) {
            int count = buffers[i].remaining();
            all[i] = buffers[i].isDirect() ? new AppBytes(m, buffers[i], 0, count, read)
                    : new AppBytes(m, buffers[i].array(), 0, count, read);
            iov.bytes.putLong(i * 16, all[i].address).putLong(i * 16 + 8, count);
        }
        header.bytes.putLong(MSG_IOV, iov.address).putLong(MSG_IOVLEN, buffers.length);
        if (msg.msg_control != null && msg.msg_control.length > 0) {
            int size = 0;
            for (StructCmsghdr c : msg.msg_control) size += CMSGHDR + padded(c.cmsg_data.length);
            Piece control = m.zeros(size);
            int at = 0;
            for (StructCmsghdr c : msg.msg_control) {
                control.bytes.putLong(at, CMSGHDR + c.cmsg_data.length).putInt(at + 8, c.cmsg_level)
                        .putInt(at + 12, c.cmsg_type).put(at + CMSGHDR, c.cmsg_data);
                at += CMSGHDR + padded(c.cmsg_data.length);
            }
            header.bytes.putLong(MSG_CONTROL, control.address).putLong(MSG_CONTROLLEN, size);
        }
        header.bytes.putInt(MSG_FLAGS, msg.msg_flags);
        return all;
    }

    public static int sendmsg(FileDescriptor d, StructMsghdr msg, int flags) throws ErrnoException {
        try (Memory m = Memory.open()) {
            Piece header = m.zeros(MSGHDR);
            AppBytes[] all = fillMessage(m, header, msg, false);
            Address to = msg.msg_name == null ? NO_ADDRESS : socketAddress(m, "sendmsg", fd(d), msg.msg_name);
            header.bytes.putLong(MSG_NAME, to.pointer()).putInt(MSG_NAMELEN, to.length);
            int n = (int) callLong("sendmsg", fd(d), header.address, flags);
            for (AppBytes b : all) b.keep();
            return n;
        }
    }

    public static int recvmsg(FileDescriptor d, StructMsghdr msg, int flags) throws ErrnoException, SocketException {
        try (Memory m = Memory.open()) {
            Piece header = m.zeros(MSGHDR), name = m.zeros(STORAGE);
            AppBytes[] all = fillMessage(m, header, msg, true);
            if (msg.msg_name != null) {
                header.bytes.putLong(MSG_NAME, name.address).putInt(MSG_NAMELEN, 28);  // a sockaddr_in6
            }
            int n = (int) callLong("recvmsg", fd(d), header.address, flags);
            int left = n;
            for (AppBytes b : all) {
                int room = b.copy == null ? ((ByteBuffer) b.target).remaining() : b.copy.bytes.capacity();
                int here = Math.min(left, room);
                b.readBack(here);
                b.keep();
                left -= here;
            }
            if (msg.msg_name != null) {
                int length = header.bytes.getInt(MSG_NAMELEN);
                if (length != 28 && length != 16) throw new SocketException("unknown socket address type");
                fill(msg.msg_name, name.bytes, length);
            }
            msg.msg_flags = header.bytes.getInt(MSG_FLAGS);
            int size = (int) header.bytes.getLong(MSG_CONTROLLEN);
            if (size >= CMSGHDR) {
                ByteBuffer control = at(header.bytes.getLong(MSG_CONTROL), size);
                List<StructCmsghdr> got = new ArrayList<>();
                for (int at = 0; at + CMSGHDR <= size; ) {
                    int length = (int) control.getLong(at);
                    if (length < CMSGHDR || at + length > size) break;
                    byte[] data = new byte[length - CMSGHDR];
                    control.get(at + CMSGHDR, data);
                    got.add(new StructCmsghdr(control.getInt(at + 8), control.getInt(at + 12), data));
                    at += padded(length);
                }
                if (!got.isEmpty()) msg.msg_control = got.toArray(new StructCmsghdr[0]);
            }
            return n;
        }
    }

    // --- socket options --------------------------------------------------------------------------------

    /** The option's value, `size` bytes of it; `exact`, IllegalArgumentException for one of another size. */
    private static ByteBuffer option(Memory m, FileDescriptor d, int level, int option, int size, String exact)
            throws ErrnoException {
        Piece value = m.zeros(size), length = m.zeros(4);
        length.bytes.putInt(0, size);
        call("getsockopt", fd(d), level, option, value.address, length.address);
        if (exact != null && length.bytes.getInt(0) != size) {
            throw new IllegalArgumentException(exact + "() unsupported with level " + level + " and option " + option);
        }
        return value.bytes;
    }

    private static void setOption(FileDescriptor d, int level, int option, Piece value) throws ErrnoException {
        call("setsockopt", fd(d), level, option, value.address, value.bytes.capacity());
    }

    public static int getsockoptByte(FileDescriptor d, int level, int option) throws ErrnoException {
        try (Memory m = Memory.open()) {
            return option(m, d, level, option, 1, null).get(0) & 0xff;
        }
    }

    public static int getsockoptInt(FileDescriptor d, int level, int option) throws ErrnoException {
        try (Memory m = Memory.open()) {
            return option(m, d, level, option, 4, null).getInt(0);
        }
    }

    public static InetAddress getsockoptInAddr(FileDescriptor d, int level, int option) throws ErrnoException {
        try (Memory m = Memory.open()) {
            byte[] ip = new byte[4];
            option(m, d, level, option, 4, null).get(0, ip);
            return InetAddress.getByAddress(ip);
        } catch (UnknownHostException e) {
            throw new IllegalArgumentException(e);
        }
    }

    public static StructLinger getsockoptLinger(FileDescriptor d, int level, int option) throws ErrnoException {
        try (Memory m = Memory.open()) {
            ByteBuffer b = option(m, d, level, option, 8, null);
            return new StructLinger(b.getInt(0), b.getInt(4));
        }
    }

    public static StructTimeval getsockoptTimeval(FileDescriptor d, int level, int option) throws ErrnoException {
        try (Memory m = Memory.open()) {
            ByteBuffer b = option(m, d, level, option, 16, "getsockoptTimeval");
            return make(StructTimeval.class, new Class<?>[] {long.class, long.class}, b.getLong(0), b.getLong(8));
        }
    }

    public static StructUcred getsockoptUcred(FileDescriptor d, int level, int option) throws ErrnoException {
        try (Memory m = Memory.open()) {
            ByteBuffer b = option(m, d, level, option, 12, null);
            return new StructUcred(b.getInt(0), b.getInt(4), b.getInt(8));
        }
    }

    public static void setsockoptByte(FileDescriptor d, int level, int option, int value) throws ErrnoException {
        try (Memory m = Memory.open()) {
            Piece p = m.data(1);
            p.bytes.put(0, (byte) value);
            setOption(d, level, option, p);
        }
    }

    public static void setsockoptInt(FileDescriptor d, int level, int option, int value) throws ErrnoException {
        try (Memory m = Memory.open()) {
            Piece p = m.data(4);
            p.bytes.putInt(0, value);
            setOption(d, level, option, p);
        }
    }

    public static void setsockoptIpMreqn(FileDescriptor d, int level, int option, int value) throws ErrnoException {
        try (Memory m = Memory.open()) {
            Piece p = m.zeros(12);  // struct ip_mreqn: the group, the address, the interface
            p.bytes.putInt(8, value);
            setOption(d, level, option, p);
        }
    }

    public static void setsockoptGroupReq(FileDescriptor d, int level, int option, StructGroupReq value)
            throws ErrnoException {
        try (Memory m = Memory.open()) {
            Piece p = m.zeros(8 + STORAGE);  // struct group_req: the interface, then the group's sockaddr
            p.bytes.putInt(0, value.gr_interface);
            p.bytes.put(8, inet(m, value.gr_group, 0, false).piece.bytes, 0, STORAGE);
            setOption(d, level, option, p);
        }
    }

    public static void setsockoptLinger(FileDescriptor d, int level, int option, StructLinger value)
            throws ErrnoException {
        try (Memory m = Memory.open()) {
            Piece p = m.data(8);
            p.bytes.putInt(0, value.l_onoff).putInt(4, value.l_linger);
            setOption(d, level, option, p);
        }
    }

    public static void setsockoptTimeval(FileDescriptor d, int level, int option, StructTimeval value)
            throws ErrnoException {
        if (value == null) throw new NullPointerException("null javaTimeval");
        try (Memory m = Memory.open()) {
            Piece p = m.data(16);
            p.bytes.putLong(0, value.tv_sec).putLong(8, value.tv_usec);
            setOption(d, level, option, p);
        }
    }

    // struct ifreq: the interface's name, 16 bytes, then the value.
    private static Piece ifreq(Memory m, String interfaceName) {
        Piece p = m.zeros(40);
        byte[] name = interfaceName.getBytes(StandardCharsets.UTF_8);
        p.bytes.put(0, name, 0, Math.min(15, name.length));
        return p;
    }

    public static void setsockoptIfreq(FileDescriptor d, int level, int option, String interfaceName)
            throws ErrnoException {
        try (Memory m = Memory.open()) {
            setOption(d, level, option, ifreq(m, interfaceName));
        }
    }

    public static int ioctlInt(FileDescriptor d, int cmd) throws ErrnoException {
        try (Memory m = Memory.open()) {
            Piece value = m.zeros(4);
            call("ioctl", fd(d), cmd & 0xffffffffL, value.address);
            return value.bytes.getInt(0);
        }
    }

    public static InetAddress ioctlInetAddress(FileDescriptor d, int cmd, String interfaceName)
            throws ErrnoException {
        try (Memory m = Memory.open()) {
            Piece req = ifreq(m, interfaceName);
            call("ioctl", fd(d), cmd & 0xffffffffL, req.address);
            return inetAddress(at(req.address + 16, 24));
        }
    }

    /** SIOCGIFFLAGS, SIOCGIFMTU: libcore.io.Os alone has these. */
    public static int ioctlInterface(FileDescriptor d, int cmd, String interfaceName) throws ErrnoException {
        try (Memory m = Memory.open()) {
            Piece req = ifreq(m, interfaceName);
            call("ioctl", fd(d), cmd, req.address);
            return cmd == 0x8913 ? req.bytes.getShort(16) : req.bytes.getInt(16);
        }
    }

    // --- names and interfaces --------------------------------------------------------------------------

    public static InetAddress inet_pton(int family, String address) {
        if (address == null || (family != AF_INET && family != AF_INET6)) return null;
        try (Memory m = Memory.open()) {
            Piece name = m.zeros(STORAGE);
            name.bytes.putShort(0, (short) family);
            int at = family == AF_INET ? 4 : 8;
            return raw("inet_pton", family, m.string(address), name.address + at) == 1 ? inetAddress(name.bytes) : null;
        }
    }

    public static String getnameinfo(InetAddress address, int flags) throws GaiException {
        try (Memory m = Memory.open()) {
            Address a = inet(m, address, 0, false);
            Piece host = m.zeros(1025);  // NI_MAXHOST
            int r = NativeOs.callInt("getnameinfo", a.pointer(), a.length, host.address, 1025, 0, 0, flags);
            if (r != 0) throw new GaiException("getnameinfo", r);
            return NativeOs.stringAt(host.address);
        }
    }

    // struct addrinfo: flags, family, socktype, protocol, addrlen (ints), canonname, addr, next.
    public static InetAddress[] getaddrinfo(String node, StructAddrinfo hints, int netId) throws GaiException {
        if (node == null) return null;
        try (Memory m = Memory.open()) {
            Piece h = m.zeros(48), list = m.zeros(8);
            h.bytes.putInt(0, hints.ai_flags).putInt(4, hints.ai_family).putInt(8, hints.ai_socktype)
                    .putInt(12, hints.ai_protocol);
            int r = raw("android_getaddrinfofornet", m.string(node), 0, h.address, netId, 0, list.address);
            if (r != 0) throw new GaiException("android_getaddrinfo", Math.abs(r));
            List<InetAddress> found = new ArrayList<>();
            long first = list.bytes.getLong(0);
            try {
                for (long p = first; p != 0; ) {
                    ByteBuffer a = at(p, 48);
                    int family = a.getInt(4);
                    if (family == AF_INET || family == AF_INET6) {
                        found.add(inetAddress(at(a.getLong(32), a.getInt(16))));
                    }
                    p = a.getLong(40);
                }
            } finally {
                if (first != 0) NativeOs.callPointer("freeaddrinfo", first, 0);
            }
            return found.isEmpty() ? null : found.toArray(new InetAddress[0]);
        }
    }

    public static String gai_strerror(int error) { return stringOf("gai_strerror", error); }

    public static String if_indextoname(int index) {
        try (Memory m = Memory.open()) {
            return stringOf("if_indextoname", index, m.zeros(16).address);
        }
    }

    public static int if_nametoindex(String name) {
        if (name == null) return 0;
        try (Memory m = Memory.open()) {
            return Math.max(0, raw("if_nametoindex", m.string(name)));
        }
    }

    // struct ifaddrs: next, name, flags (int), addr, netmask, broadaddr, data.
    public static StructIfaddrs[] getifaddrs() throws ErrnoException {
        final int broadcast = OsConstants.IFF_BROADCAST;
        try (Memory m = Memory.open()) {
            Piece list = m.zeros(8);
            call("getifaddrs", list.address);
            List<StructIfaddrs> all = new ArrayList<>();
            long first = list.bytes.getLong(0);
            try {
                for (long p = first; p != 0; ) {
                    ByteBuffer i = at(p, 56);
                    int flags = i.getInt(16);
                    long at = i.getLong(24), mask = i.getLong(32), broad = i.getLong(40);
                    InetAddress address = null, netmask = null, all1 = null;
                    byte[] hardware = null;
                    int family = at == 0 ? 0 : at(at, 2).getShort(0);
                    if (family == AF_INET || family == AF_INET6) {
                        address = interfaceAddress(at);
                        netmask = mask == 0 ? null : interfaceAddress(mask);
                        if (broad != 0 && (flags & broadcast) != 0) all1 = interfaceAddress(broad);
                    } else if (family == AF_PACKET) {
                        ByteBuffer raw = at(at, 20);
                        byte[] own = new byte[Math.min(8, raw.get(11) & 0xff)];
                        raw.get(12, own);
                        for (byte b : own) if (b != 0) hardware = own;
                    }
                    all.add(new StructIfaddrs(NativeOs.stringAt(i.getLong(8)), flags, address, netmask, all1,
                            hardware));
                    p = i.getLong(0);
                }
            } finally {
                if (first != 0) NativeOs.callPointer("freeifaddrs", first, 0);
            }
            return all.toArray(new StructIfaddrs[0]);
        }
    }

    private static InetAddress interfaceAddress(long p) {
        return inetAddress(at(p, at(p, 2).getShort(0) == AF_INET ? 16 : 28));
    }

    // --- the process and its user ----------------------------------------------------------------------

    /** getpgid, setpgid, setsid, setuid and its kin: ids in, an int out. */
    public static int ids(String function, int... ids) throws ErrnoException {
        return call(function, ids.length > 0 ? ids[0] : 0, ids.length > 1 ? ids[1] : 0);
    }

    public static void kill(int pid, int signal) throws ErrnoException { call("kill", pid, signal); }

    public static int waitpid(int pid, Int32Ref status, int options) throws ErrnoException {
        try (Memory m = Memory.open()) {
            Piece s = m.zeros(4);
            int r = call("waitpid", pid, s.address, options);
            if (status != null) status.value = s.bytes.getInt(0);
            return r;
        }
    }

    /** Returns only by throwing. */
    public static void execv(String filename, String[] argv) throws ErrnoException {
        try (Memory m = Memory.open()) {
            call("execv", m.string(filename), m.strings(argv));
        }
    }

    public static void execve(String filename, String[] argv, String[] envp) throws ErrnoException {
        try (Memory m = Memory.open()) {
            call("execve", m.string(filename), m.strings(argv), m.strings(envp));
        }
    }

    public static String[] environ() {
        List<String> all = new ArrayList<>();
        long variable = NativeOs.symbol("environ");
        long p = variable == 0 ? 0 : at(variable, 8).getLong(0);
        for (long s; p != 0 && (s = at(p, 8).getLong(0)) != 0; p += 8) all.add(NativeOs.stringAt(s));
        return all.toArray(new String[0]);
    }

    /** getpwnam_r, getpwuid_r, whose name the exception has, as libcore's. */
    private static StructPasswd passwd(Memory m, String function, long key) throws ErrnoException {
        final int size = 1024;
        Piece pwd = m.zeros(56), text = m.zeros(size), result = m.zeros(8);
        int error = raw(function, key, pwd.address, text.address, size, result.address);
        if (result.bytes.getLong(0) == 0) throw new ErrnoException(function, Math.abs(error));
        // struct passwd in Bionic: name, passwd, uid, gid (ints), gecos, dir, shell.
        ByteBuffer b = pwd.bytes;
        return new StructPasswd(NativeOs.stringAt(b.getLong(0)), b.getInt(16), b.getInt(20),
                NativeOs.stringAt(b.getLong(32)), NativeOs.stringAt(b.getLong(40)));
    }

    public static StructPasswd getpwnam(String name) throws ErrnoException {
        try (Memory m = Memory.open()) {
            return passwd(m, "getpwnam_r", m.string(name));
        }
    }

    public static StructPasswd getpwuid(int uid) throws ErrnoException {
        try (Memory m = Memory.open()) {
            return passwd(m, "getpwuid_r", uid);
        }
    }

    public static StructRlimit getrlimit(int resource) throws ErrnoException {
        try (Memory m = Memory.open()) {
            Piece r = m.zeros(16);
            call("getrlimit", resource, r.address);
            return new StructRlimit(r.bytes.getLong(0), r.bytes.getLong(8));
        }
    }

    public static String strsignal(int signal) { return stringOf("strsignal", signal); }

    /** How many StructCapUserData the version has: _LINUX_CAPABILITY_VERSION_1, _2 and _3. */
    private static int capabilityParts(int version) {
        return version == 0x19980330 ? 1 : version == 0x20071026 || version == 0x20080522 ? 2 : 0;
    }

    private static Piece capabilityHeader(Memory m, StructCapUserHeader header) {
        if (header == null) throw new NullPointerException("header is null");
        Piece h = m.data(8);
        h.bytes.putInt(0, header.version).putInt(4, header.pid);
        return h;
    }

    public static StructCapUserData[] capget(StructCapUserHeader header) throws ErrnoException {
        try (Memory m = Memory.open()) {
            Piece h = capabilityHeader(m, header), data = m.zeros(24);
            int r = raw("capget", h.address, data.address);
            if (r == -OsConstants.EINVAL) header.version = h.bytes.getInt(0);  // the version the kernel prefers
            if (r < 0) throw new ErrnoException("capget", -r);
            StructCapUserData[] all = new StructCapUserData[capabilityParts(h.bytes.getInt(0))];
            for (int i = 0; i < all.length; i++) {
                all[i] = new StructCapUserData(data.bytes.getInt(i * 12), data.bytes.getInt(i * 12 + 4),
                        data.bytes.getInt(i * 12 + 8));
            }
            return all;
        }
    }

    public static void capset(StructCapUserHeader header, StructCapUserData[] data) throws ErrnoException {
        try (Memory m = Memory.open()) {
            Piece h = capabilityHeader(m, header), all = m.zeros(24);
            int parts = capabilityParts(header.version);
            if (data.length != parts) {
                throw new IllegalArgumentException("Unsupported input length " + data.length + " (expected " + parts
                        + ")");
            }
            for (int i = 0; i < parts; i++) {
                if (data[i] == null) throw new NullPointerException("data is null");
                all.bytes.putInt(i * 12, data[i].effective).putInt(i * 12 + 4, data[i].permitted)
                        .putInt(i * 12 + 8, data[i].inheritable);
            }
            call("capset", h.address, all.address);
        }
    }
}
