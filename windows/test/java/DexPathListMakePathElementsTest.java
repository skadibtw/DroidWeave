// DexPathListMakePathElementsTest -- DexPathList.makePathElements(List, File, List),
// the AOSP signature reflective loaders call: elements for the files through
// the existing makeElement model, in order, recording missing paths in the
// suppressed list without changing the input list. A plain JVM:
//
//   javac -cp "<runtime>/lib/android-framework.jar" -d out windows/test/java/DexPathListMakePathElementsTest.java
//   java -cp "<patched-classes>;<runtime>/lib/android-framework.jar;out" DexPathListMakePathElementsTest
//
// Prints ALL PASSED and exits 0 when every check passes.
import java.io.File;
import java.io.IOException;
import java.lang.reflect.Array;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

public final class DexPathListMakePathElementsTest {

    static int failed = 0;

    static void check(String what, boolean ok, Object detail) {
        System.out.println((ok ? "ok   " : "FAIL ") + what + (detail == null ? "" : ": " + detail));
        if (!ok) failed++;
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

    static byte[] syntheticDex() {
        byte[] dex = new byte[0x70];
        byte[] magic = "dex\n035\0".getBytes(StandardCharsets.US_ASCII);
        System.arraycopy(magic, 0, dex, 0, magic.length);
        return dex;
    }

    static Path zipWithClasses(Path file, byte[] dex) throws IOException {
        try (ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(file))) {
            out.putNextEntry(new ZipEntry("classes.dex"));
            out.write(dex);
            out.closeEntry();
            out.putNextEntry(new ZipEntry("example/Synthetic.class"));
            out.write(new byte[] {(byte) 0xca, (byte) 0xfe, (byte) 0xba, (byte) 0xbe});
            out.closeEntry();
        }
        return file;
    }

