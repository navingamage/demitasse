/**
 * A Brainfuck interpreter, so that demitasse can run an interpreter.
 *
 * <p>The point is not Brainfuck. It is that this program is itself a
 * fetch-decode-execute loop over a tape and a program counter, running on a
 * fetch-decode-execute loop over an operand stack and a program counter. If the
 * inner one prints the right thing, the outer one got the whole instruction set
 * right: array indexing, wrapping byte arithmetic, a jump table built at
 * startup, and branches in both directions.
 */
public class Brainfuck {

    /** Prints "Hello World!" — the classic program, unmodified. */
    private static final String HELLO =
            "++++++++[>++++[>++>+++>+++>+<<<<-]>+>+>->>+[<]<-]>>.>---.+++++++..+++."
            + ">>.<-.<.+++.------.--------.>>+.>++.";

    public static void main(String[] args) {
        String source = args.length > 0 ? args[0] : HELLO;
        StringBuilder output = new StringBuilder();
        run(source, output);
        System.out.println(output.toString());
    }

    private static void run(String source, StringBuilder output) {
        byte[] tape = new byte[30000];
        int[] jumps = buildJumpTable(source);

        int pointer = 0;
        int pc = 0;
        while (pc < source.length()) {
            switch (source.charAt(pc)) {
                case '>' -> pointer++;
                case '<' -> pointer--;
                case '+' -> tape[pointer]++;
                case '-' -> tape[pointer]--;
                case '.' -> output.append((char) (tape[pointer] & 0xFF));
                case '[' -> {
                    if (tape[pointer] == 0) {
                        pc = jumps[pc];
                    }
                }
                case ']' -> {
                    if (tape[pointer] != 0) {
                        pc = jumps[pc];
                    }
                }
                default -> { }
            }
            pc++;
        }
    }

    /** Pairs every bracket with its match up front, so the loop never rescans. */
    private static int[] buildJumpTable(String source) {
        int[] jumps = new int[source.length()];
        int[] stack = new int[source.length()];
        int depth = 0;

        for (int i = 0; i < source.length(); i++) {
            char c = source.charAt(i);
            if (c == '[') {
                stack[depth++] = i;
            } else if (c == ']') {
                if (depth == 0) {
                    throw new IllegalArgumentException("unmatched ] at " + i);
                }
                int open = stack[--depth];
                jumps[open] = i;
                jumps[i] = open;
            }
        }
        if (depth != 0) {
            throw new IllegalArgumentException("unmatched [ at " + stack[depth - 1]);
        }
        return jumps;
    }
}
