// EagerClassesJarTest -- AppClassLoader.hasEagerClassesJar asks the loader's
// URL classpath for a classes.jar that exists on disk, without URL-decoding a
// literal '+' in the path to a space. A plain JVM:
//
//   javac -cp "<android-framework.jar>;<macapk-loader.jar>" -d out windows/test/java/com/macapk/loader/EagerClassesJarTest.java
//   java -cp "<android-framework.jar>;<macapk-loader.jar>;out" com.macapk.loader.EagerClassesJarTest
//
// Prints ALL PASSED and exits 0 when every check passes.
package com.macapk.loader;

import java.io.IOException;
import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLConnection;
import java.net.URLStreamHandler;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.stream.Stream;

public final class EagerClassesJarTest {

    static int failed = 0;

    /** A URL handler for the non-file checks that refuses any connection. */
    static final URLStreamHandler NO_CONNECT = new URLStreamHandler() {
        @Override
        protected URLConnection openConnection(URL u) {
            throw new AssertionError("the test must not open a URL: " + u);
        }
    };

    static void eq(String what, Object got, Object want) {
        if (got == null ? want == null : got.equals(want)) return;
        failed++;
        System.err.println("FAIL " + what + ": got <" + got + "> want <" + want + ">");
    }

    static boolean eager(Path root, URL... urls) throws Exception {
        Path appDir = Files.createTempDirectory(root, "app-");
        try (AppClassLoader app = new AppClassLoader(urls, EagerClassesJarTest.class.getClassLoader(),
                null, appDir.toFile(), null, null)) {
            Method m = AppClassLoader.class.getDeclaredMethod("hasEagerClassesJar");
            m.setAccessible(true);
            return (Boolean) m.invoke(app);
        }
    }

    static Path jar(Path dir) throws Exception {
        Path d = Files.createDirectories(dir);
        Path f = d.resolve("classes.jar");
        Files.writeString(f, "jar", StandardCharsets.UTF_8);
        return f;
    }

    static void deleteTree(Path root) throws IOException {
        try (Stream<Path> walk = Files.walk(root)) {
            walk.sorted(Comparator.reverseOrder()).forEach(p -> {
                try {
                    Files.deleteIfExists(p);
                } catch (IOException e) {
                    throw new java.io.UncheckedIOException(e);
                }
            });
        } catch (java.io.UncheckedIOException e) {
            throw e.getCause();
        }
    }

    public static void main(String[] args) throws Exception {
        Path tmp = Files.createTempDirectory("eager-classes-jar-test");
        try {
            Path plus = jar(tmp.resolve("synthetic+-+dir,+plus+and+more"));
            eq("literal '+' in the path", eager(tmp, plus.toUri().toURL()), true);

            Path space = jar(tmp.resolve("with space"));
            eq("space in the path", eager(tmp, space.toUri().toURL()), true);

            Path unicode = jar(tmp.resolve("юникод 空 テスト"));
            eq("Unicode in the path", eager(tmp, unicode.toUri().toURL()), true);

            Path combined = jar(tmp.resolve("plus+ and space юникод"));
            eq("'+', space and Unicode in the path", eager(tmp, combined.toUri().toURL()), true);

            Path missing = tmp.resolve("missing").resolve("classes.jar");
            eq("missing classes.jar", eager(tmp, missing.toUri().toURL()), false);

            eq("jar: URL is not a local classes.jar",
                    eager(tmp, new URL(null, "jar:" + plus.toUri().toURL() + "!/", NO_CONNECT)), false);
            eq("http: URL is not a local classes.jar",
                    eager(tmp, new URL(null, "http://example.invalid/classes.jar", NO_CONNECT)), false);

            // An unreadable file URL stays on the "assume the jar is there" side.
            eq("file URL with authority falls back to true",
                    eager(tmp, new URL("file://server/share/classes.jar")), true);
        } finally {
            try {
                deleteTree(tmp);
            } catch (IOException e) {
                failed++;
                System.err.println("FAIL cleanup " + tmp + ": " + e);
            }
        }

        if (failed > 0) {
            System.err.println(failed + " check(s) failed");
            System.exit(1);
        }
        System.out.println("ALL PASSED");
    }
}
