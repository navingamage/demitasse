package dev.navin.demitasse.bytecode;

import dev.navin.demitasse.classfile.ClassFormatException;

import java.util.ArrayList;
import java.util.List;

/**
 * Decodes a {@code Code} array into {@link Instruction}s.
 *
 * <p>JVM bytecode is variable-length and not self-synchronising, so it can only
 * be walked forwards from pc 0. Decoding is done once per method and the result
 * cached, rather than re-decoded on every execution of every instruction; the
 * interpreter and the disassembler then share one decoder, which is the only
 * way the two stay honest about instruction lengths.
 */
public final class CodeReader {

    private final byte[] code;
    private int pc;

    private CodeReader(byte[] code) {
        this.code = code;
    }

    /** Decodes the whole array, in pc order. */
    public static List<Instruction> decode(byte[] code) {
        CodeReader reader = new CodeReader(code);
        List<Instruction> out = new ArrayList<>();
        while (reader.pc < code.length) {
            out.add(reader.next());
        }
        return List.copyOf(out);
    }

    /**
     * Decodes into an array indexed by pc, with {@code null} in the interior
     * bytes of multi-byte instructions.
     *
     * <p>Branch targets are absolute pcs, so this trades a little memory for
     * dispatch that is a single array index instead of a search. The nulls are
     * also a free structural check: a branch that lands mid-instruction reads
     * back as null rather than silently executing an operand byte as an opcode.
     */
    public static Instruction[] decodeByPc(byte[] code) {
        Instruction[] byPc = new Instruction[code.length];
        for (Instruction insn : decode(code)) {
            byPc[insn.pc()] = insn;
        }
        return byPc;
    }

    private Instruction next() {
        int start = pc;
        int opByte = u1();
        Opcode op = Opcode.fromCode(opByte);
        if (op == null) {
            throw new ClassFormatException("unknown opcode 0x%02x at pc %d".formatted(opByte, start));
        }

        return switch (op.format()) {
            case NONE -> new Instruction.Simple(start, op);
            case S1 -> new Instruction.Immediate(start, op, s1(), pc - start);
            case S2 -> new Instruction.Immediate(start, op, s2(), pc - start);
            case ATYPE -> new Instruction.Immediate(start, op, u1(), pc - start);
            case LOCAL -> new Instruction.Local(start, op, u1(), pc - start);
            case CONST_U1 -> new Instruction.ConstantRef(start, op, u1(), pc - start);
            case CONST_U2 -> new Instruction.ConstantRef(start, op, u2(), pc - start);
            case IINC -> {
                int slot = u1();
                int delta = s1();
                yield new Instruction.Increment(start, slot, delta, pc - start);
            }
            case BRANCH_S2 -> new Instruction.Branch(start, op, start + s2(), pc - start);
            case BRANCH_S4 -> new Instruction.Branch(start, op, start + s4(), pc - start);
            case INVOKE_INTERFACE -> {
                int index = u2();
                int count = u1();
                int zero = u1();
                if (count == 0) {
                    throw new ClassFormatException("invokeinterface count must be non-zero at pc " + start);
                }
                if (zero != 0) {
                    throw new ClassFormatException("invokeinterface pad byte must be 0 at pc " + start);
                }
                yield new Instruction.Invoke(start, op, index, count, pc - start);
            }
            case INVOKE_DYNAMIC -> {
                int index = u2();
                if (u2() != 0) {
                    throw new ClassFormatException("invokedynamic pad bytes must be 0 at pc " + start);
                }
                yield new Instruction.Invoke(start, op, index, 0, pc - start);
            }
            case MULTIANEWARRAY -> {
                int index = u2();
                int dims = u1();
                if (dims < 1) {
                    throw new ClassFormatException("multianewarray needs at least one dimension at pc " + start);
                }
                yield new Instruction.MultiNewArray(start, index, dims, pc - start);
            }
            case TABLESWITCH -> tableSwitch(start);
            case LOOKUPSWITCH -> lookupSwitch(start);
            case WIDE -> wide(start);
        };
    }

