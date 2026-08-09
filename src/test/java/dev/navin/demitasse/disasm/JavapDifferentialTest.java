package dev.navin.demitasse.disasm;

import dev.navin.demitasse.classfile.ClassFileReader;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.spi.ToolProvider;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Differential test: disassemble every class this build produced, and require
 * the instruction stream to match {@code javap} exactly.
 *
 * <p>Hand-written assertions can only cover bytecode someone thought to write.
 * {@code javap} is the reference implementation of "what is actually in this
 * file", and the compiler generates shapes — switch tables, string concat
 * bootstraps, synthetic bridges — that no fixture would think to include.
 * Anything that disagrees is a bug here, not there.
 */
class JavapDifferentialTest {

    /** {@code "   42: invokespecial"} — the pc and mnemonic columns, and switch cases. */
    private static final Pattern LINE = Pattern.compile("^\\s+(-?\\d+): (\\w+)");

    private static final Path CLASSES = Path.of("target", "classes");

    static Stream<Path> compiledClasses() throws IOException {
        Assumptions.assumeTrue(Files.isDirectory(CLASSES), "run after compilation");
        try (var paths = Files.walk(CLASSES)) {
            return paths.filter(p -> p.toString().endsWith(".class")).toList().stream();
        }
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("compiledClasses")
    @DisplayName("instruction stream matches javap")
    void matchesJavap(Path classFile) throws IOException {
        Optional<ToolProvider> javap = ToolProvider.findFirst("javap");
        Assumptions.assumeTrue(javap.isPresent(), "javap is not on this JDK");

        StringWriter out = new StringWriter();
        StringWriter err = new StringWriter();
        int status = javap.get().run(new PrintWriter(out), new PrintWriter(err),
                "-c", "-p", classFile.toString());
        Assumptions.assumeTrue(status == 0, () -> "javap failed: " + err);

        List<String> expected = instructionLines(out.toString());
        List<String> actual = instructionLines(
                new Disassembler(ClassFileReader.read(classFile)).toText());

        // An interface of purely abstract methods legitimately has no instructions
        // at all; agreeing on "nothing" is still agreement. The corpus as a whole
        // is checked for substance by corpusIsNotVacuous().
        assertEquals(expected, actual, "disassembly of " + classFile + " diverges from javap");
    }

    @Test
    @DisplayName("the corpus actually contains bytecode")
    void corpusIsNotVacuous() throws IOException {
        long instructions = compiledClasses()
                .map(p -> {
                    try {
                        return new Disassembler(ClassFileReader.read(p)).toText();
                    } catch (IOException e) {
                        throw new UncheckedIOException(e);
                    }
                })
                .mapToLong(text -> instructionLines(text).size())
                .sum();

        assertTrue(instructions > 1000,
                "only %d instructions across the corpus — is anything being compared?".formatted(instructions));
    }

    /** Reduces a listing to {@code pc:mnemonic} pairs, dropping formatting and comments. */
    private static List<String> instructionLines(String listing) {
        return listing.lines()
                .map(LINE::matcher)
                .filter(Matcher::find)
                .map(m -> m.group(1) + ":" + m.group(2))
                .toList();
    }
}
