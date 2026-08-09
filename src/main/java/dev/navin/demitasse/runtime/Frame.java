package dev.navin.demitasse.runtime;

import dev.navin.demitasse.bytecode.Instruction;

/**
 * One activation record: local variables and the operand stack, in a single
 * contiguous slot array with the stack starting where the locals end.
 *
 * <p>Every slot is two parallel entries — a {@code long} of primitive bits and
 * an {@code Object} reference — of which exactly one is meaningful. The
 * alternative, boxing everything into {@code Object}, allocates on every
 * arithmetic instruction; the other alternative, a tagged {@code Value} type,
 * costs the same allocation. Parallel arrays keep {@code iadd} to two array
 * reads and a write, and they make the untyped instructions fall out for free:
 * {@code dup} and {@code swap} do not know or care which half is live, so they
 * copy both.
 *
 * <p>{@code long} and {@code double} occupy two slots, as the JVM requires. The
 * value lives in the lower slot and the upper one is dead — which is exactly
 * why {@code pop2} exists and why you cannot {@code iload} the second half of a
 * {@code long}.
 */
public final class Frame {

    private final Klass klass;
    private final Method method;
    private final Instruction[] code;
    private final int maxLocals;

    private final long[] prims;
    private final Object[] refs;

    /** Stack pointer: the index of the next free slot, never below {@code maxLocals}. */
    private int sp;

    /** Program counter: an index into {@link #code}, so it is a real pc, not an ordinal. */
    private int pc;

    public Frame(Klass klass, Method method, Instruction[] code, int maxLocals, int maxStack) {
        this.klass = klass;
        this.method = method;
        this.code = code;
        this.maxLocals = maxLocals;
        int size = maxLocals + maxStack;
        this.prims = new long[size];
        this.refs = new Object[size];
        this.sp = maxLocals;
    }

    public Klass klass() {
        return klass;
    }

    public Method method() {
        return method;
    }

    public Instruction[] code() {
        return code;
    }

    public int pc() {
        return pc;
    }

    public void pc(int newPc) {
        this.pc = newPc;
    }

    /** Operand stack depth, for diagnostics and for the exception unwinder. */
    public int stackDepth() {
        return sp - maxLocals;
    }

    // ---------------------------------------------------------------- stack

    private void checkPush() {
        if (sp >= prims.length) {
            throw new VmError("operand stack overflow in " + method
                    + " (max_stack=" + (prims.length - maxLocals) + ")");
        }
    }

    private void checkPop(int n) {
        if (sp - n < maxLocals) {
            throw new VmError("operand stack underflow in " + method + " at pc " + pc);
        }
    }

    public void pushInt(int value) {
        checkPush();
        prims[sp] = value;
        refs[sp] = null;
        sp++;
    }

    public int popInt() {
        checkPop(1);
        return (int) prims[--sp];
    }

    public void pushLong(long value) {
        checkPush();
        prims[sp] = value;
        refs[sp] = null;
        sp++;
        checkPush();
        refs[sp] = null;
        sp++; // the dead upper half
    }

    public long popLong() {
        checkPop(2);
        sp -= 2;
        return prims[sp];
    }

    public void pushFloat(float value) {
        // Raw bits, not floatToIntBits: a NaN that arrives as a payload-carrying
        // NaN must come back out the same, and only the raw conversion promises that.
        pushInt(Float.floatToRawIntBits(value));
    }

    public float popFloat() {
        return Float.intBitsToFloat(popInt());
    }

    public void pushDouble(double value) {
        pushLong(Double.doubleToRawLongBits(value));
    }

    public double popDouble() {
        return Double.longBitsToDouble(popLong());
    }

    public void pushRef(Object ref) {
        checkPush();
        prims[sp] = 0;
        refs[sp] = ref;
        sp++;
    }

    public Object popRef() {
        checkPop(1);
        prims[--sp] = 0;
        Object ref = refs[sp];
        refs[sp] = null; // do not pin a dead object for the host collector
        return ref;
    }

    /** The value {@code depth} slots below the top, without popping. Depth 0 is the top. */
    public Object peekRef(int depth) {
        checkPop(depth + 1);
        return refs[sp - 1 - depth];
    }

    // ------------------------------------------------- untyped slot movement

    /** Discards one category-1 slot ({@code pop}), or half a wide value. */
    public void popSlot() {
        checkPop(1);
        sp--;
        prims[sp] = 0;
        refs[sp] = null;
    }