    /**
     * {@code wide} widens the index of the following instruction to two bytes,
     * and for {@code iinc} widens the increment to a signed short as well.
     */
    private Instruction wide(int start) {
        int opByte = u1();
        Opcode op = Opcode.fromCode(opByte);
        if (op == null) {
            throw new ClassFormatException("unknown opcode 0x%02x after wide at pc %d".formatted(opByte, start));
        }
        if (op == Opcode.IINC) {
            int slot = u2();
            int delta = s2();
            return new Instruction.Increment(start, slot, delta, pc - start);
        }
        if (op.format() != Opcode.Format.LOCAL) {
            throw new ClassFormatException("wide cannot prefix %s at pc %d".formatted(op.mnemonic(), start));
        }
        return new Instruction.Local(start, op, u2(), pc - start);
    }

    private Instruction tableSwitch(int start) {
        alignAfter(start);
        int defaultTarget = start + s4();
        int low = s4();
        int high = s4();
        if (low > high) {
            throw new ClassFormatException("tableswitch low %d > high %d at pc %d".formatted(low, high, start));
        }
        long count = (long) high - low + 1;
        if (count > code.length) {
            // Bounded by the code array: a bad header must not make us allocate wildly.
            throw new ClassFormatException("tableswitch claims %d entries at pc %d".formatted(count, start));
        }
        List<Integer> targets = new ArrayList<>((int) count);
        for (int i = 0; i < count; i++) {
            targets.add(start + s4());
        }
        return new Instruction.TableSwitch(start, defaultTarget, low, high, List.copyOf(targets), pc - start);
    }

    private Instruction lookupSwitch(int start) {
        alignAfter(start);
        int defaultTarget = start + s4();
        int npairs = s4();
        if (npairs < 0 || (long) npairs * 8 > code.length) {
            throw new ClassFormatException("lookupswitch claims %d pairs at pc %d".formatted(npairs, start));
        }
        List<Instruction.LookupSwitch.Pair> pairs = new ArrayList<>(npairs);
        int previousMatch = Integer.MIN_VALUE;
        for (int i = 0; i < npairs; i++) {
            int match = s4();
            int target = start + s4();
            if (i > 0 && match <= previousMatch) {
                throw new ClassFormatException(
                        "lookupswitch pairs must ascend; %d follows %d at pc %d".formatted(match, previousMatch, start));
            }
            previousMatch = match;
            pairs.add(new Instruction.LookupSwitch.Pair(match, target));
        }
        return new Instruction.LookupSwitch(start, defaultTarget, List.copyOf(pairs), pc - start);
    }

    /**
     * Both switches pad with 0-3 bytes so their 4-byte operands sit on a
     * 4-aligned offset measured from the start of the {@code Code} array.
     */
    private void alignAfter(int opcodeStart) {
        int pad = (4 - ((opcodeStart + 1) % 4)) % 4;
        require(pad);
        pc += pad;
    }

    private void require(int n) {
        if (code.length - pc < n) {
            throw new ClassFormatException(
                    "code truncated at pc %d: need %d byte(s), %d left".formatted(pc, n, code.length - pc));
        }
    }

    private int u1() {
        require(1);
        return code[pc++] & 0xFF;
    }

    private int s1() {
        require(1);
        return code[pc++];
    }

    private int u2() {
        require(2);
        int v = ((code[pc] & 0xFF) << 8) | (code[pc + 1] & 0xFF);
        pc += 2;
        return v;
    }

    private int s2() {
        return (short) u2();
    }

    private int s4() {
        require(4);
        int v = ((code[pc] & 0xFF) << 24)
                | ((code[pc + 1] & 0xFF) << 16)
                | ((code[pc + 2] & 0xFF) << 8)
                | (code[pc + 3] & 0xFF);
        pc += 4;
        return v;
    }
}
