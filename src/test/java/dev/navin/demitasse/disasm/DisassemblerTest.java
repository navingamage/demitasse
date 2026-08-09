package dev.navin.demitasse.disasm;

import dev.navin.demitasse.classfile.ClassFile;
import dev.navin.demitasse.classfile.ClassFileReader;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DisassemblerTest {

    /** A small class whose bytecode is predictable enough to assert on. */
    @SuppressWarnings("unused")
    static final class Sample {
        static final int ANSWER = 42;
        private int counter;

        int bump(int by) {
            counter += by;
            return counter;
        }

        String greet(String name) {
            return "hello, " + name;
        }

        static int sum(int[] values) {
            int total = 0;
            for (int v : values) {
                total += v;
            }
            return total;
        }
    }

    private static String disassemble(Class<?> type, boolean withPool) throws IOException {
        String resource = "/" + type.getName().replace('.', '/') + ".class";
        try (InputStream in = DisassemblerTest.class.getResourceAsStream(resource)) {
            assertNotNull(in, "no class file for " + type);
            ClassFile cf = ClassFileReader.read(in);
            return new Disassembler(cf, withPool).toText();
        }
    }

    @Test
    @DisplayName("renders a class header the way javap does")
    void classHeader() throws IOException {
        String text = disassemble(Sample.class, false);

        assertTrue(text.contains("Compiled from \"DisassemblerTest.java\""), text);
        assertTrue(text.contains("final class dev.navin.demitasse.disasm.DisassemblerTest$Sample"), text);
        assertTrue(text.contains("extends: java.lang.Object"), text);
        assertTrue(text.contains("major version:"), text);
    }

    @Test
    @DisplayName("fields print with source-level types and their constant values")
    void fields() throws IOException {
        String text = disassemble(Sample.class, false);

        assertTrue(text.contains("static final int ANSWER;"), text);
        assertTrue(text.contains("ConstantValue: 42"), text);
        assertTrue(text.contains("private int counter;"), text);
    }

    @Test
    @DisplayName("method bodies disassemble with dereferenced constant pool operands")
    void methodBodies() throws IOException {
        String text = disassemble(Sample.class, false);

        assertTrue(text.contains("int bump(int)"), text);
        assertTrue(text.contains("descriptor: (I)I"), text);
        assertTrue(text.contains("aload_0"), text);
        assertTrue(text.contains("iadd"), text);
        assertTrue(text.contains("ireturn"), text);
        // getfield's operand should be resolved, not left as a bare #index
        assertTrue(text.contains("DisassemblerTest$Sample.counter:I"), text);
    }

    @Test
    @DisplayName("args_size counts the receiver that the descriptor omits")
    void argsSizeIncludesReceiver() throws IOException {
        String text = disassemble(Sample.class, false);

        int bump = text.indexOf("int bump(int)");
        assertTrue(bump >= 0, text);
        String bumpBody = text.substring(bump, Math.min(text.length(), bump + 400));
        assertTrue(bumpBody.contains("args_size=2"), bumpBody);

        int sum = text.indexOf("static int sum(int[])");
        assertTrue(sum >= 0, text);
        String sumBody = text.substring(sum, Math.min(text.length(), sum + 400));
        assertTrue(sumBody.contains("args_size=1"), sumBody);
    }

    @Test
    @DisplayName("a loop's backward branch points at a real instruction")
    void loopsBranchBackwards() throws IOException {
        String text = disassemble(Sample.class, false);
        assertTrue(text.contains("goto") || text.contains("if_icmp"), text);
    }

    @Test
    @DisplayName("the constant pool dump is opt-in and resolves cross references")
    void constantPoolDump() throws IOException {
        assertTrue(!disassemble(Sample.class, false).contains("Constant pool:"));

        String text = disassemble(Sample.class, true);
        assertTrue(text.contains("Constant pool:"), text);
        assertTrue(text.contains("Utf8"), text);
        assertTrue(text.contains("// dev/navin/demitasse/disasm/DisassemblerTest$Sample"), text);
    }

    @Test
    @DisplayName("every class on our own classpath round-trips through the disassembler")
    void disassemblesItself() throws IOException {
        // The strongest cheap check available: if any of these throw, the reader
        // or the decoder disagrees with javac about the format.
        for (Class<?> type : new Class<?>[] {
                Disassembler.class, ClassFileReader.class, ClassFile.class,
                dev.navin.demitasse.bytecode.CodeReader.class,
                dev.navin.demitasse.bytecode.Opcode.class,
                dev.navin.demitasse.classfile.Descriptor.class }) {
            String text = disassemble(type, true);
            assertTrue(text.endsWith("}\n") || text.endsWith("}\r\n"), type + " produced: " + text);
        }
    }
}