    /**
     * Copies a run of slots from just below the top and reinserts it {@code depth}
     * slots down — the shape shared by {@code dup}, {@code dup_x1}, {@code dup2_x2}
     * and friends. Slots are moved untyped, which is the whole point of the
     * {@code dup} family: they are defined on slots, not on values.
     *
     * @param count how many slots to duplicate (1 or 2)
     * @param depth how far below the copied run to reinsert it (0, 1 or 2)
     */
    public void duplicate(int count, int depth) {
        int total = count + depth;
        checkPop(total);
        if (sp + count > prims.length) {
            throw new VmError("operand stack overflow duplicating " + count + " slot(s) in " + method);
        }

        long[] pTmp = new long[count];
        Object[] rTmp = new Object[count];
        System.arraycopy(prims, sp - count, pTmp, 0, count);
        System.arraycopy(refs, sp - count, rTmp, 0, count);

        // Shift the run we are inserting in front of up by count slots.
        System.arraycopy(prims, sp - total, prims, sp - total + count, total);
        System.arraycopy(refs, sp - total, refs, sp - total + count, total);

        System.arraycopy(pTmp, 0, prims, sp - total, count);
        System.arraycopy(rTmp, 0, refs, sp - total, count);
        sp += count;
    }

    /**
     * Moves the top {@code slotCount} slots into the callee's locals 0..n-1.
     *
     * <p>The caller's operand stack already holds the arguments contiguously, in
     * order, with wide values occupying two slots — which is exactly the layout
     * the callee's locals want. So this is a slot copy, not an argument-by-argument
     * marshal, and it never has to consult the descriptor. Real JVMs go further
     * and overlap the two frames so the copy disappears entirely.
     */
    public void transferArguments(Frame callee, int slotCount) {
        checkPop(slotCount);
        int from = sp - slotCount;
        System.arraycopy(prims, from, callee.prims, 0, slotCount);
        System.arraycopy(refs, from, callee.refs, 0, slotCount);
        for (int i = from; i < sp; i++) {
            prims[i] = 0;
            refs[i] = null;
        }
        sp = from;
    }

    /** {@code swap}: exchanges the top two category-1 slots. */
    public void swap() {
        checkPop(2);
        int a = sp - 1;
        int b = sp - 2;
        long p = prims[a];
        Object r = refs[a];
        prims[a] = prims[b];
        refs[a] = refs[b];
        prims[b] = p;
        refs[b] = r;
    }

    // --------------------------------------------------------------- locals

    private void checkLocal(int slot) {
        if (slot < 0 || slot >= maxLocals) {
            throw new VmError("local slot %d out of range [0,%d) in %s".formatted(slot, maxLocals, method));
        }
    }

    public int loadInt(int slot) {
        checkLocal(slot);
        return (int) prims[slot];
    }

    public void storeInt(int slot, int value) {
        checkLocal(slot);
        prims[slot] = value;
        refs[slot] = null;
    }

    /** A wide local needs both {@code slot} and {@code slot + 1} to exist. */
    private void checkWideLocal(int slot) {
        checkLocal(slot);
        checkLocal(slot + 1);
    }

    public long loadLong(int slot) {
        checkWideLocal(slot);
        return prims[slot];
    }

    public void storeLong(int slot, long value) {
        checkWideLocal(slot);
        prims[slot] = value;
        refs[slot] = null;
        refs[slot + 1] = null;
    }

    public float loadFloat(int slot) {
        return Float.intBitsToFloat(loadInt(slot));
    }

    public void storeFloat(int slot, float value) {
        storeInt(slot, Float.floatToRawIntBits(value));
    }

    public double loadDouble(int slot) {
        return Double.longBitsToDouble(loadLong(slot));
    }

    public void storeDouble(int slot, double value) {
        storeLong(slot, Double.doubleToRawLongBits(value));
    }

    public Object loadRef(int slot) {
        checkLocal(slot);
        return refs[slot];
    }

    public void storeRef(int slot, Object ref) {
        checkLocal(slot);
        prims[slot] = 0;
        refs[slot] = ref;
    }

    /** {@code iinc}, which reads and writes a local without touching the stack. */
    public void incrementLocal(int slot, int delta) {
        storeInt(slot, loadInt(slot) + delta);
    }

    /** Discards the operand stack, as an exception handler entry requires. */
    public void clearStack() {
        for (int i = maxLocals; i < sp; i++) {
            prims[i] = 0;
            refs[i] = null;
        }
        sp = maxLocals;
    }

    @Override
    public String toString() {
        return "%s.%s pc=%d sp=%d".formatted(klass.name(), method, pc, stackDepth());
    }
}
