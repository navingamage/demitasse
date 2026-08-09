package dev.navin.demitasse.runtime;

import dev.navin.demitasse.bytecode.CodeReader;
import dev.navin.demitasse.bytecode.Instruction;
import dev.navin.demitasse.classfile.Attribute;
import dev.navin.demitasse.classfile.Descriptor;
import dev.navin.demitasse.classfile.MemberInfo;

/**
 * A linked method: the class file's declaration plus everything the interpreter
 * would otherwise recompute on every call.
 *
 * <p>Decoding happens once, here, rather than per execution. A loop body is
 * decoded the same number of times whether it runs once or a million times,
 * which is the difference between an interpreter and a very slow parser.
 */
public final class Method {

    private final Klass owner;
    private final MemberInfo info;
    private final int argumentSlots;
    private final char returnKind;

    /** Decoded body indexed by pc, or null for abstract and native methods. */
    private final Instruction[] code;
    private final Attribute.Code codeAttribute;

    Method(Klass owner, MemberInfo info) {
        this.owner = owner;
        this.info = info;
        this.argumentSlots = Descriptor.argumentSlots(info.descriptor());
        this.returnKind = Descriptor.returnTypeCode(info.descriptor());
        this.codeAttribute = info.code().orElse(null);
        this.code = codeAttribute == null ? null : CodeReader.decodeByPc(codeAttribute.code());
    }

    public Klass owner() {
        return owner;
    }

    public String name() {
        return info.name();
    }

    public String descriptor() {
        return info.descriptor();
    }

    public MemberInfo info() {
        return info;
    }

    public boolean isStatic() {
        return info.isStatic();
    }

    public boolean isAbstract() {
        return info.isAbstract();
    }

    public boolean isNative() {
        return info.isNative();
    }

    public boolean isPrivate() {
        return info.isPrivate();
    }

    /** True for {@code <init>}, which {@code invokespecial} treats differently. */
    public boolean isConstructor() {
        return info.name().equals("<init>");
    }

    /** True for {@code <clinit>}, the static initialiser the VM calls, never the program. */
    public boolean isClassInitialiser() {
        return info.name().equals("<clinit>");
    }

    /** Argument slots excluding the receiver. */
    public int argumentSlots() {
        return argumentSlots;
    }

    /** Total local slots the arguments occupy on entry, receiver included. */
    public int incomingSlots() {
        return argumentSlots + (isStatic() ? 0 : 1);
    }

    /** The descriptor's return type code: {@code V}, {@code I}, {@code L}, {@code [}, … */
    public char returnKind() {
        return returnKind;
    }

    public boolean hasCode() {
        return code != null;
    }

    public Instruction[] code() {
        if (code == null) {
            throw new VmError("no Code attribute for " + this);
        }
        return code;
    }

    public Attribute.Code codeAttribute() {
        if (codeAttribute == null) {
            throw new VmError("no Code attribute for " + this);
        }
        return codeAttribute;
    }

    /** The source line for a pc, or -1 if the class was compiled without {@code -g}. */
    public int lineFor(int pc) {
        if (codeAttribute == null) {
            return -1;
        }
        return codeAttribute.lineNumbers().map(t -> t.lineFor(pc)).orElse(-1);
    }

    public String key() {
        return info.key();
    }

    @Override
    public String toString() {
        return owner.name() + "." + info.name() + info.descriptor();
    }
}
