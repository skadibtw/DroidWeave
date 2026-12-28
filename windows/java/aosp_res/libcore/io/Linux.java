package libcore.io;

/**
 * Win.apk's libcore.io.Linux: the Os that {@code Libcore.rawOs} and {@code Libcore.os} (through
 * BlockGuardOs) wrap. AOSP's is all natives (libcore_io_Linux.cpp), which HotSpot has no library
 * for; android-all's class came into aosp-resources.jar with the classes that name it, and every
 * call threw UnsatisfiedLinkError (AliExpress' LinuxTaskTracker reads {@code Libcore.os.sysconf}
 * by reflection during its first activity's onCreate). This one, compiled over android-all's in
 * build_aosp_res.sh, answers each call as android.system.Os does: Win.apk's Os already answers
 * them as a phone does (its natives are the host's). The descriptors' fdsan tags, which Win.apk has
 * none of, answer as bionic does for a descriptor with no owner.
 *
 * The method list is libcore.io.Os of android-all 14; the bodies were generated from it and
 * android.system.Os's statics, so a call Win.apk's Os learns later is one line here.
 */
public final class Linux implements Os {
    Linux() {}

    @Override public java.io.FileDescriptor accept(java.io.FileDescriptor a0, java.net.SocketAddress a1) throws android.system.ErrnoException, java.net.SocketException {
        return android.system.Os.accept(a0, a1);
    }

    @Override public boolean access(java.lang.String a0, int a1) throws android.system.ErrnoException {
        return android.system.Os.access(a0, a1);
    }

    @Override public java.net.InetAddress[] android_getaddrinfo(java.lang.String a0, android.system.StructAddrinfo a1, int a2) throws android.system.GaiException {
        return android.system.Os.android_getaddrinfo(a0, a1, a2);
    }

    @Override public void bind(java.io.FileDescriptor a0, java.net.InetAddress a1, int a2) throws android.system.ErrnoException, java.net.SocketException {
        android.system.Os.bind(a0, a1, a2);
    }

    @Override public void bind(java.io.FileDescriptor a0, java.net.SocketAddress a1) throws android.system.ErrnoException, java.net.SocketException {
        android.system.Os.bind(a0, a1);
    }

    @Override public android.system.StructCapUserData[] capget(android.system.StructCapUserHeader a0) throws android.system.ErrnoException {
        return android.system.Os.capget(a0);
    }

    @Override public void capset(android.system.StructCapUserHeader a0, android.system.StructCapUserData[] a1) throws android.system.ErrnoException {
        android.system.Os.capset(a0, a1);
    }

    @Override public void chmod(java.lang.String a0, int a1) throws android.system.ErrnoException {
        android.system.Os.chmod(a0, a1);
    }

    @Override public void chown(java.lang.String a0, int a1, int a2) throws android.system.ErrnoException {
        android.system.Os.chown(a0, a1, a2);
    }

    @Override public void close(java.io.FileDescriptor a0) throws android.system.ErrnoException {
        android.system.Os.close(a0);
    }

    @Override public void android_fdsan_exchange_owner_tag(java.io.FileDescriptor a0, long a1, long a2) {
        
    }

    @Override public long android_fdsan_get_owner_tag(java.io.FileDescriptor a0) {
        return 0;
    }

    @Override public java.lang.String android_fdsan_get_tag_type(long a0) {
        return "unowned";
    }

    @Override public long android_fdsan_get_tag_value(long a0) {
        return 0;
    }

    @Override public void connect(java.io.FileDescriptor a0, java.net.InetAddress a1, int a2) throws android.system.ErrnoException, java.net.SocketException {
        android.system.Os.connect(a0, a1, a2);
    }

    @Override public void connect(java.io.FileDescriptor a0, java.net.SocketAddress a1) throws android.system.ErrnoException, java.net.SocketException {
        android.system.Os.connect(a0, a1);
    }

    @Override public java.io.FileDescriptor dup(java.io.FileDescriptor a0) throws android.system.ErrnoException {
        return android.system.Os.dup(a0);
    }

    @Override public java.io.FileDescriptor dup2(java.io.FileDescriptor a0, int a1) throws android.system.ErrnoException {
        return android.system.Os.dup2(a0, a1);
    }

    @Override public java.lang.String[] environ() {
        return android.system.Os.environ();
    }

