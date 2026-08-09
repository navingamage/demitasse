package dev.navin.demitasse.natives;

import dev.navin.demitasse.runtime.ArrayRef;
import dev.navin.demitasse.runtime.Instance;
import dev.navin.demitasse.runtime.JavaException;
import dev.navin.demitasse.runtime.Klass;
import dev.navin.demitasse.runtime.Vm;

import java.io.PrintWriter;

/**
 * The smallest standard library a program can be recognisably Java against.
 *
 * <p>These are built-ins, not a JDK: {@code java/lang/String} here has no
 * {@code value} array and no {@code coder}, it has a host {@code String} in its
 * payload. That is a real limitation — a program that reflects over
 * {@code String}'s fields will find none — and it is the right trade for a
 * project about how bytecode executes rather than about how the JDK is built.
 * Point the class path at a real {@code java.base} and the class path wins;
 * these are only used for names nothing else provides.
 *
 * <p>{@code java/lang/Object.&lt;init&gt;} matters more than it looks: every
 * constructor javac emits ends in a chain of {@code invokespecial} up to it, so
 * without this no object can be constructed at all.
 */
public final class CoreNatives {

    public static final String OBJECT = "java/lang/Object";
    public static final String STRING = "java/lang/String";
    public static final String STRING_BUILDER = "java/lang/StringBuilder";
    public static final String CLASS = "java/lang/Class";
    public static final String SYSTEM = "java/lang/System";
    public static final String MATH = "java/lang/Math";
    public static final String INTEGER = "java/lang/Integer";
    public static final String LONG = "java/lang/Long";
    public static final String PRINT_STREAM = "java/io/PrintStream";
    public static final String THROWABLE = "java/lang/Throwable";

    public static void install(Natives natives) {
        declareClasses(natives);
        object(natives);
        string(natives);
        stringBuilder(natives);
        system(natives);
        printStream(natives);
        math(natives);
        boxes(natives);
        throwable(natives);
        classObjects(natives);
    }

    private static void classObjects(Natives natives) {
        natives.bind(CLASS, "getName", "()Ljava/lang/String;",
                        (vm, args) -> vm.internString(self(args).payload(Klass.class).name().replace('/', '.')))
                .bind(CLASS, "toString", "()Ljava/lang/String;",
                        (vm, args) -> vm.internString(
                                "class " + self(args).payload(Klass.class).name().replace('/', '.')))
                .bind(CLASS, "getSimpleName", "()Ljava/lang/String;", (vm, args) -> {
                    String name = self(args).payload(Klass.class).name();
                    return vm.internString(name.substring(name.lastIndexOf('/') + 1));
                });
    }

    private static void declareClasses(Natives natives) {
        natives.declareClass(OBJECT, null)
                .declareClass(STRING, OBJECT)
                .declareClass(STRING_BUILDER, OBJECT)
                .declareClass(CLASS, OBJECT)
                .declareClass(SYSTEM, OBJECT)
                .declareClass(MATH, OBJECT)
                .declareClass(INTEGER, OBJECT)
                .declareClass(LONG, OBJECT)
                .declareClass(PRINT_STREAM, OBJECT)
                .declareClass(THROWABLE, OBJECT);

        // The exception hierarchy the interpreter itself raises. Shallow, but the
        // shape is what matters: catch(RuntimeException) has to catch a division
        // by zero, and that only works if the supertype chain is real.
        natives.declareClass("java/lang/Error", THROWABLE)
                .declareClass("java/lang/Exception", THROWABLE)
                .declareClass("java/lang/RuntimeException", "java/lang/Exception")
                .declareClass("java/lang/ArithmeticException", "java/lang/RuntimeException")
                .declareClass("java/lang/NullPointerException", "java/lang/RuntimeException")
                .declareClass("java/lang/ClassCastException", "java/lang/RuntimeException")
                .declareClass("java/lang/IllegalArgumentException", "java/lang/RuntimeException")
                .declareClass("java/lang/IllegalStateException", "java/lang/RuntimeException")
                .declareClass("java/lang/IndexOutOfBoundsException", "java/lang/RuntimeException")
                .declareClass("java/lang/ArrayIndexOutOfBoundsException", "java/lang/IndexOutOfBoundsException")
                .declareClass("java/lang/StringIndexOutOfBoundsException", "java/lang/IndexOutOfBoundsException")
                .declareClass("java/lang/NegativeArraySizeException", "java/lang/RuntimeException")
                .declareClass("java/lang/UnsupportedOperationException", "java/lang/RuntimeException")
                .declareClass("java/lang/StackOverflowError", "java/lang/Error")
                .declareClass("java/lang/AbstractMethodError", "java/lang/Error")
                .declareClass("java/lang/NoSuchFieldError", "java/lang/Error")
                .declareClass("java/lang/NoSuchMethodError", "java/lang/Error")
                .declareClass("java/lang/NoClassDefFoundError", "java/lang/Error")
                .declareClass("java/lang/ClassFormatError", "java/lang/Error")
                .declareClass("java/lang/ClassCircularityError", "java/lang/Error");
    }

