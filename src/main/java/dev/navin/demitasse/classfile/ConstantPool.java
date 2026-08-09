package dev.navin.demitasse.classfile;

import java.util.List;
import java.util.Objects;

/**
 * The constant pool, indexed the way the bytecode indexes it: 1-based, with
 * long/double swallowing the slot after them.
 *
 * <p>Slot 0 and the dead slot after a {@code long}/{@code double} hold
 * {@code null}. That is not tidy, but every index in the class file and in
 * every instruction is an index into <em>this</em> numbering, so compacting the
 * array would mean translating on every single lookup.
 */
public final class ConstantPool {

    private final Constant[] entries; // index 0 unused

    ConstantPool(Constant[] entries) {
        this.entries = entries;
    }

    /** {@code constant_pool_count}, i.e. one past the highest valid index. */
    public int count() {
        return entries.length;
    }

    public Constant at(int index) {
        if (index <= 0 || index >= entries.length) {
            throw new ClassFormatException("constant pool index %d out of range [1,%d)".formatted(index, entries.length));
        }
        Constant c = entries[index];
        if (c == null) {
            throw new ClassFormatException("constant pool index %d is an unusable slot".formatted(index));
        }
        return c;
    }

    /** Like {@link #at(int)} but checks the entry is of the expected kind. */
    public <T extends Constant> T at(int index, Class<T> type) {
        Constant c = at(index);
        if (!type.isInstance(c)) {
            throw new ClassFormatException("constant pool index %d is %s, expected %s"
                    .formatted(index, c.getClass().getSimpleName(), type.getSimpleName()));
        }
        return type.cast(c);
    }

    public String utf8(int index) {
        return at(index, Constant.Utf8.class).value();
    }

    /** The internal name of a {@code CONSTANT_Class}, e.g. {@code java/lang/String}. */
    public String className(int index) {
        return utf8(at(index, Constant.ClassRef.class).nameIndex());
    }

    public Constant.NameAndType nameAndType(int index) {
        return at(index, Constant.NameAndType.class);
    }

    /** Resolves a Fieldref/Methodref/InterfaceMethodref into its three strings. */
    public Ref ref(int index) {
        return ref(at(index, Constant.MemberRef.class));
    }

    /** As {@link #ref(int)}, for an entry already in hand. */
    public Ref ref(Constant.MemberRef m) {
        Constant.NameAndType nat = nameAndType(m.nameAndTypeIndex());
        return new Ref(className(m.classIndex()), utf8(nat.nameIndex()), utf8(nat.descriptorIndex()));
    }

    /** A resolved member reference: owning class, member name, descriptor. */
    public record Ref(String owner, String name, String descriptor) {
        public Ref {
            Objects.requireNonNull(owner);
            Objects.requireNonNull(name);
            Objects.requireNonNull(descriptor);
        }

        @Override
        public String toString() {
            return owner + "." + name + ":" + descriptor;
        }
    }

    /** All entries in index order, including the {@code null} placeholders. */
    public List<Constant> entries() {
        return java.util.Collections.unmodifiableList(java.util.Arrays.asList(entries));
    }

    static ConstantPool read(ByteReader r) {
        int count = r.u2();
        if (count < 1) {
            throw new ClassFormatException("constant_pool_count must be >= 1, got " + count);
        }
        Constant[] entries = new Constant[count];
        for (int i = 1; i < count; i++) {
            Constant c = readEntry(r);
            entries[i] = c;
            if (c.takesTwoSlots()) {
                // JVMS 4.4.5: "the next usable item in the pool is located at index n+2".
                // Historically a mistake, per Gosling; permanently in the format now.
                i++;
                if (i >= count) {
                    throw new ClassFormatException("8-byte constant at index %d overruns the pool".formatted(i - 1));
                }
            }
        }
        return new ConstantPool(entries);
    }

    private static Constant readEntry(ByteReader r) {
        int offset = r.position();
        int tag = r.u1();
        return switch (tag) {
            case Constant.Tags.UTF8 -> new Constant.Utf8(r.utf8(r.u2()));
            case Constant.Tags.INTEGER -> new Constant.IntegerConst(r.s4());
            case Constant.Tags.FLOAT -> new Constant.FloatConst(r.f4());
            case Constant.Tags.LONG -> new Constant.LongConst(r.s8());
            case Constant.Tags.DOUBLE -> new Constant.DoubleConst(r.f8());
            case Constant.Tags.CLASS -> new Constant.ClassRef(r.u2());
            case Constant.Tags.STRING -> new Constant.StringRef(r.u2());
            case Constant.Tags.FIELDREF -> new Constant.FieldRef(r.u2(), r.u2());
            case Constant.Tags.METHODREF -> new Constant.MethodRef(r.u2(), r.u2());
            case Constant.Tags.INTERFACE_METHODREF -> new Constant.InterfaceMethodRef(r.u2(), r.u2());
            case Constant.Tags.NAME_AND_TYPE -> new Constant.NameAndType(r.u2(), r.u2());
            case Constant.Tags.METHOD_HANDLE -> new Constant.MethodHandle(r.u1(), r.u2());
            case Constant.Tags.METHOD_TYPE -> new Constant.MethodType(r.u2());
            case Constant.Tags.DYNAMIC -> new Constant.Dynamic(r.u2(), r.u2());
            case Constant.Tags.INVOKE_DYNAMIC -> new Constant.InvokeDynamic(r.u2(), r.u2());
            case Constant.Tags.MODULE -> new Constant.ModuleRef(r.u2());
            case Constant.Tags.PACKAGE -> new Constant.PackageRef(r.u2());
            default -> throw ClassFormatException.at(offset, "unknown constant pool tag " + tag);
        };
    }
}
