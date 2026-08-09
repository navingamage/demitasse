package dev.navin.demitasse.interp;

import dev.navin.demitasse.GuestProgram;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * End-to-end: real javac output, run on the interpreter, compared against what
 * the Java source says should happen.
 */
class InterpreterTest {

    /** Wraps statements in a main method, so the tests read as programs. */
    private static String program(String body) {
        return """
                public class Prog {
                    public static void main(String[] args) {
                %s
                    }
                }
                """.formatted(body);
    }

    private static GuestProgram.Result run(String body, String... args) {
        GuestProgram.Result result = GuestProgram.run("Prog", program(body), args);
        assertTrue(result.succeeded(), () -> "program failed:\n" + result.err());
        return result;
    }

    @Nested
    @DisplayName("arithmetic")
    class Arithmetic {

        @Test
        @DisplayName("integer operators")
        void integers() {
            assertEquals("""
                    7
                    1
                    12
                    3
                    1
                    -4
                    """, run("""
                            System.out.println(3 + 4);
                            System.out.println(4 - 3);
                            System.out.println(3 * 4);
                            System.out.println(13 / 4);
                            System.out.println(13 % 4);
                            System.out.println(-(1 + 3));
                    """).lines());
        }

        @Test
        @DisplayName("integer division truncates toward zero, as the spec requires")
        void integerDivisionRounding() {
            assertEquals("-3\n-1\n", run("""
                            System.out.println(-13 / 4);
                            System.out.println(-13 % 4);
                    """).lines());
        }

        @Test
        @DisplayName("only the low bits of a shift distance are used")
        void shiftMasking() {
            // 1 << 33 is 1 << 1 for ints, but 1L << 33 really is a 33-bit shift.
            assertEquals("2\n8589934592\n-1\n2147483647\n", run("""
                            System.out.println(1 << 33);
                            System.out.println(1L << 33);
                            System.out.println(-1 >> 40);
                            System.out.println(-1 >>> 33);
                    """).lines());
        }

        @Test
        @DisplayName("integer overflow wraps rather than trapping")
        void overflowWraps() {
            assertEquals("-2147483648\n-9223372036854775808\n", run("""
                            System.out.println(Integer.MAX_VALUE + 1);
                            System.out.println(Long.MAX_VALUE + 1L);
                    """).lines());
        }

        @Test
        @DisplayName("floating point comparisons follow NaN's rules")
        void floatingPoint() {
            assertEquals("false\nfalse\nfalse\ntrue\n", run("""
                            double nan = 0.0 / 0.0;
                            System.out.println(nan < 1.0);
                            System.out.println(nan > 1.0);
                            System.out.println(nan == nan);
                            System.out.println(nan != nan);
                    """).lines());
        }

        @Test
        @DisplayName("narrowing conversions truncate the way the cast instructions do")
        void conversions() {
            // d2i saturates rather than wrapping, which is the one place a JVM
            // narrowing conversion does not agree with two's complement truncation.
            assertEquals("-1\n65535\n-1\n1\n2147483647\n", run("""
                            System.out.println((byte) 255);
                            System.out.println((int) (char) -1);
                            System.out.println((short) 65535);
                            System.out.println((int) 1.9);
                            System.out.println((int) 1e30);
                    """).lines());
        }
    }

    @Nested
    @DisplayName("control flow")
    class ControlFlow {

        @Test
        @DisplayName("loops with a backward branch")
        void loops() {
            assertEquals("55\n", run("""
                            int total = 0;
                            for (int i = 1; i <= 10; i++) {
                                total += i;
                            }
                            System.out.println(total);
                    """).lines());
        }

        @Test
        @DisplayName("a dense switch compiles to tableswitch and still dispatches")
        void tableSwitch() {
            assertEquals("one\ntwo\nthree\nmany\n", run("""
                            for (int i = 1; i <= 4; i++) {
                                switch (i) {
                                    case 1 -> System.out.println("one");
                                    case 2 -> System.out.println("two");
                                    case 3 -> System.out.println("three");
                                    default -> System.out.println("many");
                                }
                            }
                    """).lines());
        }

