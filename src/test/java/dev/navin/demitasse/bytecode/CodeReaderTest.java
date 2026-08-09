package dev.navin.demitasse.bytecode;

import dev.navin.demitasse.classfile.ClassFormatException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

class CodeReaderTest {

    /** Assembles a code array from ints, so the tests read like a hex dump. */
    private static byte[] code(int... bytes) {
        byte[] out = new byte[bytes.length];
        for (int i = 0; i < bytes.length; i++) {
            out[i] = (byte) bytes[i];
        }
        return out;
    }

    @Test
    @DisplayName("decodes a straight-line method")
    void straightLine() {
        // iconst_1; istore_1; iload_1; ireturn
        List<Instruction> insns = CodeReader.decode(code(0x04, 0x3c, 0x1b, 0xac));

        assertEquals(4, insns.size());
        assertEquals(Opcode.ICONST_1, insns.get(0).opcode());
        assertEquals(Opcode.ISTORE_1, insns.get(1).opcode());
        assertEquals(Opcode.IRETURN, insns.get(3).opcode());
        assertEquals(3, insns.get(3).pc());
    }

    @Test
    @DisplayName("branch offsets are resolved against the opcode, not the operand")
    void branchOffsetsAreRelativeToTheOpcode() {
        // 0: goto +5  -> target 5 (not 8, which is where the operand ended)
        Instruction.Branch b = assertInstanceOf(Instruction.Branch.class,
                CodeReader.decode(code(0xa7, 0x00, 0x05, 0x00, 0x00, 0xb1)).get(0));

        assertEquals(5, b.target());
        assertEquals(5, b.offset());
        assertEquals(3, b.length());
    }

    @Test
    @DisplayName("negative branch offsets go backwards, as loops do")
    void negativeBranchOffset() {
        // 0: nop; 1: goto -1 -> target 0
        Instruction.Branch b = assertInstanceOf(Instruction.Branch.class,
                CodeReader.decode(code(0x00, 0xa7, 0xff, 0xff)).get(1));

        assertEquals(0, b.target());
        assertEquals(-1, b.offset());
    }

    @Test
    @DisplayName("wide widens the index and is folded into the instruction")
    void wideLoad() {
        // wide iload 300
        Instruction.Local l = assertInstanceOf(Instruction.Local.class,
                CodeReader.decode(code(0xc4, 0x15, 0x01, 0x2c)).get(0));

        assertEquals(Opcode.ILOAD, l.opcode());
        assertEquals(300, l.slot());
        assertEquals(4, l.length(), "the wide prefix counts toward the length");
        assertEquals(0, l.pc(), "the pc is the wide byte, which is what a branch would target");
    }

    @Test
    @DisplayName("wide iinc widens both the slot and the increment")
    void wideIinc() {
        // wide iinc 300, -2
        Instruction.Increment i = assertInstanceOf(Instruction.Increment.class,
                CodeReader.decode(code(0xc4, 0x84, 0x01, 0x2c, 0xff, 0xfe)).get(0));

        assertEquals(300, i.slot());
        assertEquals(-2, i.delta());
        assertEquals(6, i.length());
    }

    @Test
    @DisplayName("plain iinc takes a signed byte increment")
    void narrowIinc() {
        Instruction.Increment i = assertInstanceOf(Instruction.Increment.class,
                CodeReader.decode(code(0x84, 0x02, 0xff)).get(0));

        assertEquals(2, i.slot());
        assertEquals(-1, i.delta());
        assertEquals(3, i.length());
    }

    @Test
    @DisplayName("wide may only prefix a local-index instruction")
    void wideRejectsOtherOpcodes() {
        assertThrows(ClassFormatException.class, () -> CodeReader.decode(code(0xc4, 0x60)));
    }

