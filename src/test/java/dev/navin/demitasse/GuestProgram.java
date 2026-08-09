package dev.navin.demitasse;

import dev.navin.demitasse.cli.Launcher;
import dev.navin.demitasse.runtime.ClassPath;

import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

/**
 * Compiles a Java source string with the real {@code javac} and runs it on the
 * interpreter, capturing what it printed.
 *
 * <p>This is the only end-to-end assertion that means anything for a JVM. Every
 * unit test below it checks that a component does what we believe the spec says;
 * this checks that a program javac produced behaves the way the program says it
 * should, which is the actual claim.
 */
public final class GuestProgram {

    /** What running a program produced: its streams and its exit status. */
    public record Result(int status, String out, String err) {

        /** Standard output with line endings normalised, for portable assertions. */
        public String lines() {
            return out.replace("\r\n", "\n");
        }

        public boolean succeeded() {
            return status == 0;
        }
    }

    /** Compiles {@code source} declaring {@code className}, then runs its {@code main}. */
    public static Result run(String className, String source, String... args) {
        return runAll(className, Map.of(className, source), args);
    }

    /** As {@link #run}, for programs that need more than one class. */
    public static Result runAll(String mainClass, Map<String, String> sources, String... args) {
        Path root = null;
        try {
            root = Files.createTempDirectory("demitasse-guest");
            for (Map.Entry<String, byte[]> entry : InMemoryCompiler.compile(sources).entrySet()) {
                Path file = root.resolve(entry.getKey().replace('.', '/') + ".class");
                Files.createDirectories(file.getParent());
                Files.write(file, entry.getValue());
            }

            StringWriter out = new StringWriter();
            StringWriter err = new StringWriter();
            int status;
            try (ClassPath classPath = ClassPath.of(root);
                 PrintWriter outWriter = new PrintWriter(out);
                 PrintWriter errWriter = new PrintWriter(err)) {
                status = new Launcher(classPath, outWriter, errWriter).run(mainClass, List.of(args));
            }
            return new Result(status, out.toString(), err.toString());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } finally {
            deleteRecursively(root);
        }
    }

    private static void deleteRecursively(Path root) {
        if (root == null) {
            return;
        }
        try (var paths = Files.walk(root)) {
            paths.sorted(java.util.Comparator.reverseOrder()).forEach(p -> {
                try {
                    Files.deleteIfExists(p);
                } catch (IOException ignored) {
                    // A leftover temp directory is not worth failing a test over.
                }
            });
        } catch (IOException ignored) {
            // Ditto.
        }
    }

    private GuestProgram() {
    }
}
