// PreloadDependenciesTest -- AppClassLoader.preloadDependencies and the
// DT_NEEDED preload on a host whose native libraries are DLL stubs (Windows).
// The guest linker maps the ELF's dependencies and runs their constructors
// itself, and only the library Java explicitly loads gets JNI_OnLoad; on other
// hosts the Java-side preload of the DT_NEEDED closure is still what runs.
// A plain JVM with a JDK (the test synthesizes the ELF files and a probe
// NativeLoaderShim in a child JVM):
//
//   javac -cp "<android-framework.jar>;<macapk-loader.jar>" -d out windows/test/java/com/macapk/loader/PreloadDependenciesTest.java
//   java -cp "<android-framework.jar>;<macapk-loader.jar>;out" com.macapk.loader.PreloadDependenciesTest
//
// Prints ALL PASSED and exits 0 when every check passes.
package com.macapk.loader;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.URL;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;
import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;

public final class PreloadDependenciesTest {

    static int failed = 0;

    static void eq(String what, Object got, Object want) {
        if (got == null ? want == null : got.equals(want)) return;
        failed++;
        System.err.println("FAIL " + what + ": got <" + got + "> want <" + want + ">");
    }

    /** A minimal ELF64 LE .so whose only contents are a PT_DYNAMIC section
     *  naming `needed` as DT_NEEDED entries, as ElfReader reads them. */
    static void writeElf(Path file, String... needed) throws IOException {
        byte[] names = new byte[1];
        int[] offsets = new int[needed.length];
        int len = 1;
        for (int i = 0; i < needed.length; i++) {
            offsets[i] = len;
            byte[] b = needed[i].getBytes(StandardCharsets.UTF_8);
            if (len + b.length + 1 > names.length) {
                names = Arrays.copyOf(names, Math.max(names.length * 2, len + b.length + 1));
            }
            System.arraycopy(b, 0, names, len, b.length);
            len += b.length;
            names[len++] = 0;
        }
        byte[] strtab = Arrays.copyOf(names, len);

        int phOff = 64, phSize = 56;
        int dynSize = 16 * (needed.length + 3);     // NEEDED*, STRTAB, STRSZ, NULL
        int dynOff = phOff + phSize;
        int strtabOff = dynOff + dynSize;
        ByteBuffer b = ByteBuffer.allocate(strtabOff + strtab.length).order(ByteOrder.LITTLE_ENDIAN);
        // ELF header
        b.put((byte) 0x7f).put((byte) 'E').put((byte) 'L').put((byte) 'F');
        b.put((byte) 2).put((byte) 1).put((byte) 1);          // ELF64, LE, version
        for (int i = 7; i < 16; i++) b.put((byte) 0);
        b.position(16);
        b.putShort((short) 3);                                // ET_DYN
        b.putShort((short) 62);                               // EM_X86_64
        b.putInt(1);                                          // e_version
        b.putLong(0);                                         // e_entry
        b.putLong(phOff);                                     // e_phoff
        b.putLong(0);                                         // e_shoff
        b.putInt(0);                                          // e_flags
        b.putShort((short) 64);                               // e_ehsize
        b.putShort((short) phSize);                           // e_phentsize
        b.putShort((short) 1);                                // e_phnum
        b.putShort((short) 64);                               // e_shentsize
        b.putShort((short) 0);                                // e_shnum
        b.putShort((short) 0);                                // e_shstrndx
        // PT_DYNAMIC program header
        b.position(phOff);
        b.putInt(2);                                          // PT_DYNAMIC
        b.putInt(4);                                          // PF_R
        b.putLong(dynOff);                                    // p_offset
        b.putLong(dynOff);                                    // p_vaddr
        b.putLong(0);                                         // p_paddr
        b.putLong(dynSize);                                   // p_filesz
        b.putLong(dynSize);                                   // p_memsz
        b.putLong(8);                                         // p_align
        // .dynamic
        b.position(dynOff);
        for (int i = 0; i < needed.length; i++) {
            b.putLong(1).putLong(offsets[i]);                 // DT_NEEDED
        }
        b.putLong(5).putLong(strtabOff);                      // DT_STRTAB
        b.putLong(10).putLong(strtab.length);                 // DT_STRSZ
        b.putLong(0).putLong(0);                              // DT_NULL
        // .dynstr
        b.position(strtabOff);
        b.put(strtab);
        Files.write(file, b.array());
    }

    static List<String> events(Path file) throws IOException {
        if (!Files.isRegularFile(file)) return new ArrayList<>();
        List<String> out = new ArrayList<>();
        for (String s : Files.readAllLines(file, StandardCharsets.UTF_8)) {
            if (!s.isEmpty()) out.add(s);
        }
        return out;
    }

