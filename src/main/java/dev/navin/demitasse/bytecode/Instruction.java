package dev.navin.demitasse.bytecode;

import java.util.List;

/**
 * One decoded instruction, along with where it started and how long it was.
 *
 * <p>{@code wide} is folded in rather than surfaced as its own instruction: a
 * {@code wide iload} is an {@code iload} with a two-byte index, and every
 * consumer would otherwise have to remember that a prefix might be pending.
 * The {@link #length()} still covers the prefix byte, so pc arithmetic works.
 */
public sealed interface Instruction {

    /** Offset of this instruction's opcode within the {@code Code} array. */
    int pc();

    Opcode opcode();

    /** Total bytes consumed, including any {@code wide} prefix and switch padding. */
    int length();

    /** The pc of the instruction that follows this one in the code array. */
    default int nextPc() {
        return pc() + length();
    }

    /** No operands: arithmetic, stack shuffling, array access, returns. */
    record Simple(int pc, Opcode opcode) implements Instruction {
        @Override public int length() { return 1; }
    }

    /** An immediate value: {@code bipush}, {@code sipush}, {@code newarray}. */
    record Immediate(int pc, Opcode opcode, int value, int length) implements Instruction {
    }

    /** A local variable slot: the {@code *load}/{@code *store} family and {@code ret}. */
    record Local(int pc, Opcode opcode, int slot, int length) implements Instruction {
        public boolean isWide() {
            return length > 2;
        }
    }

    /** A constant pool reference: {@code ldc}, field and method access, {@code new}. */
    record ConstantRef(int pc, Opcode opcode, int index, int length) implements Instruction {
    }

    /** {@code iinc}, the only instruction with two independent operands. */
    record Increment(int pc, int slot, int delta, int length) implements Instruction {
        @Override public Opcode opcode() { return Opcode.IINC; }
    }

    /**
     * A branch. The offset in the class file is relative to the opcode; it is
     * resolved to an absolute pc here so nothing downstream has to remember
     * which base a given offset was measured from.
     */
    record Branch(int pc, Opcode opcode, int target, int length) implements Instruction {
        public int offset() {
            return target - pc;
        }
    }

    /** {@code tableswitch}: a dense range, dispatched by subtracting {@code low}. */
    record TableSwitch(int pc, int defaultTarget, int low, int high,
                       List<Integer> targets, int length) implements Instruction {

        @Override public Opcode opcode() { return Opcode.TABLESWITCH; }

        /** The branch target for {@code key}, or the default if out of range. */
        public int targetFor(int key) {
            if (key < low || key > high) {
                return defaultTarget;
            }
            return targets.get(key - low);
        }
    }

    /** {@code lookupswitch}: sparse match/offset pairs, sorted by match value. */
    record LookupSwitch(int pc, int defaultTarget, List<Pair> pairs, int length) implements Instruction {

        @Override public Opcode opcode() { return Opcode.LOOKUPSWITCH; }

        public record Pair(int match, int target) {
        }

        /**
         * JVMS 3.10 requires the pairs to be sorted, which is what makes an
         * O(log n) probe legal here rather than a scan.
         */
        public int targetFor(int key) {
            int lo = 0;
            int hi = pairs.size() - 1;
            while (lo <= hi) {
                int mid = (lo + hi) >>> 1;
                int match = pairs.get(mid).match();
                if (key < match) {
                    hi = mid - 1;
                } else if (key > match) {
                    lo = mid + 1;
                } else {
                    return pairs.get(mid).target();
                }
            }
            return defaultTarget;
        }
    }

    /** {@code invokeinterface} and {@code invokedynamic}, which carry trailing bytes. */
    record Invoke(int pc, Opcode opcode, int index, int count, int length) implements Instruction {
    }

    /** {@code multianewarray}: a class reference plus how many dimensions to allocate. */
    record MultiNewArray(int pc, int index, int dimensions, int length) implements Instruction {
        @Override public Opcode opcode() { return Opcode.MULTIANEWARRAY; }
    }
}
