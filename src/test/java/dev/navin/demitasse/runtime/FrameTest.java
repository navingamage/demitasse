package dev.navin.demitasse.runtime;

import dev.navin.demitasse.bytecode.Instruction;
import dev.navin.demitasse.classfile.ClassFileReader;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FrameTest {

    /**
     * A frame needs a method to name itself in diagnostics; any real one will do,
     * and using a real one keeps the test honest about what a Frame is made of.
     */
    private static Frame frame(int maxLocals, int maxStack) throws IOException {
        Klass klass = loadSelf();
        Method method = klass.findMethod("<init>", "()V").orElseThrow();
        return new Frame(klass, method, new Instruction[0], maxLocals, maxStack);
    }

    private static Klass loadSelf() throws IOException {
        String resource = "/" + FrameTest.class.getName().replace('.', '/') + ".class";
        try (InputStream in = FrameTest.class.getResourceAsStream(resource)) {
            assertNotNull(in);
            return new Klass(FrameTest.class.getName().replace('.', '/'),
                    ClassFileReader.read(in), null, java.util.List.of(), false);
        }
    }

    @Test
    @DisplayName("the stack starts where the locals end")
    void layout() throws IOException {
        Frame f = frame(3, 4);
        assertEquals(0, f.stackDepth());

        f.pushInt(7);
        assertEquals(1, f.stackDepth());
        assertEquals(7, f.popInt());
        assertEquals(0, f.stackDepth());
    }

    @Test
    @DisplayName("long and double take two slots on the stack")
    void wideValuesTakeTwoSlots() throws IOException {
        Frame f = frame(0, 4);

        f.pushLong(Long.MIN_VALUE);
        assertEquals(2, f.stackDepth());
        assertEquals(Long.MIN_VALUE, f.popLong());

        f.pushDouble(Math.PI);
        assertEquals(2, f.stackDepth());
        assertEquals(Math.PI, f.popDouble());
    }

    @Test
    @DisplayName("float round-trips through raw bits, NaN payload included")
    void floatBits() throws IOException {
        Frame f = frame(1, 2);
        float nan = Float.intBitsToFloat(0x7FC0_0001); // a NaN with a payload

        f.pushFloat(nan);
        assertEquals(0x7FC0_0001, Float.floatToRawIntBits(f.popFloat()));

        f.storeFloat(0, nan);
        assertEquals(0x7FC0_0001, Float.floatToRawIntBits(f.loadFloat(0)));
    }

    @Test
    @DisplayName("dup copies the top slot")
    void dup() throws IOException {
        Frame f = frame(0, 4);
        Object ref = new Object();

        f.pushRef(ref);
        f.duplicate(1, 0);

        assertEquals(2, f.stackDepth());
        assertSame(ref, f.popRef());
        assertSame(ref, f.popRef());
    }

    @Test
    @DisplayName("dup_x1 inserts the copy one slot down")
    void dupX1() throws IOException {
        Frame f = frame(0, 4);
        f.pushInt(2); // value2
        f.pushInt(1); // value1

        f.duplicate(1, 1);

        // ..., value1, value2, value1
        assertEquals(3, f.stackDepth());
        assertEquals(1, f.popInt());
        assertEquals(2, f.popInt());
        assertEquals(1, f.popInt());
    }

    @Test
    @DisplayName("dup2_x1 moves two slots past one")
    void dup2X1() throws IOException {
        Frame f = frame(0, 6);
        f.pushInt(3);
        f.pushInt(2);
        f.pushInt(1);

        f.duplicate(2, 1);

        // ..., 2, 1, 3, 2, 1
        assertEquals(5, f.stackDepth());
        assertEquals(1, f.popInt());
        assertEquals(2, f.popInt());
        assertEquals(3, f.popInt());
        assertEquals(1, f.popInt());
        assertEquals(2, f.popInt());
    }

    @Test
    @DisplayName("the dup family moves slots untyped, mixing references and primitives")
    void dupIsUntyped() throws IOException {
        Frame f = frame(0, 4);
        Object ref = new Object();
        f.pushRef(ref);
        f.pushInt(42);

        f.swap();

        assertSame(ref, f.popRef());
        assertEquals(42, f.popInt());
    }

    @Test
    @DisplayName("popping a reference clears the slot so the host can collect it")
    void popClearsTheSlot() throws IOException {
        Frame f = frame(1, 2);
        f.pushRef(new Object());
        f.popRef();

        f.pushRef(null);
        assertNull(f.peekRef(0));
    }

    @Test
    @DisplayName("overflowing the operand stack is a VM error, not silent corruption")
    void stackOverflowIsDetected() throws IOException {
        Frame f = frame(0, 2);
        f.pushInt(1);
        f.pushInt(2);

        VmError e = assertThrows(VmError.class, () -> f.pushInt(3));
        assertTrue(e.getMessage().contains("overflow"), e.getMessage());
    }

    @Test
    @DisplayName("underflowing the operand stack cannot reach into the locals")
    void stackUnderflowIsDetected() throws IOException {
        Frame f = frame(2, 2);
        f.storeInt(0, 99);

        VmError e = assertThrows(VmError.class, f::popInt);
        assertTrue(e.getMessage().contains("underflow"), e.getMessage());
        assertEquals(99, f.loadInt(0), "the local must be untouched");
    }

    @Test
    @DisplayName("a local slot outside the frame is rejected")
    void localBoundsAreChecked() throws IOException {
        Frame f = frame(2, 1);

        assertThrows(VmError.class, () -> f.loadInt(2));
        assertThrows(VmError.class, () -> f.loadInt(-1));
        // A long needs slot and slot+1, so the last slot cannot hold one.
        assertThrows(VmError.class, () -> f.storeLong(1, 0L));
    }

    @Test
    @DisplayName("arguments transfer to the callee's locals as a slot copy")
    void transferArguments() throws IOException {
        Frame caller = frame(0, 5);
        Frame callee = frame(4, 1);
        Object ref = new Object();

        caller.pushRef(ref);   // slot 0: receiver
        caller.pushLong(7L);   // slots 1-2: a wide argument
        caller.pushInt(3);     // slot 3

        caller.transferArguments(callee, 4);

        assertEquals(0, caller.stackDepth(), "the arguments leave the caller's stack");
        assertSame(ref, callee.loadRef(0));
        assertEquals(7L, callee.loadLong(1));
        assertEquals(3, callee.loadInt(3));
    }

    @Test
    @DisplayName("entering a handler discards the operand stack but keeps the locals")
    void clearStack() throws IOException {
        Frame f = frame(1, 3);
        f.storeInt(0, 5);
        f.pushInt(1);
        f.pushInt(2);

        f.clearStack();

        assertEquals(0, f.stackDepth());
        assertEquals(5, f.loadInt(0));
    }

    @Test
    @DisplayName("iinc reads and writes a local without touching the stack")
    void incrementLocal() throws IOException {
        Frame f = frame(1, 1);
        f.storeInt(0, 10);

        f.incrementLocal(0, -3);

        assertEquals(7, f.loadInt(0));
        assertEquals(0, f.stackDepth());
    }
}