    @Override public void execv(java.lang.String a0, java.lang.String[] a1) throws android.system.ErrnoException {
        android.system.Os.execv(a0, a1);
    }

    @Override public void execve(java.lang.String a0, java.lang.String[] a1, java.lang.String[] a2) throws android.system.ErrnoException {
        android.system.Os.execve(a0, a1, a2);
    }

    @Override public void fchmod(java.io.FileDescriptor a0, int a1) throws android.system.ErrnoException {
        android.system.Os.fchmod(a0, a1);
    }

    @Override public void fchown(java.io.FileDescriptor a0, int a1, int a2) throws android.system.ErrnoException {
        android.system.Os.fchown(a0, a1, a2);
    }

    @Override public int fcntlInt(java.io.FileDescriptor a0, int a1, int a2) throws android.system.ErrnoException {
        return android.system.Os.fcntlInt(a0, a1, a2);
    }

    @Override public int fcntlVoid(java.io.FileDescriptor a0, int a1) throws android.system.ErrnoException {
        return android.system.Os.fcntlVoid(a0, a1);
    }

    @Override public void fdatasync(java.io.FileDescriptor a0) throws android.system.ErrnoException {
        android.system.Os.fdatasync(a0);
    }

    @Override public android.system.StructStat fstat(java.io.FileDescriptor a0) throws android.system.ErrnoException {
        return android.system.Os.fstat(a0);
    }

    @Override public android.system.StructStatVfs fstatvfs(java.io.FileDescriptor a0) throws android.system.ErrnoException {
        return android.system.Os.fstatvfs(a0);
    }

    @Override public void fsync(java.io.FileDescriptor a0) throws android.system.ErrnoException {
        android.system.Os.fsync(a0);
    }

    @Override public void ftruncate(java.io.FileDescriptor a0, long a1) throws android.system.ErrnoException {
        android.system.Os.ftruncate(a0, a1);
    }

    @Override public java.lang.String gai_strerror(int a0) {
        return android.system.Os.gai_strerror(a0);
    }

    @Override public int getegid() {
        return android.system.Os.getegid();
    }

    @Override public int geteuid() {
        return android.system.Os.geteuid();
    }

    @Override public int getgid() {
        return android.system.Os.getgid();
    }

    @Override public java.lang.String getenv(java.lang.String a0) {
        return android.system.Os.getenv(a0);
    }

    @Override public java.lang.String getnameinfo(java.net.InetAddress a0, int a1) throws android.system.GaiException {
        return android.system.Os.getnameinfo(a0, a1);
    }

    @Override public java.net.SocketAddress getpeername(java.io.FileDescriptor a0) throws android.system.ErrnoException {
        return android.system.Os.getpeername(a0);
    }

    @Override public int getpgid(int a0) throws android.system.ErrnoException {
        return android.system.Os.getpgid(a0);
    }

    @Override public int getpid() {
        return android.system.Os.getpid();
    }

    @Override public int getppid() {
        return android.system.Os.getppid();
    }

    @Override public android.system.StructPasswd getpwnam(java.lang.String a0) throws android.system.ErrnoException {
        return android.system.Os.getpwnam(a0);
    }

    @Override public android.system.StructPasswd getpwuid(int a0) throws android.system.ErrnoException {
        return android.system.Os.getpwuid(a0);
    }

    @Override public android.system.StructRlimit getrlimit(int a0) throws android.system.ErrnoException {
        return android.system.Os.getrlimit(a0);
    }

    @Override public java.net.SocketAddress getsockname(java.io.FileDescriptor a0) throws android.system.ErrnoException {
        return android.system.Os.getsockname(a0);
    }

    @Override public int getsockoptByte(java.io.FileDescriptor a0, int a1, int a2) throws android.system.ErrnoException {
        return android.system.Os.getsockoptByte(a0, a1, a2);
    }

    @Override public java.net.InetAddress getsockoptInAddr(java.io.FileDescriptor a0, int a1, int a2) throws android.system.ErrnoException {
        return android.system.Os.getsockoptInAddr(a0, a1, a2);
    }

    @Override public int getsockoptInt(java.io.FileDescriptor a0, int a1, int a2) throws android.system.ErrnoException {
        return android.system.Os.getsockoptInt(a0, a1, a2);
    }

