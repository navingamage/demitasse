package dev.navin.demitasse.cli;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MainTest {

    private final StringWriter out = new StringWriter();
    private final StringWriter err = new StringWriter();

    private int run(String... args) {
        try (PrintWriter o = new PrintWriter(out); PrintWriter e = new PrintWriter(err)) {
            return Main.run(args, o, e);
        }
    }

    private static Path classFileOf(Class<?> type, Path dir) throws IOException {
        String resource = "/" + type.getName().replace('.', '/') + ".class";
        try (var in = MainTest.class.getResourceAsStream(resource)) {
            Path file = dir.resolve(type.getSimpleName() + ".class");
            Files.write(file, in.readAllBytes());
            return file;
        }
    }

    @Test
    @DisplayName("no arguments prints usage and fails")
    void noArguments() {
        assertEquals(2, run());
        assertTrue(out.toString().contains("usage:"), out.toString());
    }

    @Test
    @DisplayName("--help prints usage and succeeds")
    void help() {
        assertEquals(0, run("--help"));
        assertTrue(out.toString().contains("demitasse"), out.toString());
    }

    @Test
    @DisplayName("an unknown command is a usage error, not a crash")
    void unknownCommand() {
        assertEquals(2, run("frobnicate"));
        assertTrue(err.toString().contains("unknown command"), err.toString());
    }

    @Test
    @DisplayName("disasm with no files is a usage error")
    void disasmWithoutFiles() {
        assertEquals(2, run("disasm"));
        assertTrue(err.toString().contains("no class files"), err.toString());
    }

    @Test
    @DisplayName("disasm prints a listing")
    void disasmPrintsListing(@TempDir Path dir) throws IOException {
        Path file = classFileOf(Main.class, dir);

        assertEquals(0, run("disasm", file.toString()));
        assertTrue(out.toString().contains("class dev.navin.demitasse.cli.Main"), out.toString());
        assertTrue(out.toString().contains("Code:"), out.toString());
    }

    @Test
    @DisplayName("-p adds the constant pool")
    void disasmWithConstantPool(@TempDir Path dir) throws IOException {
        Path file = classFileOf(Main.class, dir);

        assertEquals(0, run("disasm", "-p", file.toString()));
        assertTrue(out.toString().contains("Constant pool:"), out.toString());
    }

    @Test
    @DisplayName("a file that is not a class file exits 1 with a diagnostic")
    void rejectsNonClassFile(@TempDir Path dir) throws IOException {
        Path file = dir.resolve("notes.txt");
        Files.writeString(file, "this is not bytecode");

        assertEquals(1, run("disasm", file.toString()));
        assertTrue(err.toString().contains("0xCAFEBABE"), err.toString());
    }

    @Test
    @DisplayName("a missing file exits 1 rather than throwing")
    void missingFile(@TempDir Path dir) {
        assertEquals(1, run("disasm", dir.resolve("nope.class").toString()));
        assertTrue(err.toString().contains("nope.class"), err.toString());
    }
}
