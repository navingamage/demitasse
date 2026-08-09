package dev.navin.demitasse;

import dev.navin.demitasse.cli.Launcher;
import dev.navin.demitasse.runtime.ClassPath;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Runs every example on a real JVM and on this one, and requires the output to
 * be identical.
 *
 * <p>The examples are chosen to be sensitive rather than representative: a
 * Mandelbrot render turns any floating point error into a visibly wrong
 * character, the sieve depends on byte array narrowing and backward branches,
 * Life is built on arrays of arrays, and the Brainfuck interpreter is a
 * fetch-decode-execute loop running inside one.
 *
 * <p>Comparing against {@code java} rather than against a recorded transcript
 * matters: a golden file records what this VM did last time, which is exactly
 * the thing under test.
 */
class ExamplesDifferentialTest {

    private static final Path EXAMPLES = Path.of("examples");
    private static final Path COMPILED = Path.of("target", "examples");

    static Stream<String> examples() throws IOException {
        Assumptions.assumeTrue(Files.isDirectory(EXAMPLES), "no examples directory");
        try (var paths = Files.list(EXAMPLES)) {
            return paths.map(p -> p.getFileName().toString())
                    .filter(n -> n.endsWith(".java"))
                    .map(n -> n.substring(0, n.length() - ".java".length()))
                    .sorted()
                    .toList()
                    .stream();
        }
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("examples")
    @DisplayName("matches a real JVM byte for byte")
    void matchesRealJvm(String className) throws IOException, InterruptedException {
        Path classesDir = compileExamples();

        String reference = runOnRealJvm(classesDir, className);
        String ours = runOnDemitasse(classesDir, className);

        assertEquals(reference, ours, className + " diverges from the reference JVM");
        assertTrue(!reference.isBlank(), className + " printed nothing, so this proves nothing");
    }

    /** Compiles the whole examples directory once, into {@code target/examples}. */
    private static synchronized Path compileExamples() throws IOException {
        if (Files.isDirectory(COMPILED)) {
            return COMPILED;
        }
        Files.createDirectories(COMPILED);
        try (var paths = Files.list(EXAMPLES)) {
            for (Path source : paths.filter(p -> p.toString().endsWith(".java")).toList()) {
                String name = source.getFileName().toString();
                name = name.substring(0, name.length() - ".java".length());
                byte[] bytes = InMemoryCompiler.compileOne(name, Files.readString(source));
                Files.write(COMPILED.resolve(name + ".class"), bytes);
            }
        }
        return COMPILED;
    }

    private static String runOnRealJvm(Path classesDir, String className)
            throws IOException, InterruptedException {
        Path java = Path.of(System.getProperty("java.home"), "bin", "java");
        Assumptions.assumeTrue(Files.isExecutable(java), "no java launcher at " + java);

        Process process = new ProcessBuilder(
                java.toString(), "-cp", classesDir.toString(), className)
                .redirectErrorStream(true)
                .start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        assertTrue(process.waitFor(60, TimeUnit.SECONDS), className + " did not finish on the real JVM");
        assertEquals(0, process.exitValue(), className + " failed on the real JVM:\n" + output);
        return normalise(output);
    }

    private static String runOnDemitasse(Path classesDir, String className) throws IOException {
        StringWriter out = new StringWriter();
        StringWriter err = new StringWriter();
        int status;
        try (ClassPath classPath = ClassPath.of(classesDir);
             PrintWriter outWriter = new PrintWriter(out);
             PrintWriter errWriter = new PrintWriter(err)) {
            status = new Launcher(classPath, outWriter, errWriter).run(className, List.of());
        }
        assertEquals(0, status, className + " failed on demitasse:\n" + err);
        return normalise(out.toString());
    }

    private static String normalise(String output) {
        return output.replace("\r\n", "\n").stripTrailing();
    }
}