    public static void main(String[] args) throws Exception {
        Path root = Files.createTempDirectory("dexpathlist-makepathelements-test");
        try {
            Class<?> pathListClass = Class.forName("dalvik.system.DexPathList");
            Class<?> elementClass = Class.forName("dalvik.system.DexPathList$Element");
            Method makePathElements = null;
            try {
                makePathElements = pathListClass.getDeclaredMethod(
                        "makePathElements", List.class, File.class, List.class);
            } catch (NoSuchMethodException e) {
                check("makePathElements(List, File, List) is declared", false, e);
            }
            if (makePathElements != null) {
                check("makePathElements is private static",
                        Modifier.isPrivate(makePathElements.getModifiers())
                                && Modifier.isStatic(makePathElements.getModifiers()),
                        Modifier.toString(makePathElements.getModifiers()));
                check("makePathElements returns Element[]",
                        makePathElements.getReturnType() == Array.newInstance(elementClass, 0).getClass(),
                        makePathElements.getReturnType());
                makePathElements.setAccessible(true);

                Field pathField = elementClass.getDeclaredField("path");
                pathField.setAccessible(true);
                Field dexField = elementClass.getDeclaredField("dexFile");
                dexField.setAccessible(true);

                Path dir = Files.createDirectories(root.resolve("existing-dir"));
                Files.writeString(dir.resolve("resource.txt"), "synthetic", StandardCharsets.UTF_8);
                byte[] dexBytes = syntheticDex();
                Path jar = zipWithClasses(root.resolve("with-classes.jar"), dexBytes);
                Path rawDex = root.resolve("raw.dex");
                Files.write(rawDex, dexBytes);
                Path missing = root.resolve("missing").resolve("gone.jar");

                File dirF = dir.toFile();
                File jarF = jar.toFile();
                File rawF = rawDex.toFile();
                File missingF = missing.toFile();

                // Existing directory: one element with no DexFile.
                List<File> input = new ArrayList<>(List.of(dirF));
                List<File> before = new ArrayList<>(input);
                List<IOException> suppressed = new ArrayList<>();
                Object result = makePathElements.invoke(null, input, root.toFile(), suppressed);
                check("directory: Element[]", result.getClass() == Array.newInstance(elementClass, 0).getClass(),
                        result.getClass());
                check("directory: one element", Array.getLength(result) == 1, Array.getLength(result));
                Object e = Array.get(result, 0);
                check("directory: path", pathField.get(e).equals(dirF), pathField.get(e));
                check("directory: no DexFile", dexField.get(e) == null, dexField.get(e));
                check("directory: no suppressed", suppressed.isEmpty(), suppressed);
                check("directory: input unchanged", input.equals(before), input);

                // Jar carrying classes.dex: one element with a DexFile for its path.
                input = new ArrayList<>(List.of(jarF));
                before = new ArrayList<>(input);
                suppressed = new ArrayList<>();
                result = makePathElements.invoke(null, input, root.toFile(), suppressed);
                check("jar: one element", Array.getLength(result) == 1, Array.getLength(result));
                e = Array.get(result, 0);
                check("jar: path", pathField.get(e).equals(jarF), pathField.get(e));
                check("jar: DexFile", dexField.get(e) != null, dexField.get(e));
                check("jar: no suppressed", suppressed.isEmpty(), suppressed);
                check("jar: input unchanged", input.equals(before), input);

                // Raw .dex: one element with a DexFile for its path.
                input = new ArrayList<>(List.of(rawF));
                before = new ArrayList<>(input);
                suppressed = new ArrayList<>();
                result = makePathElements.invoke(null, input, root.toFile(), suppressed);
                check("raw dex: one element", Array.getLength(result) == 1, Array.getLength(result));
                e = Array.get(result, 0);
                check("raw dex: path", pathField.get(e).equals(rawF), pathField.get(e));
                check("raw dex: DexFile", dexField.get(e) != null, dexField.get(e));
                check("raw dex: no suppressed", suppressed.isEmpty(), suppressed);
                check("raw dex: input unchanged", input.equals(before), input);

                // Missing path alone: no element, one IOException, input unchanged.
                input = new ArrayList<>(List.of(missingF));
                before = new ArrayList<>(input);
                suppressed = new ArrayList<>();
                result = makePathElements.invoke(null, input, root.toFile(), suppressed);
                check("missing: no elements", Array.getLength(result) == 0, Array.getLength(result));
                check("missing: one IOException", suppressed.size() == 1
                        && suppressed.get(0) instanceof IOException, suppressed);
                check("missing: message names the path", suppressed.size() == 1
                        && String.valueOf(suppressed.get(0).getMessage()).contains(missingF.getPath()),
                        suppressed.size() == 1 ? suppressed.get(0).getMessage() : suppressed);
                check("missing: input unchanged", input.equals(before), input);

                // Partial failures and order: valid elements keep their order,
                // missing paths are reported and the input list is not mutated.
                Path missing2 = root.resolve("missing-two.jar");
                File missing2F = missing2.toFile();
                input = new ArrayList<>(List.of(dirF, missingF, jarF, rawF, missing2F));
                before = new ArrayList<>(input);
                suppressed = new ArrayList<>();
                result = makePathElements.invoke(null, input, root.toFile(), suppressed);
                check("mixed: three elements", Array.getLength(result) == 3, Array.getLength(result));
                if (Array.getLength(result) == 3) {
                    check("mixed: order[0] dir", pathField.get(Array.get(result, 0)).equals(dirF),
                            pathField.get(Array.get(result, 0)));
                    check("mixed: order[1] jar", pathField.get(Array.get(result, 1)).equals(jarF),
                            pathField.get(Array.get(result, 1)));
                    check("mixed: order[2] raw dex", pathField.get(Array.get(result, 2)).equals(rawF),
                            pathField.get(Array.get(result, 2)));
                }
                check("mixed: two IOExceptions in order", suppressed.size() == 2
                        && suppressed.get(0).getMessage().contains(missingF.getPath())
                        && suppressed.get(1).getMessage().contains(missing2F.getPath()), suppressed);
                check("mixed: input unchanged", input.equals(before), input);
            }
        } finally {
            try {
                deleteTree(root);
            } catch (IOException e) {
                failed++;
                System.err.println("FAIL cleanup " + root + ": " + e);
            }
        }

        if (failed > 0) {
            System.err.println(failed + " check(s) failed");
            System.exit(1);
        }
        System.out.println("ALL PASSED");
    }
}
