package dev.navin.demitasse.bytecode;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OpcodeTest {

    @Test
    @DisplayName("every opcode byte is claimed at most once")
    void opcodesAreUnique() {
        Set<Integer> seen = new HashSet<>();
        for (Opcode op : Opcode.values()) {
            assertTrue(seen.add(op.code()),
                    () -> "opcode 0x%02x is defined twice".formatted(op.code()));
        }
    }

    @Test
    @DisplayName("the instruction set is contiguous from 0x00 to 0xc9")
    void opcodesAreContiguous() {
        // 0x00-0xc9 are all assigned; 0xca-0xfe are reserved (breakpoint, impdep)
        // and 0xff is unused. A gap here means a missing constant, not a spec quirk.
        for (int code = 0x00; code <= 0xc9; code++) {
            final int c = code;
            assertNotNull(Opcode.fromCode(code), () -> "no opcode for 0x%02x".formatted(c));
        }
        for (int code = 0xca; code <= 0xff; code++) {
            final int c = code;
            assertNull(Opcode.fromCode(code), () -> "0x%02x should be unassigned".formatted(c));
        }
        assertEquals(0xca, Opcode.values().length);
    }

    @Test
    @DisplayName("mnemonics match javap spelling")
    void mnemonics() {
        assertEquals("nop", Opcode.NOP.mnemonic());
        assertEquals("iconst_0", Opcode.ICONST_0.mnemonic());
        assertEquals("if_icmpne", Opcode.IF_ICMPNE.mnemonic());
        assertEquals("invokespecial", Opcode.INVOKESPECIAL.mnemonic());
        assertEquals("goto_w", Opcode.GOTO_W.mnemonic());
    }

    @Test
    @DisplayName("control flow classification")
    void controlFlow() {
        assertTrue(Opcode.RETURN.isReturn());
        assertTrue(Opcode.ARETURN.isReturn());
        assertTrue(Opcode.GOTO.isUnconditionalTransfer());
        assertTrue(Opcode.ATHROW.isUnconditionalTransfer());
        assertTrue(Opcode.IRETURN.isUnconditionalTransfer());

        assertTrue(!Opcode.IFEQ.isUnconditionalTransfer(), "a conditional branch falls through");
        assertTrue(!Opcode.INVOKESTATIC.isReturn());
    }
}