    @Override public android.system.StructLinger getsockoptLinger(java.io.FileDescriptor a0, int a1, int a2) throws android.system.ErrnoException {
        return android.system.Os.getsockoptLinger(a0, a1, a2);
    }

    @Override public android.system.StructTimeval getsockoptTimeval(java.io.FileDescriptor a0, int a1, int a2) throws android.system.ErrnoException {
        return android.system.Os.getsockoptTimeval(a0, a1, a2);
    }

    @Override public android.system.StructUcred getsockoptUcred(java.io.FileDescriptor a0, int a1, int a2) throws android.system.ErrnoException {
        return android.system.Os.getsockoptUcred(a0, a1, a2);
    }

    @Override public int gettid() {
        return android.system.Os.gettid();
    }

    @Override public int getuid() {
        return android.system.Os.getuid();
    }

    @Override public byte[] getxattr(java.lang.String a0, java.lang.String a1) throws android.system.ErrnoException {
        return android.system.Os.getxattr(a0, a1);
    }

    @Override public android.system.StructIfaddrs[] getifaddrs() throws android.system.ErrnoException {
        return android.system.Os.getifaddrs();
    }

    @Override public java.lang.String if_indextoname(int a0) {
        return android.system.Os.if_indextoname(a0);
    }

    @Override public int if_nametoindex(java.lang.String a0) {
        return android.system.Os.if_nametoindex(a0);
    }

    @Override public java.net.InetAddress inet_pton(int a0, java.lang.String a1) {
        return android.system.Os.inet_pton(a0, a1);
    }

    @Override public int ioctlFlags(java.io.FileDescriptor a0, java.lang.String a1) throws android.system.ErrnoException {
        return com.macapk.loader.OsCalls.ioctlInterface(a0, 0x8913, a1);  // SIOCGIFFLAGS
    }

    @Override public java.net.InetAddress ioctlInetAddress(java.io.FileDescriptor a0, int a1, java.lang.String a2) throws android.system.ErrnoException {
        return android.system.Os.ioctlInetAddress(a0, a1, a2);
    }

    @Override public int ioctlInt(java.io.FileDescriptor a0, int a1) throws android.system.ErrnoException {
        return android.system.Os.ioctlInt(a0, a1);
    }

    @Override public int ioctlMTU(java.io.FileDescriptor a0, java.lang.String a1) throws android.system.ErrnoException {
        return com.macapk.loader.OsCalls.ioctlInterface(a0, 0x8921, a1);  // SIOCGIFMTU
    }

    @Override public boolean isatty(java.io.FileDescriptor a0) {
        return android.system.Os.isatty(a0);
    }

    @Override public void kill(int a0, int a1) throws android.system.ErrnoException {
        android.system.Os.kill(a0, a1);
    }

    @Override public void lchown(java.lang.String a0, int a1, int a2) throws android.system.ErrnoException {
        android.system.Os.lchown(a0, a1, a2);
    }

    @Override public void link(java.lang.String a0, java.lang.String a1) throws android.system.ErrnoException {
        android.system.Os.link(a0, a1);
    }

    @Override public void listen(java.io.FileDescriptor a0, int a1) throws android.system.ErrnoException {
        android.system.Os.listen(a0, a1);
    }

    @Override public java.lang.String[] listxattr(java.lang.String a0) throws android.system.ErrnoException {
        return android.system.Os.listxattr(a0);
    }

    @Override public long lseek(java.io.FileDescriptor a0, long a1, int a2) throws android.system.ErrnoException {
        return android.system.Os.lseek(a0, a1, a2);
    }

    @Override public android.system.StructStat lstat(java.lang.String a0) throws android.system.ErrnoException {
        return android.system.Os.lstat(a0);
    }

    @Override public java.io.FileDescriptor memfd_create(java.lang.String a0, int a1) throws android.system.ErrnoException {
        return android.system.Os.memfd_create(a0, a1);
    }

    @Override public void mincore(long a0, long a1, byte[] a2) throws android.system.ErrnoException {
        android.system.Os.mincore(a0, a1, a2);
    }

    @Override public void mkdir(java.lang.String a0, int a1) throws android.system.ErrnoException {
        android.system.Os.mkdir(a0, a1);
    }

