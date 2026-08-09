package dev.navin.demitasse.disasm;

import dev.navin.demitasse.bytecode.CodeReader;
import dev.navin.demitasse.bytecode.Instruction;
import dev.navin.demitasse.classfile.AccessFlags;
import dev.navin.demitasse.classfile.Attribute;
import dev.navin.demitasse.classfile.ClassFile;
import dev.navin.demitasse.classfile.Constant;
import dev.navin.demitasse.classfile.ConstantPool;
import dev.navin.demitasse.classfile.Descriptor;
import dev.navin.demitasse.classfile.MemberInfo;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.List;

/**
 * Renders a {@link ClassFile} in roughly the shape {@code javap -c} does.
 *
 * <p>Deliberately not byte-identical to {@code javap}: the point is to read a
 * class file with our own eyes and check the reader against a tool that has
 * been right for thirty years. Where the two disagree, the reader is wrong.
 */
public final class Disassembler {

    private final ClassFile cf;
    private final ConstantPool pool;
    private final boolean showConstantPool;

    public Disassembler(ClassFile cf) {
        this(cf, false);
    }

    public Disassembler(ClassFile cf, boolean showConstantPool) {
        this.cf = cf;
        this.pool = cf.constantPool();
        this.showConstantPool = showConstantPool;
    }

    public String toText() {
        StringWriter sw = new StringWriter();
        try (PrintWriter out = new PrintWriter(sw)) {
            print(out);
        }
        return sw.toString();
    }

    public void print(PrintWriter out) {
        cf.sourceFile().ifPresent(s -> out.println("Compiled from \"" + s + "\""));

        String flags = AccessFlags.describe(cf.accessFlags() & ~AccessFlags.SUPER, AccessFlags.Context.CLASS);
        String kind = cf.isInterface() ? "" : "class ";
        out.printf("%s%s%s%n", flags.isEmpty() ? "" : flags + " ", kind, typeName(cf.thisClass()));
        out.printf("  minor version: %d%n", cf.minorVersion());
        out.printf("  major version: %d (%s)%n", cf.majorVersion(), ClassFile.javaVersion(cf.majorVersion()));
        if (cf.hasSuperClass()) {
            out.printf("  extends: %s%n", typeName(cf.superClass()));
        }
        if (!cf.interfaces().isEmpty()) {
            out.printf("  implements: %s%n", String.join(", ", cf.interfaces().stream().map(Disassembler::typeName).toList()));
        }

        if (showConstantPool) {
            printConstantPool(out);
        }

        out.println("{");
        for (MemberInfo f : cf.fields()) {
            printField(out, f);
        }
        for (MemberInfo m : cf.methods()) {
            printMethod(out, m);
        }
        out.println("}");
    }

    private void printConstantPool(PrintWriter out) {
        out.println("Constant pool:");
        List<Constant> entries = pool.entries();
        for (int i = 1; i < entries.size(); i++) {
            Constant c = entries.get(i);
            if (c == null) {
                continue; // slot swallowed by the long/double before it
            }
            out.printf("  %4s = %-19s %s%n", "#" + i, c.getClass().getSimpleName(), describe(c));
        }
    }

    private String describe(Constant c) {
        return switch (c) {
            case Constant.Utf8 u -> quote(u.value());
            case Constant.IntegerConst v -> String.valueOf(v.value());
            case Constant.FloatConst v -> v.value() + "f";
            case Constant.LongConst v -> v.value() + "L";
            case Constant.DoubleConst v -> String.valueOf(v.value());
            case Constant.ClassRef v -> "#" + v.nameIndex() + " // " + pool.utf8(v.nameIndex());
            case Constant.StringRef v -> "#" + v.stringIndex() + " // " + quote(pool.utf8(v.stringIndex()));
            case Constant.NameAndType v -> "#%d:#%d // %s:%s".formatted(
                    v.nameIndex(), v.descriptorIndex(), pool.utf8(v.nameIndex()), pool.utf8(v.descriptorIndex()));
            case Constant.MemberRef v -> "#%d.#%d // %s".formatted(
                    v.classIndex(), v.nameAndTypeIndex(), safeRef(v));
            case Constant.MethodHandle v -> "kind %d, #%d".formatted(v.referenceKind(), v.referenceIndex());
            case Constant.MethodType v -> "#" + v.descriptorIndex() + " // " + pool.utf8(v.descriptorIndex());
            case Constant.Dynamic v -> "bsm #%d, #%d".formatted(v.bootstrapMethodAttrIndex(), v.nameAndTypeIndex());
            case Constant.InvokeDynamic v -> "bsm #%d, #%d".formatted(v.bootstrapMethodAttrIndex(), v.nameAndTypeIndex());
            case Constant.ModuleRef v -> "#" + v.nameIndex();
            case Constant.PackageRef v -> "#" + v.nameIndex();
        };
    }

    private void printField(PrintWriter out, MemberInfo f) {
        String flags = AccessFlags.describe(f.accessFlags(), AccessFlags.Context.FIELD);
        String type = Descriptor.parseField(f.descriptor()).pretty();
        out.printf("  %s%s %s;%n", flags.isEmpty() ? "" : flags + " ", type, f.name());
        f.attribute(Attribute.ConstantValue.class)
                .ifPresent(cv -> out.printf("    ConstantValue: %s%n", describe(pool.at(cv.constantValueIndex()))));
    }