    @Test
    @DisplayName("tableswitch pads to a 4-byte boundary measured from pc 0")
    void tableSwitchPadding() {
        // 0: nop
        // 1: tableswitch  (pads 2 bytes so the operands start at offset 4)
        //      default +30, low 1, high 2, targets +10, +20
        byte[] c = code(
                0x00,
                0xaa,
                0x00, 0x00,                   // padding
                0x00, 0x00, 0x00, 0x1e,       // default = pc 1 + 30 = 31
                0x00, 0x00, 0x00, 0x01,       // low
                0x00, 0x00, 0x00, 0x02,       // high
                0x00, 0x00, 0x00, 0x0a,       // target for 1 = 11
                0x00, 0x00, 0x00, 0x14);      // target for 2 = 21

        Instruction.TableSwitch t = assertInstanceOf(Instruction.TableSwitch.class,
                CodeReader.decode(c).get(1));

        assertEquals(1, t.pc());
        assertEquals(31, t.defaultTarget());
        assertEquals(List.of(11, 21), t.targets());
        assertEquals(11, t.targetFor(1));
        assertEquals(21, t.targetFor(2));
        assertEquals(31, t.targetFor(3), "out of range falls to the default");
        assertEquals(31, t.targetFor(0));
        assertEquals(23, t.length());
    }

    @Test
    @DisplayName("lookupswitch probes sorted pairs and falls back to the default")
    void lookupSwitch() {
        // 0: lookupswitch (already 4-aligned after the opcode? no: operands start at 4)
        byte[] c = code(
                0xab,
                0x00, 0x00, 0x00,             // padding to offset 4
                0x00, 0x00, 0x00, 0x63,       // default = 99
                0x00, 0x00, 0x00, 0x02,       // npairs
                0x00, 0x00, 0x00, 0x0a,       // match 10
                0x00, 0x00, 0x00, 0x14,       // -> 20
                0x00, 0x00, 0x00, 0x64,       // match 100
                0x00, 0x00, 0x00, 0x1e);      // -> 30

        Instruction.LookupSwitch l = assertInstanceOf(Instruction.LookupSwitch.class,
                CodeReader.decode(c).get(0));

        assertEquals(20, l.targetFor(10));
        assertEquals(30, l.targetFor(100));
        assertEquals(99, l.targetFor(50));
        assertEquals(99, l.defaultTarget());
    }

    @Test
    @DisplayName("lookupswitch pairs must ascend, or a binary search would be wrong")
    void lookupSwitchRejectsUnsortedPairs() {
        byte[] c = code(
                0xab,
                0x00, 0x00, 0x00,
                0x00, 0x00, 0x00, 0x63,
                0x00, 0x00, 0x00, 0x02,
                0x00, 0x00, 0x00, 0x64,       // match 100
                0x00, 0x00, 0x00, 0x14,
                0x00, 0x00, 0x00, 0x0a,       // match 10 — out of order
                0x00, 0x00, 0x00, 0x1e);

        ClassFormatException e = assertThrows(ClassFormatException.class, () -> CodeReader.decode(c));
        assertEquals(true, e.getMessage().contains("ascend"), e.getMessage());
    }

    @Test
    @DisplayName("decodeByPc leaves holes where an instruction's operands are")
    void decodeByPcMarksInteriorBytes() {
        // 0: bipush 42 (2 bytes); 2: ireturn
        Instruction[] byPc = CodeReader.decodeByPc(code(0x10, 0x2a, 0xac));

        assertNotNull(byPc[0]);
        assertNull(byPc[1], "a branch into an operand byte must not look like an instruction");
        assertNotNull(byPc[2]);
        assertEquals(Opcode.IRETURN, byPc[2].opcode());
    }

    @Test
    @DisplayName("unknown opcodes are rejected rather than skipped")
    void rejectsUnknownOpcode() {
        assertThrows(ClassFormatException.class, () -> CodeReader.decode(code(0xff)));
    }

    @Test
    @DisplayName("an instruction running off the end of the array is truncation, not EOF")
    void rejectsTruncatedInstruction() {
        // sipush needs two operand bytes and only gets one
        assertThrows(ClassFormatException.class, () -> CodeReader.decode(code(0x11, 0x00)));
    }

    @Test
    @DisplayName("invokeinterface's reserved bytes are checked")
    void invokeInterfaceShape() {
        Instruction.Invoke ok = assertInstanceOf(Instruction.Invoke.class,
                CodeReader.decode(code(0xb9, 0x00, 0x07, 0x02, 0x00)).get(0));
        assertEquals(7, ok.index());
        assertEquals(2, ok.count());
        assertEquals(5, ok.length());

        assertThrows(ClassFormatException.class,
                () -> CodeReader.decode(code(0xb9, 0x00, 0x07, 0x02, 0x01)));
        assertThrows(ClassFormatException.class,
                () -> CodeReader.decode(code(0xb9, 0x00, 0x07, 0x00, 0x00)));
    }
}