    @Override public void mkfifo(java.lang.String a0, int a1) throws android.system.ErrnoException {
        android.system.Os.mkfifo(a0, a1);
    }

    @Override public void mlock(long a0, long a1) throws android.system.ErrnoException {
        android.system.Os.mlock(a0, a1);
    }

    @Override public long mmap(long a0, long a1, int a2, int a3, java.io.FileDescriptor a4, long a5) throws android.system.ErrnoException {
        return android.system.Os.mmap(a0, a1, a2, a3, a4, a5);
    }

    @Override public void msync(long a0, long a1, int a2) throws android.system.ErrnoException {
        android.system.Os.msync(a0, a1, a2);
    }

    @Override public void munlock(long a0, long a1) throws android.system.ErrnoException {
        android.system.Os.munlock(a0, a1);
    }

    @Override public void munmap(long a0, long a1) throws android.system.ErrnoException {
        android.system.Os.munmap(a0, a1);
    }

    @Override public java.io.FileDescriptor open(java.lang.String a0, int a1, int a2) throws android.system.ErrnoException {
        return android.system.Os.open(a0, a1, a2);
    }

    @Override public java.io.FileDescriptor[] pipe2(int a0) throws android.system.ErrnoException {
        return android.system.Os.pipe2(a0);
    }

    @Override public int poll(android.system.StructPollfd[] a0, int a1) throws android.system.ErrnoException {
        return android.system.Os.poll(a0, a1);
    }

    @Override public void posix_fallocate(java.io.FileDescriptor a0, long a1, long a2) throws android.system.ErrnoException {
        android.system.Os.posix_fallocate(a0, a1, a2);
    }

    @Override public int prctl(int a0, long a1, long a2, long a3, long a4) throws android.system.ErrnoException {
        return android.system.Os.prctl(a0, a1, a2, a3, a4);
    }

    @Override public int pread(java.io.FileDescriptor a0, java.nio.ByteBuffer a1, long a2) throws android.system.ErrnoException, java.io.InterruptedIOException {
        return android.system.Os.pread(a0, a1, a2);
    }

    @Override public int pread(java.io.FileDescriptor a0, byte[] a1, int a2, int a3, long a4) throws android.system.ErrnoException, java.io.InterruptedIOException {
        return android.system.Os.pread(a0, a1, a2, a3, a4);
    }

    @Override public int pwrite(java.io.FileDescriptor a0, java.nio.ByteBuffer a1, long a2) throws android.system.ErrnoException, java.io.InterruptedIOException {
        return android.system.Os.pwrite(a0, a1, a2);
    }

    @Override public int pwrite(java.io.FileDescriptor a0, byte[] a1, int a2, int a3, long a4) throws android.system.ErrnoException, java.io.InterruptedIOException {
        return android.system.Os.pwrite(a0, a1, a2, a3, a4);
    }

    @Override public int read(java.io.FileDescriptor a0, java.nio.ByteBuffer a1) throws android.system.ErrnoException, java.io.InterruptedIOException {
        return android.system.Os.read(a0, a1);
    }

    @Override public int read(java.io.FileDescriptor a0, byte[] a1, int a2, int a3) throws android.system.ErrnoException, java.io.InterruptedIOException {
        return android.system.Os.read(a0, a1, a2, a3);
    }

    @Override public java.lang.String readlink(java.lang.String a0) throws android.system.ErrnoException {
        return android.system.Os.readlink(a0);
    }

    @Override public java.lang.String realpath(java.lang.String a0) throws android.system.ErrnoException {
        return android.system.Os.realpath(a0);
    }

    @Override public int readv(java.io.FileDescriptor a0, java.lang.Object[] a1, int[] a2, int[] a3) throws android.system.ErrnoException, java.io.InterruptedIOException {
        return android.system.Os.readv(a0, a1, a2, a3);
    }

    @Override public int recvfrom(java.io.FileDescriptor a0, java.nio.ByteBuffer a1, int a2, java.net.InetSocketAddress a3) throws android.system.ErrnoException, java.net.SocketException {
        return android.system.Os.recvfrom(a0, a1, a2, a3);
    }

    @Override public int recvfrom(java.io.FileDescriptor a0, byte[] a1, int a2, int a3, int a4, java.net.InetSocketAddress a5) throws android.system.ErrnoException, java.net.SocketException {
        return android.system.Os.recvfrom(a0, a1, a2, a3, a4, a5);
    }

