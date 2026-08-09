package dev.navin.demitasse.classfile;

/**
 * One {@code cp_info} entry (JVMS 4.4).
 *
 * <p>Entries are stored exactly as they appear on disk: cross-references stay
 * as indices rather than object pointers. The constant pool is a graph with
 * forward references — a {@code Class} at index 3 may name a {@code Utf8} at
 * index 40 — so resolving during the read pass would mean either two passes or
 * a pile of thunks. {@link ConstantPool} resolves on demand instead.
 */
public sealed interface Constant {

    /** The {@code tag} byte this entry was read from. */
    int tag();

    /** True for {@code Long} and {@code Double}, which take two pool slots (JVMS 4.4.5). */
    default boolean takesTwoSlots() {
        return false;
    }

    record Utf8(String value) implements Constant {
        @Override public int tag() { return Tags.UTF8; }
    }

    record IntegerConst(int value) implements Constant {
        @Override public int tag() { return Tags.INTEGER; }
    }

    record FloatConst(float value) implements Constant {
        @Override public int tag() { return Tags.FLOAT; }
    }

    record LongConst(long value) implements Constant {
        @Override public int tag() { return Tags.LONG; }
        @Override public boolean takesTwoSlots() { return true; }
    }

    record DoubleConst(double value) implements Constant {
        @Override public int tag() { return Tags.DOUBLE; }
        @Override public boolean takesTwoSlots() { return true; }
    }

    record ClassRef(int nameIndex) implements Constant {
        @Override public int tag() { return Tags.CLASS; }
    }

    record StringRef(int stringIndex) implements Constant {
        @Override public int tag() { return Tags.STRING; }
    }

    record FieldRef(int classIndex, int nameAndTypeIndex) implements Constant, MemberRef {
        @Override public int tag() { return Tags.FIELDREF; }
    }

    record MethodRef(int classIndex, int nameAndTypeIndex) implements Constant, MemberRef {
        @Override public int tag() { return Tags.METHODREF; }
    }

    record InterfaceMethodRef(int classIndex, int nameAndTypeIndex) implements Constant, MemberRef {
        @Override public int tag() { return Tags.INTERFACE_METHODREF; }
    }

    record NameAndType(int nameIndex, int descriptorIndex) implements Constant {
        @Override public int tag() { return Tags.NAME_AND_TYPE; }
    }

    record MethodHandle(int referenceKind, int referenceIndex) implements Constant {
        @Override public int tag() { return Tags.METHOD_HANDLE; }
    }

    record MethodType(int descriptorIndex) implements Constant {
        @Override public int tag() { return Tags.METHOD_TYPE; }
    }

    record Dynamic(int bootstrapMethodAttrIndex, int nameAndTypeIndex) implements Constant {
        @Override public int tag() { return Tags.DYNAMIC; }
    }

    record InvokeDynamic(int bootstrapMethodAttrIndex, int nameAndTypeIndex) implements Constant {
        @Override public int tag() { return Tags.INVOKE_DYNAMIC; }
    }

    record ModuleRef(int nameIndex) implements Constant {
        @Override public int tag() { return Tags.MODULE; }
    }

    record PackageRef(int nameIndex) implements Constant {
        @Override public int tag() { return Tags.PACKAGE; }
    }

    /**
     * The three {@code *ref} entries share a shape; the interpreter's resolution
     * path cares about that shape and not about which of the three it holds.
     */
    sealed interface MemberRef extends Constant permits FieldRef, MethodRef, InterfaceMethodRef {
        int classIndex();
        int nameAndTypeIndex();
    }

    /** Constant pool tag bytes (JVMS table 4.4-B). */
    final class Tags {
        public static final int UTF8 = 1;
        public static final int INTEGER = 3;
        public static final int FLOAT = 4;
        public static final int LONG = 5;
        public static final int DOUBLE = 6;
        public static final int CLASS = 7;
        public static final int STRING = 8;
        public static final int FIELDREF = 9;
        public static final int METHODREF = 10;
        public static final int INTERFACE_METHODREF = 11;
        public static final int NAME_AND_TYPE = 12;
        public static final int METHOD_HANDLE = 15;
        public static final int METHOD_TYPE = 16;
        public static final int DYNAMIC = 17;
        public static final int INVOKE_DYNAMIC = 18;
        public static final int MODULE = 19;
        public static final int PACKAGE = 20;

        private Tags() {
        }
    }
}