        @Test
        @DisplayName("a sparse switch compiles to lookupswitch and still dispatches")
        void lookupSwitch() {
            assertEquals("small\nbig\nother\n", run("""
                            int[] keys = { 1, 1000000, 7 };
                            for (int key : keys) {
                                switch (key) {
                                    case 1 -> System.out.println("small");
                                    case 1000000 -> System.out.println("big");
                                    default -> System.out.println("other");
                                }
                            }
                    """).lines());
        }

        @Test
        @DisplayName("nested loops with early exit")
        void nestedLoops() {
            assertEquals("2,3\n", run("""
                            outer:
                            for (int i = 0; i < 5; i++) {
                                for (int j = 0; j < 5; j++) {
                                    if (i * j == 6) {
                                        System.out.println(i + "," + j);
                                        break outer;
                                    }
                                }
                            }
                    """).lines());
        }
    }

    @Nested
    @DisplayName("objects")
    class Objects {

        @Test
        @DisplayName("fields, constructors and instance methods")
        void instances() {
            GuestProgram.Result result = GuestProgram.runAll("Prog", java.util.Map.of(
                    "Counter", """
                            public class Counter {
                                private int count;
                                private final int step;

                                public Counter(int step) {
                                    this.step = step;
                                }

                                public int bump() {
                                    count += step;
                                    return count;
                                }
                            }
                            """,
                    "Prog", """
                            public class Prog {
                                public static void main(String[] args) {
                                    Counter c = new Counter(3);
                                    c.bump();
                                    c.bump();
                                    System.out.println(c.bump());
                                }
                            }
                            """));

            assertTrue(result.succeeded(), result.err());
            assertEquals("9\n", result.lines());
        }

        @Test
        @DisplayName("virtual dispatch selects on the runtime type, not the static one")
        void virtualDispatch() {
            GuestProgram.Result result = GuestProgram.runAll("Prog", java.util.Map.of(
                    "Shape", """
                            public abstract class Shape {
                                abstract int area();
                                public String describe() { return getClass().getSimpleName() + "=" + area(); }
                            }
                            """,
                    "Square", """
                            public class Square extends Shape {
                                private final int side;
                                public Square(int side) { this.side = side; }
                                int area() { return side * side; }
                            }
                            """,
                    "Rect", """
                            public class Rect extends Shape {
                                private final int w, h;
                                public Rect(int w, int h) { this.w = w; this.h = h; }
                                int area() { return w * h; }
                            }
                            """,
                    "Prog", """
                            public class Prog {
                                public static void main(String[] args) {
                                    Shape[] shapes = { new Square(3), new Rect(2, 5) };
                                    for (Shape s : shapes) {
                                        System.out.println(s.describe());
                                    }
                                }
                            }
                            """));

            assertTrue(result.succeeded(), result.err());
            assertEquals("Square=9\nRect=10\n", result.lines());
        }

        @Test
        @DisplayName("interfaces dispatch through invokeinterface")
        void interfaces() {
            GuestProgram.Result result = GuestProgram.runAll("Prog", java.util.Map.of(
                    "Greeter", """
                            public interface Greeter {
                                String greet(String name);
                                default String shout(String name) { return greet(name).toUpperCase(); }
                            }
                            """,
                    "Polite", """
                            public class Polite implements Greeter {
                                public String greet(String name) { return "hello, " + name; }
                            }
                            """,
                    "Prog", """
                            public class Prog {
                                public static void main(String[] args) {
                                    Greeter g = new Polite();
                                    System.out.println(g.greet("world"));
                                    System.out.println(g.shout("world"));
                                }
                            }
                            """));

            assertTrue(result.succeeded(), result.err());
            assertEquals("hello, world\nHELLO, WORLD\n", result.lines());
        }