    @Override public int recvmsg(java.io.FileDescriptor a0, android.system.StructMsghdr a1, int a2) throws android.system.ErrnoException, java.net.SocketException {
        return android.system.Os.recvmsg(a0, a1, a2);
    }

    @Override public void remove(java.lang.String a0) throws android.system.ErrnoException {
        android.system.Os.remove(a0);
    }

    @Override public void removexattr(java.lang.String a0, java.lang.String a1) throws android.system.ErrnoException {
        android.system.Os.removexattr(a0, a1);
    }

    @Override public void rename(java.lang.String a0, java.lang.String a1) throws android.system.ErrnoException {
        android.system.Os.rename(a0, a1);
    }

    @Override public int sendmsg(java.io.FileDescriptor a0, android.system.StructMsghdr a1, int a2) throws android.system.ErrnoException, java.net.SocketException {
        return android.system.Os.sendmsg(a0, a1, a2);
    }

    @Override public int sendto(java.io.FileDescriptor a0, java.nio.ByteBuffer a1, int a2, java.net.InetAddress a3, int a4) throws android.system.ErrnoException, java.net.SocketException {
        return android.system.Os.sendto(a0, a1, a2, a3, a4);
    }

    @Override public int sendto(java.io.FileDescriptor a0, byte[] a1, int a2, int a3, int a4, java.net.InetAddress a5, int a6) throws android.system.ErrnoException, java.net.SocketException {
        return android.system.Os.sendto(a0, a1, a2, a3, a4, a5, a6);
    }

    @Override public int sendto(java.io.FileDescriptor a0, byte[] a1, int a2, int a3, int a4, java.net.SocketAddress a5) throws android.system.ErrnoException, java.net.SocketException {
        return android.system.Os.sendto(a0, a1, a2, a3, a4, a5);
    }

    @Override public long sendfile(java.io.FileDescriptor a0, java.io.FileDescriptor a1, android.system.Int64Ref a2, long a3) throws android.system.ErrnoException {
        return android.system.Os.sendfile(a0, a1, a2, a3);
    }

    @Override public void setegid(int a0) throws android.system.ErrnoException {
        android.system.Os.setegid(a0);
    }

    @Override public void setenv(java.lang.String a0, java.lang.String a1, boolean a2) throws android.system.ErrnoException {
        android.system.Os.setenv(a0, a1, a2);
    }

    @Override public void seteuid(int a0) throws android.system.ErrnoException {
        android.system.Os.seteuid(a0);
    }

    @Override public void setgid(int a0) throws android.system.ErrnoException {
        android.system.Os.setgid(a0);
    }

    @Override public void setpgid(int a0, int a1) throws android.system.ErrnoException {
        android.system.Os.setpgid(a0, a1);
    }

    @Override public void setregid(int a0, int a1) throws android.system.ErrnoException {
        android.system.Os.setregid(a0, a1);
    }

    @Override public void setreuid(int a0, int a1) throws android.system.ErrnoException {
        android.system.Os.setreuid(a0, a1);
    }

    @Override public int setsid() throws android.system.ErrnoException {
        return android.system.Os.setsid();
    }

    @Override public void setsockoptByte(java.io.FileDescriptor a0, int a1, int a2, int a3) throws android.system.ErrnoException {
        android.system.Os.setsockoptByte(a0, a1, a2, a3);
    }

    @Override public void setsockoptIfreq(java.io.FileDescriptor a0, int a1, int a2, java.lang.String a3) throws android.system.ErrnoException {
        android.system.Os.setsockoptIfreq(a0, a1, a2, a3);
    }

    @Override public void setsockoptInt(java.io.FileDescriptor a0, int a1, int a2, int a3) throws android.system.ErrnoException {
        android.system.Os.setsockoptInt(a0, a1, a2, a3);
    }

    @Override public void setsockoptIpMreqn(java.io.FileDescriptor a0, int a1, int a2, int a3) throws android.system.ErrnoException {
        android.system.Os.setsockoptIpMreqn(a0, a1, a2, a3);
    }

    @Override public void setsockoptGroupReq(java.io.FileDescriptor a0, int a1, int a2, android.system.StructGroupReq a3) throws android.system.ErrnoException {
        android.system.Os.setsockoptGroupReq(a0, a1, a2, a3);
    }