    private static void object(Natives natives) {
        natives.bind(OBJECT, "<init>", "()V", (vm, args) -> null)
                .bind(OBJECT, "hashCode", "()I", (vm, args) -> System.identityHashCode(args[0]))
                .bind(OBJECT, "equals", "(Ljava/lang/Object;)Z", (vm, args) -> args[0] == args[1])
                .bind(OBJECT, "toString", "()Ljava/lang/String;",
                        (vm, args) -> vm.internString(String.valueOf(args[0])))
                .bind(OBJECT, "getClass", "()Ljava/lang/Class;",
                        (vm, args) -> vm.classObject(classOf(vm, args[0])));
    }

    private static void string(Natives natives) {
        natives.bind(STRING, "<init>", "()V", (vm, args) -> {
                    self(args).payload("");
                    return null;
                })
                .bind(STRING, "<init>", "(Ljava/lang/String;)V", (vm, args) -> {
                    self(args).payload(vm.stringValue(args[1]));
                    return null;
                })
                .bind(STRING, "length", "()I", (vm, args) -> host(vm, args[0]).length())
                .bind(STRING, "isEmpty", "()Z", (vm, args) -> host(vm, args[0]).isEmpty())
                .bind(STRING, "charAt", "(I)C", (vm, args) -> {
                    String s = host(vm, args[0]);
                    int index = (Integer) args[1];
                    if (index < 0 || index >= s.length()) {
                        throw new JavaException("java/lang/StringIndexOutOfBoundsException",
                                "index %d, length %d".formatted(index, s.length()));
                    }
                    return s.charAt(index);
                })
                .bind(STRING, "hashCode", "()I", (vm, args) -> host(vm, args[0]).hashCode())
                .bind(STRING, "toString", "()Ljava/lang/String;", (vm, args) -> args[0])
                .bind(STRING, "equals", "(Ljava/lang/Object;)Z", (vm, args) ->
                        args[1] instanceof Instance other
                                && other.payload() instanceof String s
                                && s.equals(host(vm, args[0])))
                .bind(STRING, "compareTo", "(Ljava/lang/String;)I",
                        (vm, args) -> host(vm, args[0]).compareTo(vm.stringValue(args[1])))
                .bind(STRING, "concat", "(Ljava/lang/String;)Ljava/lang/String;",
                        (vm, args) -> vm.newStringUninterned(host(vm, args[0]) + vm.stringValue(args[1])))
                .bind(STRING, "substring", "(I)Ljava/lang/String;",
                        (vm, args) -> vm.newStringUninterned(substring(vm, args[0], (Integer) args[1], -1)))
                .bind(STRING, "substring", "(II)Ljava/lang/String;", (vm, args) ->
                        vm.newStringUninterned(substring(vm, args[0], (Integer) args[1], (Integer) args[2])))
                .bind(STRING, "indexOf", "(Ljava/lang/String;)I",
                        (vm, args) -> host(vm, args[0]).indexOf(vm.stringValue(args[1])))
                .bind(STRING, "trim", "()Ljava/lang/String;",
                        (vm, args) -> vm.newStringUninterned(host(vm, args[0]).trim()))
                .bind(STRING, "toUpperCase", "()Ljava/lang/String;",
                        (vm, args) -> vm.newStringUninterned(host(vm, args[0]).toUpperCase(java.util.Locale.ROOT)))
                .bind(STRING, "toLowerCase", "()Ljava/lang/String;",
                        (vm, args) -> vm.newStringUninterned(host(vm, args[0]).toLowerCase(java.util.Locale.ROOT)))
                .bind(STRING, "intern", "()Ljava/lang/String;",
                        (vm, args) -> vm.internString(host(vm, args[0])))
                .bind(STRING, "valueOf", "(I)Ljava/lang/String;",
                        (vm, args) -> vm.internString(String.valueOf(args[0])))
                .bind(STRING, "valueOf", "(J)Ljava/lang/String;",
                        (vm, args) -> vm.internString(String.valueOf(args[0])))
                .bind(STRING, "valueOf", "(Z)Ljava/lang/String;",
                        (vm, args) -> vm.internString(String.valueOf(args[0])))
                .bind(STRING, "valueOf", "(C)Ljava/lang/String;",
                        (vm, args) -> vm.internString(String.valueOf(args[0])))
                .bind(STRING, "valueOf", "(D)Ljava/lang/String;",
                        (vm, args) -> vm.internString(String.valueOf(args[0])))
                .bind(STRING, "valueOf", "(Ljava/lang/Object;)Ljava/lang/String;",
                        (vm, args) -> vm.internString(vm.describe(args[0])));
    }