        @Test
        @DisplayName("static fields survive across calls and initialise lazily")
        void staticState() {
            GuestProgram.Result result = GuestProgram.runAll("Prog", java.util.Map.of(
                    "Registry", """
                            public class Registry {
                                static int created;
                                static final String NAME;
                                static { NAME = "registry"; }
                                static int next() { return ++created; }
                            }
                            """,
                    "Prog", """
                            public class Prog {
                                public static void main(String[] args) {
                                    Registry.next();
                                    Registry.next();
                                    System.out.println(Registry.NAME + ":" + Registry.next());
                                }
                            }
                            """));

            assertTrue(result.succeeded(), result.err());
            assertEquals("registry:3\n", result.lines());
        }

        @Test
        @DisplayName("instanceof and checkcast walk the real supertype chain")
        void typeTests() {
            GuestProgram.Result result = GuestProgram.runAll("Prog", java.util.Map.of(
                    "Animal", "public class Animal { }",
                    "Dog", "public class Dog extends Animal { }",
                    "Prog", """
                            public class Prog {
                                public static void main(String[] args) {
                                    Object o = new Dog();
                                    System.out.println(o instanceof Dog);
                                    System.out.println(o instanceof Animal);
                                    System.out.println(o instanceof String);
                                    Animal a = (Animal) o;
                                    System.out.println(a != null);
                                }
                            }
                            """));

            assertTrue(result.succeeded(), result.err());
            assertEquals("true\ntrue\nfalse\ntrue\n", result.lines());
        }
    }

    @Nested
    @DisplayName("arrays")
    class Arrays {

        @Test
        @DisplayName("primitive arrays load and store with the right widths")
        void primitiveArrays() {
            assertEquals("3\n6\n-1\n65535\n", run("""
                            int[] ints = new int[3];
                            ints[0] = 1;
                            ints[1] = 2;
                            ints[2] = 3;
                            System.out.println(ints.length);
                            System.out.println(ints[0] + ints[1] + ints[2]);

                            byte[] bytes = new byte[1];
                            bytes[0] = (byte) 255;
                            System.out.println(bytes[0]);

                            char[] chars = new char[1];
                            chars[0] = (char) -1;
                            System.out.println((int) chars[0]);
                    """).lines());
        }

        @Test
        @DisplayName("multi-dimensional allocation fills only the requested levels")
        void multiDimensional() {
            assertEquals("2\n3\n42\nnull\n", run("""
                            int[][] grid = new int[2][3];
                            grid[1][2] = 42;
                            System.out.println(grid.length);
                            System.out.println(grid[0].length);
                            System.out.println(grid[1][2]);

                            int[][] ragged = new int[2][];
                            System.out.println(ragged[0]);
                    """).lines());
        }

        @Test
        @DisplayName("command line arguments arrive as a String array")
        void programArguments() {
            assertEquals("2\nalpha\nbeta\n", run("""
                            System.out.println(args.length);
                            for (String arg : args) {
                                System.out.println(arg);
                            }
                    """, "alpha", "beta").lines());
        }
    }

    @Nested
    @DisplayName("exceptions")
    class Exceptions {

        @Test
        @DisplayName("division by zero is catchable by the program")
        void catchArithmetic() {
            assertEquals("caught\nafter\n", run("""
                            try {
                                int zero = 0;
                                System.out.println(1 / zero);
                            } catch (ArithmeticException e) {
                                System.out.println("caught");
                            }
                            System.out.println("after");
                    """).lines());
        }

        @Test
        @DisplayName("a null dereference raises NullPointerException")
        void catchNullPointer() {
            assertEquals("npe\n", run("""
                            String s = null;
                            try {
                                System.out.println(s.length());
                            } catch (NullPointerException e) {
                                System.out.println("npe");
                            }
                    """).lines());
        }

