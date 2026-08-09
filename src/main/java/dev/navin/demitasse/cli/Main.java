package dev.navin.demitasse.cli;

import dev.navin.demitasse.classfile.ClassFile;
import dev.navin.demitasse.classfile.ClassFileReader;
import dev.navin.demitasse.classfile.ClassFormatException;
import dev.navin.demitasse.disasm.Disassembler;

import java.io.IOException;
import java.io.PrintWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** Command line entry point. */
public final class Main {

    private static final String USAGE = """
            demitasse - a small JVM

            usage:
              demitasse disasm [-p] <file.class>...   disassemble, like javap -c
                  -p    also dump the constant pool

            exit status: 0 on success, 1 on a bad class file, 2 on bad usage
            """;

    public static void main(String[] args) {
        System.exit(run(args, new PrintWriter(System.out, true), new PrintWriter(System.err, true)));
    }

    /** Testable entry point: no {@code System.exit}, streams injected. */
    public static int run(String[] args, PrintWriter out, PrintWriter err) {
        if (args.length == 0 || args[0].equals("-h") || args[0].equals("--help")) {
            out.print(USAGE);
            return args.length == 0 ? 2 : 0;
        }

        return switch (args[0]) {
            case "disasm" -> disasm(args, out, err);
            default -> {
                err.println("unknown command: " + args[0]);
                err.print(USAGE);
                yield 2;
            }
        };
    }

    private static int disasm(String[] args, PrintWriter out, PrintWriter err) {
        boolean showPool = false;
        List<Path> files = new ArrayList<>();
        for (int i = 1; i < args.length; i++) {
            if (args[i].equals("-p")) {
                showPool = true;
            } else {
                files.add(Path.of(args[i]));
            }
        }
        if (files.isEmpty()) {
            err.println("disasm: no class files given");
            return 2;
        }

        int status = 0;
        for (Path file : files) {
            try {
                ClassFile cf = ClassFileReader.read(Files.readAllBytes(file));
                if (ClassFileReader.isNewerThanSupported(cf)) {
                    err.printf("%s: warning: class file version %d is newer than this build knows about%n",
                            file, cf.majorVersion());
                }
                new Disassembler(cf, showPool).print(out);
            } catch (ClassFormatException e) {
                err.printf("%s: %s%n", file, e.getMessage());
                status = 1;
            } catch (IOException e) {
                err.printf("%s: %s%n", file, e.getMessage());
                status = 1;
            }
        }
        return status;
    }

    private Main() {
    }
}