    private static String substring(Vm vm, Object self, int begin, int end) {
        String s = host(vm, self);
        int to = end < 0 ? s.length() : end;
        if (begin < 0 || to > s.length() || begin > to) {
            throw new JavaException("java/lang/StringIndexOutOfBoundsException",
                    "begin %d, end %d, length %d".formatted(begin, to, s.length()));
        }
        return s.substring(begin, to);
    }

    private static void stringBuilder(Natives natives) {
        natives.bind(STRING_BUILDER, "<init>", "()V", (vm, args) -> {
            self(args).payload(new StringBuilder());
            return null;
        });
        natives.bind(STRING_BUILDER, "<init>", "(Ljava/lang/String;)V", (vm, args) -> {
            self(args).payload(new StringBuilder(vm.stringValue(args[1])));
            return null;
        });
        for (String descriptor : new String[] {
                "(I)Ljava/lang/StringBuilder;", "(J)Ljava/lang/StringBuilder;",
                "(F)Ljava/lang/StringBuilder;", "(D)Ljava/lang/StringBuilder;",
                "(Z)Ljava/lang/StringBuilder;", "(C)Ljava/lang/StringBuilder;",
                "(Ljava/lang/String;)Ljava/lang/StringBuilder;",
                "(Ljava/lang/Object;)Ljava/lang/StringBuilder;" }) {
            // append returns this, which is what makes javac's concat chain work.
            natives.bind(STRING_BUILDER, "append", descriptor, (vm, args) -> {
                builder(args).append(vm.describe(args[1]));
                return args[0];
            });
        }
        natives.bind(STRING_BUILDER, "length", "()I", (vm, args) -> builder(args).length());
        natives.bind(STRING_BUILDER, "toString", "()Ljava/lang/String;",
                (vm, args) -> vm.newStringUninterned(builder(args).toString()));
    }

    private static void system(Natives natives) {
        natives.declareStaticField(SYSTEM, "out", "Ljava/io/PrintStream;",
                vm -> printStreamFor(vm, vm.out()));
        natives.declareStaticField(SYSTEM, "err", "Ljava/io/PrintStream;",
                vm -> printStreamFor(vm, vm.err()));

        natives.bind(SYSTEM, "currentTimeMillis", "()J", (vm, args) -> System.currentTimeMillis());
        natives.bind(SYSTEM, "nanoTime", "()J", (vm, args) -> System.nanoTime());
        natives.bind(SYSTEM, "lineSeparator", "()Ljava/lang/String;",
                (vm, args) -> vm.internString(System.lineSeparator()));
        natives.bind(SYSTEM, "identityHashCode", "(Ljava/lang/Object;)I",
                (vm, args) -> System.identityHashCode(args[1]));
    }

    private static Instance printStreamFor(Vm vm, PrintWriter writer) {
        Instance stream = vm.load(PRINT_STREAM).newInstance();
        stream.payload(writer);
        return stream;
    }

    private static void printStream(Natives natives) {
        for (String descriptor : new String[] {
                "(I)V", "(J)V", "(F)V", "(D)V", "(Z)V", "(C)V",
                "(Ljava/lang/String;)V", "(Ljava/lang/Object;)V" }) {
            natives.bind(PRINT_STREAM, "println", descriptor, (vm, args) -> {
                writer(args).println(vm.describe(args[1]));
                return null;
            });
            natives.bind(PRINT_STREAM, "print", descriptor, (vm, args) -> {
                writer(args).print(vm.describe(args[1]));
                return null;
            });
        }
        natives.bind(PRINT_STREAM, "println", "()V", (vm, args) -> {
            writer(args).println();
            return null;
        });
        natives.bind(PRINT_STREAM, "flush", "()V", (vm, args) -> {
            writer(args).flush();
            return null;
        });
    }