        @Test
        @DisplayName("an out of bounds index reports the index and the length")
        void arrayIndex() {
            assertEquals("Index 5 out of bounds for length 3\n", run("""
                            int[] a = new int[3];
                            try {
                                a[5] = 1;
                            } catch (ArrayIndexOutOfBoundsException e) {
                                System.out.println(e.getMessage());
                            }
                    """).lines());
        }

        @Test
        @DisplayName("catch clauses are matched by subtype, in table order")
        void catchBySubtype() {
            assertEquals("runtime\n", run("""
                            try {
                                throw new IllegalStateException("boom");
                            } catch (java.io.IOError e) {
                                System.out.println("io");
                            } catch (RuntimeException e) {
                                System.out.println("runtime");
                            }
                    """).lines());
        }

        @Test
        @DisplayName("finally runs on the way out, exception or not")
        void finallyBlocks() {
            assertEquals("try\nfinally\ncaught\n", run("""
                            try {
                                try {
                                    System.out.println("try");
                                    throw new RuntimeException("x");
                                } finally {
                                    System.out.println("finally");
                                }
                            } catch (RuntimeException e) {
                                System.out.println("caught");
                            }
                    """).lines());
        }

        @Test
        @DisplayName("an exception propagates out of nested calls to a handler up the stack")
        void propagation() {
            GuestProgram.Result result = GuestProgram.runAll("Prog", java.util.Map.of("Prog", """
                    public class Prog {
                        static int deep(int n) {
                            if (n == 0) {
                                throw new IllegalArgumentException("bottom");
                            }
                            return deep(n - 1);
                        }

                        public static void main(String[] args) {
                            try {
                                deep(5);
                            } catch (IllegalArgumentException e) {
                                System.out.println("caught " + e.getMessage());
                            }
                        }
                    }
                    """));

            assertTrue(result.succeeded(), result.err());
            assertEquals("caught bottom\n", result.lines());
        }

        @Test
        @DisplayName("an uncaught exception exits non-zero with a guest stack trace")
        void uncaught() {
            GuestProgram.Result result = GuestProgram.runAll("Prog", java.util.Map.of("Prog", """
                    public class Prog {
                        static void inner() {
                            throw new IllegalStateException("no handler here");
                        }

                        public static void main(String[] args) {
                            inner();
                        }
                    }
                    """));

            assertEquals(1, result.status());
            assertTrue(result.err().contains("IllegalStateException"), result.err());
            assertTrue(result.err().contains("no handler here"), result.err());
            assertTrue(result.err().contains("Prog.inner"), result.err());
            assertTrue(result.err().contains("Prog.main"), result.err());
        }
    }

    @Nested
    @DisplayName("recursion")
    class Recursion {

        @Test
        @DisplayName("recursive calls each get their own frame")
        void factorial() {
            GuestProgram.Result result = GuestProgram.runAll("Prog", java.util.Map.of("Prog", """
                    public class Prog {
                        static long fact(int n) { return n <= 1 ? 1L : n * fact(n - 1); }
                        static int fib(int n) { return n < 2 ? n : fib(n - 1) + fib(n - 2); }

                        public static void main(String[] args) {
                            System.out.println(fact(20));
                            System.out.println(fib(20));
                        }
                    }
                    """));

            assertTrue(result.succeeded(), result.err());
            assertEquals("2432902008176640000\n6765\n", result.lines());
        }

        @Test
        @DisplayName("unbounded recursion becomes StackOverflowError, not a host crash")
        void stackOverflow() {
            GuestProgram.Result result = GuestProgram.runAll("Prog", java.util.Map.of("Prog", """
                    public class Prog {
                        static int forever(int n) { return forever(n + 1); }

                        public static void main(String[] args) {
                            try {
                                forever(0);
                            } catch (StackOverflowError e) {
                                System.out.println("overflowed");
                            }
                        }
                    }
                    """));

            assertTrue(result.succeeded(), result.err());
            assertEquals("overflowed\n", result.lines());
        }
    }
}
