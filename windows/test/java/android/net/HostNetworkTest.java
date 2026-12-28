// HostNetworkTest -- what ConnectivityManager makes of the host's answer for
// the default network (MacApkHostNetwork.fromHost: Windows' adapter of the
// default route, as windows/host/native_radios.cpp reports it). NsdManager has
// its own test, android/net/nsd/NsdManagerTest.java.
// In android.net for the package-private snapshot; a plain JVM, no host native.
//
//   javac -cp android-framework.jar;macapk-loader.jar -d out windows/test/java/android/net/HostNetworkTest.java
//   MACAPK_LOG_LEVEL=7 java -cp android-framework.jar;macapk-loader.jar;out android.net.HostNetworkTest
// (the log level: Looper logs through a host native a plain JVM does not have).
package android.net;

public final class HostNetworkTest {
    private static int failures;

    private static void check(String what, boolean ok, Object got) {
        System.out.println("  [" + (ok ? "PASS" : "FAIL") + "] " + what + (ok ? "" : ": " + got));
        if (!ok) failures++;
    }

    public static void main(String[] args) throws Exception {
        // A wired PC: Ethernet, not the Wi-Fi the fallback used to claim.
        MacApkHostNetwork.Snapshot wired = MacApkHostNetwork.fromHost(new String[] {
                "12", "6", "1500", "192.168.1.20/24,fe80::1c2d:3e4f:5a6b:7c8d/64", "192.168.1.1",
                "192.168.1.1,2001:4860:4860::8888,192.168.1.1"}, "eth3");
        check("Ethernet (ifType 6) is TRANSPORT_ETHERNET", wired.connected
                && wired.transport == NetworkCapabilities.TRANSPORT_ETHERNET, wired.transport);
        check("the interface keeps the name it was given", "eth3".equals(wired.interfaceName), wired.interfaceName);
        check("the MTU", wired.mtu == 1500, wired.mtu);
        check("both addresses, with their prefix lengths", wired.linkAddresses.size() == 2
                && wired.linkAddresses.get(0).toString().equals("192.168.1.20/24")
                && wired.linkAddresses.get(1).getPrefixLength() == 64 && wired.addresses.size() == 2,
                wired.linkAddresses);
        check("the DNS servers, in order, each once", wired.dnsServers.size() == 2
                && wired.dnsServers.get(0).getHostAddress().equals("192.168.1.1"), wired.dnsServers);

        check("Wi-Fi (ifType 71) is TRANSPORT_WIFI, named wlan0 when the JDK has no name for it",
                wifi().transport == NetworkCapabilities.TRANSPORT_WIFI && "wlan0".equals(wifi().interfaceName),
                wifi().interfaceName);
        check("mobile broadband (ifType 243, 244) is TRANSPORT_CELLULAR",
                MacApkHostNetwork.transportOfIfType(243) == NetworkCapabilities.TRANSPORT_CELLULAR
                        && MacApkHostNetwork.transportOfIfType(244) == NetworkCapabilities.TRANSPORT_CELLULAR, null);
        check("a tunnel or PPP link (ifType 131, 23) is TRANSPORT_VPN",
                MacApkHostNetwork.transportOfIfType(131) == NetworkCapabilities.TRANSPORT_VPN
                        && MacApkHostNetwork.transportOfIfType(23) == NetworkCapabilities.TRANSPORT_VPN, null);
        check("an adapter type nobody knows is a wired link",
                MacApkHostNetwork.transportOfIfType(53) == NetworkCapabilities.TRANSPORT_ETHERNET, null);

        MacApkHostNetwork.Snapshot offline = MacApkHostNetwork.fromHost(new String[0], null);
        check("no default route is offline", !offline.connected && offline.interfaceName == null
                && offline.dnsServers.isEmpty(), offline.connected);
        MacApkHostNetwork.Snapshot odd = MacApkHostNetwork.fromHost(
                new String[] {"x", "", "", "not-an-address/24,10.0.0.2/8", "", "dns.example"}, null);
        check("an answer with junk in it keeps what is good and looks nothing up", odd.connected
                && odd.linkAddresses.size() == 1 && odd.dnsServers.isEmpty() && odd.mtu == 0, odd.linkAddresses);

        rawDns();

        System.out.println(failures == 0 ? "OK" : "FAILED: " + failures);
        System.exit(failures == 0 ? 0 : 1);
    }

    /** DnsResolver's raw query against a server here: the question as RFC 1035 has it, a stray message
     *  passed over, and an answer cut short asked for again over TCP. */
    private static void rawDns() throws Exception {
        byte[] q = DnsResolver.question("a.example.", DnsResolver.CLASS_IN, 16);
        check("a question for TXT", q.length == 12 + 11 + 4 && q[2] == 1 && q[5] == 1 && q[12] == 1 && q[13] == 'a'
                && q[14] == 7 && q[22] == 0 && q[24] == 16 && q[26] == 1, java.util.Arrays.toString(q));
        boolean refused = false;
        try {
            DnsResolver.question("a..example", 1, 1);
        } catch (java.io.IOException e) {
            refused = true;
        }
        check("an empty label is no name", refused, null);

        java.net.InetAddress here = java.net.InetAddress.getLoopbackAddress();
        try (java.net.ServerSocket tcp = new java.net.ServerSocket(0, 1, here);
                java.net.DatagramSocket udp = new java.net.DatagramSocket(tcp.getLocalPort(), here)) {
            Thread server = new Thread(() -> {
                try {
                    java.net.DatagramPacket p = new java.net.DatagramPacket(new byte[512], 512);
                    udp.receive(p);
                    byte[] m = java.util.Arrays.copyOf(p.getData(), p.getLength());
                    m[2] = (byte) 0x83;  // an answer, cut short
                    byte[] stray = m.clone();
                    stray[0] ^= 1;
                    udp.send(new java.net.DatagramPacket(stray, stray.length, p.getSocketAddress()));
                    udp.send(new java.net.DatagramPacket(m, m.length, p.getSocketAddress()));
                    try (java.net.Socket c = tcp.accept()) {
                        byte[] again = new java.io.DataInputStream(c.getInputStream()).readNBytes(2 + m.length);
                        again[4] = (byte) 0x81;
                        again[5] = 3;  // NXDOMAIN
                        c.getOutputStream().write(again);
                    }
                } catch (java.io.IOException e) {
                    e.printStackTrace();
                }
            });
            server.start();
            byte[] answer = DnsResolver.ask(null, new java.net.InetSocketAddress(here, tcp.getLocalPort()), q);
            check("the whole answer, over TCP", answer.length == q.length && answer[0] == q[0]
                    && answer[2] == (byte) 0x81 && (answer[3] & 0xF) == 3, java.util.Arrays.toString(answer));
            server.join();
        }
    }

    private static MacApkHostNetwork.Snapshot wifi() {
        return MacApkHostNetwork.fromHost(new String[] {"7", "71", "1500", "10.0.0.5/24", "10.0.0.1", "10.0.0.1"}, null);
    }
}