    @Override public void setsockoptLinger(java.io.FileDescriptor a0, int a1, int a2, android.system.StructLinger a3) throws android.system.ErrnoException {
        android.system.Os.setsockoptLinger(a0, a1, a2, a3);
    }

    @Override public void setsockoptTimeval(java.io.FileDescriptor a0, int a1, int a2, android.system.StructTimeval a3) throws android.system.ErrnoException {
        android.system.Os.setsockoptTimeval(a0, a1, a2, a3);
    }

    @Override public void setuid(int a0) throws android.system.ErrnoException {
        android.system.Os.setuid(a0);
    }

    @Override public void setxattr(java.lang.String a0, java.lang.String a1, byte[] a2, int a3) throws android.system.ErrnoException {
        android.system.Os.setxattr(a0, a1, a2, a3);
    }

    @Override public void shutdown(java.io.FileDescriptor a0, int a1) throws android.system.ErrnoException {
        android.system.Os.shutdown(a0, a1);
    }

    @Override public java.io.FileDescriptor socket(int a0, int a1, int a2) throws android.system.ErrnoException {
        return android.system.Os.socket(a0, a1, a2);
    }

    @Override public void socketpair(int a0, int a1, int a2, java.io.FileDescriptor a3, java.io.FileDescriptor a4) throws android.system.ErrnoException {
        android.system.Os.socketpair(a0, a1, a2, a3, a4);
    }

    @Override public long splice(java.io.FileDescriptor a0, android.system.Int64Ref a1, java.io.FileDescriptor a2, android.system.Int64Ref a3, long a4, int a5) throws android.system.ErrnoException {
        return android.system.Os.splice(a0, a1, a2, a3, a4, a5);
    }

    @Override public android.system.StructStat stat(java.lang.String a0) throws android.system.ErrnoException {
        return android.system.Os.stat(a0);
    }

    @Override public android.system.StructStatVfs statvfs(java.lang.String a0) throws android.system.ErrnoException {
        return android.system.Os.statvfs(a0);
    }

    @Override public java.lang.String strerror(int a0) {
        return android.system.Os.strerror(a0);
    }

    @Override public java.lang.String strsignal(int a0) {
        return android.system.Os.strsignal(a0);
    }

    @Override public void symlink(java.lang.String a0, java.lang.String a1) throws android.system.ErrnoException {
        android.system.Os.symlink(a0, a1);
    }

    @Override public long sysconf(int a0) {
        return android.system.Os.sysconf(a0);
    }

    @Override public void tcdrain(java.io.FileDescriptor a0) throws android.system.ErrnoException {
        android.system.Os.tcdrain(a0);
    }

    @Override public void tcsendbreak(java.io.FileDescriptor a0, int a1) throws android.system.ErrnoException {
        android.system.Os.tcsendbreak(a0, a1);
    }

    @Override public int umask(int a0) {
        return android.system.Os.umask(a0);
    }

    @Override public android.system.StructUtsname uname() {
        return android.system.Os.uname();
    }

    @Override public void unlink(java.lang.String a0) throws android.system.ErrnoException {
        android.system.Os.unlink(a0);
    }

    @Override public void unsetenv(java.lang.String a0) throws android.system.ErrnoException {
        android.system.Os.unsetenv(a0);
    }

    @Override public int waitpid(int a0, android.system.Int32Ref a1, int a2) throws android.system.ErrnoException {
        return android.system.Os.waitpid(a0, a1, a2);
    }

    @Override public int write(java.io.FileDescriptor a0, java.nio.ByteBuffer a1) throws android.system.ErrnoException, java.io.InterruptedIOException {
        return android.system.Os.write(a0, a1);
    }

    @Override public int write(java.io.FileDescriptor a0, byte[] a1, int a2, int a3) throws android.system.ErrnoException, java.io.InterruptedIOException {
        return android.system.Os.write(a0, a1, a2, a3);
    }

    @Override public int writev(java.io.FileDescriptor a0, java.lang.Object[] a1, int[] a2, int[] a3) throws android.system.ErrnoException, java.io.InterruptedIOException {
        return android.system.Os.writev(a0, a1, a2, a3);
    }
}