    private static void math(Natives natives) {
        natives.bind(MATH, "abs", "(I)I", (vm, args) -> Math.abs((Integer) args[0]))
                .bind(MATH, "abs", "(J)J", (vm, args) -> Math.abs((Long) args[0]))
                .bind(MATH, "abs", "(D)D", (vm, args) -> Math.abs((Double) args[0]))
                .bind(MATH, "max", "(II)I", (vm, args) -> Math.max((Integer) args[0], (Integer) args[1]))
                .bind(MATH, "min", "(II)I", (vm, args) -> Math.min((Integer) args[0], (Integer) args[1]))
                .bind(MATH, "max", "(JJ)J", (vm, args) -> Math.max((Long) args[0], (Long) args[1]))
                .bind(MATH, "min", "(JJ)J", (vm, args) -> Math.min((Long) args[0], (Long) args[1]))
                .bind(MATH, "sqrt", "(D)D", (vm, args) -> Math.sqrt((Double) args[0]))
                .bind(MATH, "pow", "(DD)D", (vm, args) -> Math.pow((Double) args[0], (Double) args[1]))
                .bind(MATH, "floor", "(D)D", (vm, args) -> Math.floor((Double) args[0]))
                .bind(MATH, "ceil", "(D)D", (vm, args) -> Math.ceil((Double) args[0]));
    }

    private static void boxes(Natives natives) {
        natives.bind(INTEGER, "parseInt", "(Ljava/lang/String;)I", (vm, args) -> {
                    try {
                        return Integer.parseInt(vm.stringValue(args[0]));
                    } catch (NumberFormatException e) {
                        throw new JavaException("java/lang/IllegalArgumentException", e.getMessage());
                    }
                })
                .bind(INTEGER, "toString", "(I)Ljava/lang/String;",
                        (vm, args) -> vm.internString(String.valueOf(args[0])))
                .bind(INTEGER, "toBinaryString", "(I)Ljava/lang/String;",
                        (vm, args) -> vm.internString(Integer.toBinaryString((Integer) args[0])))
                .bind(INTEGER, "toHexString", "(I)Ljava/lang/String;",
                        (vm, args) -> vm.internString(Integer.toHexString((Integer) args[0])))
                .bind(INTEGER, "bitCount", "(I)I", (vm, args) -> Integer.bitCount((Integer) args[0]))
                .bind(LONG, "toString", "(J)Ljava/lang/String;",
                        (vm, args) -> vm.internString(String.valueOf(args[0])))
                .bind(LONG, "toHexString", "(J)Ljava/lang/String;",
                        (vm, args) -> vm.internString(Long.toHexString((Long) args[0])))
                .bind(LONG, "bitCount", "(J)I", (vm, args) -> Long.bitCount((Long) args[0]));
    }

    private static void throwable(Natives natives) {
        natives.bind(THROWABLE, "<init>", "()V", (vm, args) -> null);
        natives.bind(THROWABLE, "<init>", "(Ljava/lang/String;)V", (vm, args) -> {
            self(args).payload(vm.stringValue(args[1]));
            return null;
        });
        natives.bind(THROWABLE, "getMessage", "()Ljava/lang/String;", (vm, args) -> {
            Object message = self(args).payload();
            return message == null ? null : vm.internString(String.valueOf(message));
        });
        natives.bind(THROWABLE, "toString", "()Ljava/lang/String;", (vm, args) -> {
            Instance self = self(args);
            String name = self.klass().name().replace('/', '.');
            Object message = self.payload();
            return vm.internString(message == null ? name : name + ": " + message);
        });
    }

    // ------------------------------------------------------------- unwrapping

    private static Instance self(Object[] args) {
        if (args[0] instanceof Instance instance) {
            return instance;
        }
        throw JavaException.nullPointer("receiver is " + args[0]);
    }

    private static String host(Vm vm, Object ref) {
        String value = vm.stringValue(ref);
        if (value == null) {
            throw JavaException.nullPointer("String receiver is null");
        }
        return value;
    }

    private static StringBuilder builder(Object[] args) {
        return self(args).payload(StringBuilder.class);
    }

    private static PrintWriter writer(Object[] args) {
        return self(args).payload(PrintWriter.class);
    }

    private static Klass classOf(Vm vm, Object ref) {
        return switch (ref) {
            case Instance instance -> instance.klass();
            case ArrayRef array -> vm.load(array.descriptor());
            case null -> throw JavaException.nullPointer("getClass on null");
            default -> throw new dev.navin.demitasse.runtime.VmError("not a guest reference: " + ref);
        };
    }

    private CoreNatives() {
    }
}
