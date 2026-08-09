package dev.navin.demitasse.runtime;

import java.lang.reflect.Array;

/**
 * An array object, backed by a real host array.
 *
 * <p>Reusing the host's arrays gets bounds checking, zero-initialisation and
 * covariance-free element storage for free, and means an {@code int[]} in the
 * guest costs an {@code int[]} in the host rather than an array of boxes. The
 * price is a type dispatch on element access, which is the same dispatch the
 * bytecode already encodes in {@code iaload} versus {@code aaload}.
 */
public final class ArrayRef {

    /** The {@code newarray} atype codes (JVMS 6.5, {@code newarray}). */
    public static final int T_BOOLEAN = 4;
    public static final int T_CHAR = 5;
    public static final int T_FLOAT = 6;
    public static final int T_DOUBLE = 7;
    public static final int T_BYTE = 8;
    public static final int T_SHORT = 9;
    public static final int T_INT = 10;
    public static final int T_LONG = 11;

    private final String descriptor;
    private final Object array;

    private ArrayRef(String descriptor, Object array) {
        this.descriptor = descriptor;
        this.array = array;
    }

    /** {@code newarray}: a one-dimensional array of a primitive type. */
    public static ArrayRef ofPrimitive(int atype, int length) {
        requireNonNegative(length);
        return switch (atype) {
            case T_BOOLEAN -> new ArrayRef("[Z", new boolean[length]);
            case T_CHAR -> new ArrayRef("[C", new char[length]);
            case T_FLOAT -> new ArrayRef("[F", new float[length]);
            case T_DOUBLE -> new ArrayRef("[D", new double[length]);
            case T_BYTE -> new ArrayRef("[B", new byte[length]);
            case T_SHORT -> new ArrayRef("[S", new short[length]);
            case T_INT -> new ArrayRef("[I", new int[length]);
            case T_LONG -> new ArrayRef("[J", new long[length]);
            default -> throw new VmError("unknown newarray type code " + atype);
        };
    }

    /** {@code anewarray}: a one-dimensional array of references. */
    public static ArrayRef ofReference(String elementDescriptor, int length) {
        requireNonNegative(length);
        return new ArrayRef("[" + elementDescriptor, new Object[length]);
    }

    /**
     * {@code multianewarray}: allocates the outer {@code dimensions} levels.
     * Levels beyond that stay null, which is what the instruction specifies —
     * {@code new int[3][]} really does leave the inner arrays unallocated.
     */
    public static ArrayRef multi(String descriptor, int[] lengths, int dimensions) {
        for (int i = 0; i < dimensions; i++) {
            requireNonNegative(lengths[i]);
        }
        return (ArrayRef) buildMulti(descriptor, lengths, 0, dimensions);
    }

    private static Object buildMulti(String descriptor, int[] lengths, int level, int dimensions) {
        if (level == dimensions) {
            return null;
        }
        String elementDescriptor = descriptor.substring(1);
        int length = lengths[level];
        if (level == dimensions - 1) {
            return elementDescriptor.startsWith("[")
                    ? new ArrayRef(descriptor, new Object[length])
                    : allocateLeaf(descriptor, elementDescriptor, length);
        }
        Object[] backing = new Object[length];
        for (int i = 0; i < length; i++) {
            backing[i] = buildMulti(elementDescriptor, lengths, level + 1, dimensions);
        }
        return new ArrayRef(descriptor, backing);
    }

    private static ArrayRef allocateLeaf(String descriptor, String elementDescriptor, int length) {
        return switch (elementDescriptor.charAt(0)) {
            case 'Z' -> new ArrayRef(descriptor, new boolean[length]);
            case 'C' -> new ArrayRef(descriptor, new char[length]);
            case 'F' -> new ArrayRef(descriptor, new float[length]);
            case 'D' -> new ArrayRef(descriptor, new double[length]);
            case 'B' -> new ArrayRef(descriptor, new byte[length]);
            case 'S' -> new ArrayRef(descriptor, new short[length]);
            case 'I' -> new ArrayRef(descriptor, new int[length]);
            case 'J' -> new ArrayRef(descriptor, new long[length]);
            default -> new ArrayRef(descriptor, new Object[length]);
        };
    }