    /** Child JVM: the probe NativeLoaderShim is first on the class path. */
    static void runChild(Path tmp) throws Exception {
        Path root = Files.createDirectories(tmp.resolve("android"));
        System.setProperty("winapk.android.root", root.toString());
        System.setProperty("macapk.android.root", root.toString());
        Path pkg = root.resolve("data/app/~~n1==/com.example-n2==");
        Path lib = Files.createDirectories(pkg.resolve("lib/x86_64"));
        Files.write(pkg.resolve("base.apk"), new byte[] {1});
        writeElf(lib.resolve("libmain.so"), "libc.so", "libdep.so");
        writeElf(lib.resolve("libdep.so"), "libsub.so");
        writeElf(lib.resolve("libsub.so"));

        Path appDir = Files.createDirectories(tmp.resolve("app"));
        Path nativeDir = Files.createDirectories(appDir.resolve("lib_native"));
        Path cachedMain = Files.write(nativeDir.resolve("libmain.dylib"), new byte[] {1});
        Path cachedDep = Files.write(nativeDir.resolve("libdep.dylib"), new byte[] {1});
        Path cachedSub = Files.write(nativeDir.resolve("libsub.dylib"), new byte[] {1});
        Path appClasses = Files.createDirectories(tmp.resolve("app-classes"));
        Path eventFile = tmp.resolve("events.txt");
        System.setProperty("preload.test.events", eventFile.toString());

        try (AppClassLoader app = new AppClassLoader(new URL[] {appClasses.toUri().toURL()},
                PreloadDependenciesTest.class.getClassLoader(), null, appDir.toFile(), null,
                pkg.resolve("base.apk").toString())) {
            String main = app.findLibrary("main");
            eq("findLibrary(main) returns the cached stub", main,
                    cachedMain.toFile().getAbsolutePath());
            List<String> loaded = events(eventFile);
            boolean dllStubHost = System.mapLibraryName("x").endsWith(".dll");
            if (dllStubHost) {
                eq("DLL-stub host: findLibrary(main) does not System.load its DT_NEEDED deps",
                        loaded.size(), 0);
            } else {
                eq("other host: findLibrary(main) preloads the DT_NEEDED closure",
                        loaded.size(), 2);
                if (loaded.size() == 2) {
                    eq("transitive dependency first", loaded.get(0),
                            cachedSub.toFile().getAbsolutePath());
                    eq("then the direct dependency", loaded.get(1),
                            cachedDep.toFile().getAbsolutePath());
                }
            }

            // An explicit Java load still goes through the loader's shim.
            Files.deleteIfExists(eventFile);
            Path explicit = Files.write(tmp.resolve("explicit.bin"), new byte[] {2});
            app.macapkLoadNative(explicit.toFile().getAbsolutePath());
            List<String> after = events(eventFile);
            eq("explicit load reaches the loader", after.size(), 1);
            if (after.size() == 1) {
                eq("explicit load path", after.get(0), explicit.toFile().getAbsolutePath());
            }
        }

        if (failed > 0) {
            System.err.println(failed + " check(s) failed");
            System.exit(1);
        }
        System.out.println("ALL PASSED");
    }

    /** The probe shim: records the path the loader would System.load(). */
    static Path compileProbe(Path probeDir) throws IOException {
        Path src = Files.createDirectories(probeDir.resolve("src"));
        Path java = src.resolve("NativeLoaderShim.java");
        Files.writeString(java,
                "package com.macapk.loader;\n"
                + "public final class NativeLoaderShim {\n"
                + "    public static void load(String absPath) {\n"
                + "        String f = System.getProperty(\"preload.test.events\");\n"
                + "        try {\n"
                + "            java.nio.file.Files.writeString(java.nio.file.Paths.get(f),\n"
                + "                absPath + \"\\n\", java.nio.charset.StandardCharsets.UTF_8,\n"
                + "                java.nio.file.StandardOpenOption.CREATE,\n"
                + "                java.nio.file.StandardOpenOption.APPEND);\n"
                + "        } catch (java.io.IOException e) {\n"
                + "            throw new java.io.UncheckedIOException(e);\n"
                + "        }\n"
                + "    }\n"
                + "}\n", StandardCharsets.UTF_8);
        Path classes = Files.createDirectories(probeDir.resolve("classes"));
        JavaCompiler javac = ToolProvider.getSystemJavaCompiler();
        if (javac == null) throw new IllegalStateException("no compiler: run this test on a JDK");
        int rc = javac.run(null, null, null, "-nowarn", "-d", classes.toString(), java.toString());
        if (rc != 0) throw new IllegalStateException("javac failed for the probe shim");
        return classes;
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
        if (args.length == 2 && "--run".equals(args[0])) {
            runChild(java.nio.file.Paths.get(args[1]));
            return;
        }
        Path tmp = Files.createTempDirectory("preload-deps-test");
        int rc = 1;
        try {
            Path probe = compileProbe(tmp.resolve("probe"));
            String java = new File(new File(System.getProperty("java.home"), "bin"), "java.exe").isFile()
                    ? new File(new File(System.getProperty("java.home"), "bin"), "java.exe").getPath()
                    : new File(new File(System.getProperty("java.home"), "bin"), "java").getPath();
            List<String> cmd = new ArrayList<>(List.of(java,
                    "-cp", probe + File.pathSeparator + System.getProperty("java.class.path"),
                    "com.macapk.loader.PreloadDependenciesTest", "--run", tmp.toString()));
            ProcessBuilder pb = new ProcessBuilder(cmd).redirectErrorStream(true);
            pb.environment().put("MACAPK_LOG_LEVEL", "7");
            Process p = pb.start();
            try (InputStream in = p.getInputStream();
                 BufferedReader r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
                for (String line; (line = r.readLine()) != null; ) System.out.println(line);
            }
            rc = p.waitFor();
        } finally {
            try {
                deleteTree(tmp);
            } catch (IOException e) {
                System.err.println("cleanup " + tmp + ": " + e);
                if (rc == 0) rc = 1;
            }
        }
        System.exit(rc);
    }
}