    private void printMethod(PrintWriter out, MemberInfo m) {
        String flags = AccessFlags.describe(m.accessFlags(), AccessFlags.Context.METHOD);
        Descriptor.Method sig = Descriptor.parseMethod(m.descriptor());
        // <init> and <clinit> have no source-level name; print them as javap does.
        out.printf("  %s%s;%n", flags.isEmpty() ? "" : flags + " ", sig.pretty(m.name()));
        out.printf("    descriptor: %s%n", m.descriptor());

        // An instance method's receiver is an argument the descriptor never mentions.
        int argsSize = sig.argumentSlots() + (m.isStatic() ? 0 : 1);
        m.code().ifPresentOrElse(
                code -> printCode(out, code, argsSize),
                () -> out.printf("    (no Code attribute)%n"));
        out.println();
    }

    private void printCode(PrintWriter out, Attribute.Code code, int argsSize) {
        out.printf("    stack=%d, locals=%d, args_size=%d%n", code.maxStack(), code.maxLocals(), argsSize);
        out.println("    Code:");
        for (Instruction insn : CodeReader.decode(code.code())) {
            out.printf("    %6d: %-15s %s%n", insn.pc(), insn.opcode().mnemonic(), operands(insn));
            printSwitchTable(out, insn);
        }
        if (!code.exceptionTable().isEmpty()) {
            out.println("    Exception table:");
            out.println("       from    to  target type");
            for (Attribute.Code.ExceptionEntry e : code.exceptionTable()) {
                out.printf("       %5d %5d %5d   %s%n", e.startPc(), e.endPc(), e.handlerPc(),
                        e.isCatchAll() ? "any" : typeName(pool.className(e.catchType())));
            }
        }
    }

    /**
     * The case table of a switch, indented under its instruction. Worth printing
     * in full: a switch is the one place where the branch targets are data rather
     * than operands, so a decoder bug shows up here and nowhere else.
     */
    private void printSwitchTable(PrintWriter out, Instruction insn) {
        switch (insn) {
            case Instruction.TableSwitch t -> {
                for (int key = t.low(); key <= t.high(); key++) {
                    out.printf("      %16d: %d%n", key, t.targetFor(key));
                }
                out.printf("      %16s: %d%n", "default", t.defaultTarget());
                out.println("            }");
            }
            case Instruction.LookupSwitch l -> {
                for (Instruction.LookupSwitch.Pair p : l.pairs()) {
                    out.printf("      %16d: %d%n", p.match(), p.target());
                }
                out.printf("      %16s: %d%n", "default", l.defaultTarget());
                out.println("            }");
            }
            default -> { }
        }
    }

    /** The operand column, with the constant pool already dereferenced. */
    private String operands(Instruction insn) {
        return switch (insn) {
            case Instruction.Simple ignored -> "";
            case Instruction.Immediate i -> String.valueOf(i.value());
            case Instruction.Local l -> String.valueOf(l.slot());
            case Instruction.Increment i -> "%d, %d".formatted(i.slot(), i.delta());
            case Instruction.Branch b -> String.valueOf(b.target());
            case Instruction.ConstantRef c -> "#%d // %s".formatted(c.index(), constantComment(c.index()));
            case Instruction.Invoke i -> "#%d // %s".formatted(i.index(), constantComment(i.index()));
            case Instruction.MultiNewArray m ->
                    "#%d, %d // %s".formatted(m.index(), m.dimensions(), constantComment(m.index()));
            case Instruction.TableSwitch t -> "{ // %d to %d".formatted(t.low(), t.high());
            case Instruction.LookupSwitch l -> "{ // %d".formatted(l.pairs().size());
        };
    }

    /**
     * Describes what a constant pool index points at. Operand indices come from
     * bytecode, which is exactly the input we should assume is wrong, so a bad
     * index annotates the listing rather than aborting it.
     */
    private String constantComment(int index) {
        try {
            Constant c = pool.at(index);
            return switch (c) {
                case Constant.ClassRef v -> typeName(pool.utf8(v.nameIndex()));
                case Constant.StringRef v -> quote(pool.utf8(v.stringIndex()));
                case Constant.MemberRef v -> safeRef(v);
                default -> describe(c);
            };
        } catch (RuntimeException e) {
            return "<bad index: " + e.getMessage() + ">";
        }
    }

    private String safeRef(Constant.MemberRef v) {
        try {
            ConstantPool.Ref ref = pool.ref(v);
            return "%s.%s:%s".formatted(typeName(ref.owner()), ref.name(), ref.descriptor());
        } catch (RuntimeException e) {
            return "<unresolvable>";
        }
    }

    /** {@code java/lang/String} to {@code java.lang.String}. */
    public static String typeName(String internalName) {
        return internalName.replace('/', '.');
    }

    private static String quote(String s) {
        StringBuilder sb = new StringBuilder(s.length() + 2).append('"');
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"' -> sb.append("\\\"");
                case '\\' -> sb.append("\\\\");
                case '\n' -> sb.append("\\n");
                case '\r' -> sb.append("\\r");
                case '\t' -> sb.append("\\t");
                default -> {
                    if (c < 0x20 || c > 0x7E) {
                        sb.append("\\u%04x".formatted((int) c));
                    } else {
                        sb.append(c);
                    }
                }
            }
        }
        return sb.append('"').toString();
    }
}