    /** Wraps a host array the natives produced, e.g. the {@code args} of main. */
    public static ArrayRef adopt(String descriptor, Object hostArray) {
        if (!hostArray.getClass().isArray()) {
            throw new VmError("not an array: " + hostArray.getClass());
        }
        return new ArrayRef(descriptor, hostArray);
    }

    private static void requireNonNegative(int length) {
        if (length < 0) {
            throw new JavaException("java/lang/NegativeArraySizeException", String.valueOf(length));
        }
    }

    /** {@code [I}, {@code [[Ljava/lang/String;}, … */
    public String descriptor() {
        return descriptor;
    }

    /** The element type descriptor, i.e. this one with the leading {@code [} removed. */
    public String elementDescriptor() {
        return descriptor.substring(1);
    }

    public Object hostArray() {
        return array;
    }

    public int length() {
        return Array.getLength(array);
    }

    private void checkIndex(int index) {
        int length = length();
        if (index < 0 || index >= length) {
            throw new JavaException("java/lang/ArrayIndexOutOfBoundsException",
                    "Index %d out of bounds for length %d".formatted(index, length));
        }
    }

    /**
     * Reads an element as an int. {@code baload}, {@code caload} and
     * {@code saload} all push an int, sign- or zero-extended by the element
     * type — which is why {@code char} and {@code short} are different
     * instructions rather than one 16-bit load.
     */
    public int getInt(int index) {
        checkIndex(index);
        return switch (array) {
            case int[] a -> a[index];
            case byte[] a -> a[index];
            case boolean[] a -> a[index] ? 1 : 0;
            case char[] a -> a[index];
            case short[] a -> a[index];
            default -> throw new VmError("int load from " + descriptor);
        };
    }

    /** Stores an int, narrowing to the element type as {@code bastore} and friends do. */
    public void setInt(int index, int value) {
        checkIndex(index);
        switch (array) {
            case int[] a -> a[index] = value;
            case byte[] a -> a[index] = (byte) value;
            case boolean[] a -> a[index] = (value & 1) != 0;
            case char[] a -> a[index] = (char) value;
            case short[] a -> a[index] = (short) value;
            default -> throw new VmError("int store into " + descriptor);
        }
    }

    public long getLong(int index) {
        checkIndex(index);
        if (array instanceof long[] a) {
            return a[index];
        }
        throw new VmError("long load from " + descriptor);
    }

    public void setLong(int index, long value) {
        checkIndex(index);
        if (array instanceof long[] a) {
            a[index] = value;
            return;
        }
        throw new VmError("long store into " + descriptor);
    }

    public float getFloat(int index) {
        checkIndex(index);
        if (array instanceof float[] a) {
            return a[index];
        }
        throw new VmError("float load from " + descriptor);
    }

    public void setFloat(int index, float value) {
        checkIndex(index);
        if (array instanceof float[] a) {
            a[index] = value;
            return;
        }
        throw new VmError("float store into " + descriptor);
    }

    public double getDouble(int index) {
        checkIndex(index);
        if (array instanceof double[] a) {
            return a[index];
        }
        throw new VmError("double load from " + descriptor);
    }

    public void setDouble(int index, double value) {
        checkIndex(index);
        if (array instanceof double[] a) {
            a[index] = value;
            return;
        }
        throw new VmError("double store into " + descriptor);
    }

    public Object getReference(int index) {
        checkIndex(index);
        if (array instanceof Object[] a) {
            return a[index];
        }
        throw new VmError("reference load from " + descriptor);
    }

    public void setReference(int index, Object value) {
        checkIndex(index);
        if (array instanceof Object[] a) {
            a[index] = value;
            return;
        }
        throw new VmError("reference store into " + descriptor);
    }

    @Override
    public String toString() {
        return descriptor + "[length=" + length() + "]";
    }
}
