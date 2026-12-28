package android.net.ssl;

import javax.net.ssl.SSLEngine;
import javax.net.ssl.SSLException;

/**
 * API 29's static helpers for the extras of the platform's Conscrypt engines, as SSLSockets has for its
 * sockets. The JDK's engines are not Conscrypt's: none is supported, and AOSP's methods refuse such an engine.
 *
 * Source: libcore's external/conscrypt/platform/src/main/java/android/net/ssl/SSLEngines.java
 */
public class SSLEngines {
    private SSLEngines() {}

    public static boolean isSupportedEngine(SSLEngine engine) { return false; }

    private static void checkSupported(SSLEngine e) {
        if (!isSupportedEngine(e)) {
            throw new IllegalArgumentException("Engine is not a supported engine.");
        }
    }

    public static void setUseSessionTickets(SSLEngine engine, boolean useSessionTickets) { checkSupported(engine); }

    public static byte[] exportKeyingMaterial(SSLEngine engine, String label, byte[] context, int length)
            throws SSLException {
        checkSupported(engine);
        return null;
    }
}
