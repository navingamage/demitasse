package dev.navin.demitasse.classfile;

import java.util.ArrayList;
import java.util.List;

/**
 * Field and method descriptors (JVMS 4.3).
 *
 * <p>The interpreter needs two things from a descriptor before it can call
 * anything: how many local slots the arguments occupy — {@code long} and
 * {@code double} take two — and whether the method returns a value at all.
 */
public final class Descriptor {

    /** A JVM type as it appears in a descriptor. */
    public sealed interface Type {

        /** Local-variable and operand-stack slots this type occupies: 2 for long/double. */
        int slots();

        /** Source-level spelling, e.g. {@code java.lang.String[]}. */
        String pretty();

        enum Primitive implements Type {
            BYTE('B', "byte", 1),
            CHAR('C', "char", 1),
            DOUBLE('D', "double", 2),
            FLOAT('F', "float", 1),
            INT('I', "int", 1),
            LONG('J', "long", 2),
            SHORT('S', "short", 1),
            BOOLEAN('Z', "boolean", 1),
            VOID('V', "void", 0);

            private final char code;
            private final String pretty;
            private final int slots;

            Primitive(char code, String pretty, int slots) {
                this.code = code;
                this.pretty = pretty;
                this.slots = slots;
            }

            public char code() {
                return code;
            }

            @Override public int slots() { return slots; }
            @Override public String pretty() { return pretty; }

            static Primitive of(char c) {
                for (Primitive p : values()) {
                    if (p.code == c) {
                        return p;
                    }
                }
                throw new ClassFormatException("not a primitive type code: '" + c + "'");
            }
        }

        /** {@code Lcom/example/Foo;} — stored in internal form, slashes and all. */
        record Reference(String internalName) implements Type {
            @Override public int slots() { return 1; }
            @Override public String pretty() { return internalName.replace('/', '.'); }
        }

        record Array(Type component) implements Type {
            @Override public int slots() { return 1; }
            @Override public String pretty() { return component.pretty() + "[]"; }

            public int dimensions() {
                return component instanceof Array a ? a.dimensions() + 1 : 1;
            }
        }
    }

    /** A parsed method descriptor. */
    public record Method(List<Type> parameters, Type returnType) {

        /**
         * Argument slots, <em>not</em> counting {@code this}. This is what
         * decides where the callee's arguments land in its local array.
         */
        public int argumentSlots() {
            int n = 0;
            for (Type t : parameters) {
                n += t.slots();
            }
            return n;
        }

        public boolean returnsValue() {
            return returnType != Type.Primitive.VOID;
        }

        public String pretty(String name) {
            List<String> ps = new ArrayList<>(parameters.size());
            for (Type t : parameters) {
                ps.add(t.pretty());
            }
            return "%s %s(%s)".formatted(returnType.pretty(), name, String.join(", ", ps));
        }
    }

    public static Type parseField(String descriptor) {
        Cursor c = new Cursor(descriptor);
        Type t = parseType(c);
        if (!c.atEnd()) {
            throw new ClassFormatException("trailing junk in field descriptor: " + descriptor);
        }
        return t;
    }

    public static Method parseMethod(String descriptor) {
        Cursor c = new Cursor(descriptor);
        if (c.next() != '(') {
            throw new ClassFormatException("method descriptor must start with '(': " + descriptor);
        }
        List<Type> params = new ArrayList<>();
        while (c.peek() != ')') {
            params.add(parseType(c));
        }
        c.next(); // consume ')'
        Type ret = parseType(c);
        if (!c.atEnd()) {
            throw new ClassFormatException("trailing junk in method descriptor: " + descriptor);
        }
        return new Method(List.copyOf(params), ret);
    }

    /**
     * Argument slots without materialising the parameter list. The interpreter
     * calls this on every {@code invoke*}, so it stays allocation-free.
     */
    public static int argumentSlots(String methodDescriptor) {
        int slots = 0;
        int i = 1; // skip '('
        if (methodDescriptor.isEmpty() || methodDescriptor.charAt(0) != '(') {
            throw new ClassFormatException("method descriptor must start with '(': " + methodDescriptor);
        }
        while (i < methodDescriptor.length() && methodDescriptor.charAt(i) != ')') {
            char c = methodDescriptor.charAt(i);
            switch (c) {
                case '[' -> {
                    do {
                        i++;
                    } while (i < methodDescriptor.length() && methodDescriptor.charAt(i) == '[');
                    if (i < methodDescriptor.length() && methodDescriptor.charAt(i) == 'L') {
                        i = methodDescriptor.indexOf(';', i);
                        if (i < 0) {
                            throw new ClassFormatException("unterminated object type in " + methodDescriptor);
                        }
                    }
                    i++;
                    slots += 1;
                }
                case 'L' -> {
                    i = methodDescriptor.indexOf(';', i);
                    if (i < 0) {
                        throw new ClassFormatException("unterminated object type in " + methodDescriptor);
                    }
                    i++;
                    slots += 1;
                }
                case 'J', 'D' -> {
                    i++;
                    slots += 2;
                }
                default -> {
                    Type.Primitive.of(c); // validates
                    i++;
                    slots += 1;
                }
            }
        }
        if (i >= methodDescriptor.length()) {
            throw new ClassFormatException("unterminated parameter list in " + methodDescriptor);
        }
        return slots;
    }

    /** The return type code of a method descriptor, e.g. {@code 'V'} or {@code 'L'}. */
    public static char returnTypeCode(String methodDescriptor) {
        int close = methodDescriptor.lastIndexOf(')');
        if (close < 0 || close + 1 >= methodDescriptor.length()) {
            throw new ClassFormatException("no return type in " + methodDescriptor);
        }
        return methodDescriptor.charAt(close + 1);
    }

    private static Type parseType(Cursor c) {
        char ch = c.next();
        return switch (ch) {
            case 'L' -> {
                int semi = c.indexOf(';');
                String internal = c.slice(semi);
                c.position(semi + 1);
                if (internal.isEmpty()) {
                    throw new ClassFormatException("empty class name in descriptor " + c.source());
                }
                yield new Type.Reference(internal);
            }
            case '[' -> new Type.Array(parseType(c));
            default -> Type.Primitive.of(ch);
        };
    }

    private static final class Cursor {
        private final String s;
        private int i;

        Cursor(String s) {
            this.s = s;
        }

        String source() {
            return s;
        }

        boolean atEnd() {
            return i >= s.length();
        }

        char next() {
            if (atEnd()) {
                throw new ClassFormatException("descriptor ended early: " + s);
            }
            return s.charAt(i++);
        }

        char peek() {
            if (atEnd()) {
                throw new ClassFormatException("descriptor ended early: " + s);
            }
            return s.charAt(i);
        }

        int indexOf(char c) {
            int at = s.indexOf(c, i);
            if (at < 0) {
                throw new ClassFormatException("expected '%c' in descriptor %s".formatted(c, s));
            }
            return at;
        }

        String slice(int end) {
            return s.substring(i, end);
        }

        void position(int p) {
            this.i = p;
        }
    }

    private Descriptor() {
    }
}
