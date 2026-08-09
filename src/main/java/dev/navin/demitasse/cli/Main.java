package dev.navin.demitasse.cli;

import dev.navin.demitasse.classfile.ClassFile;
import dev.navin.demitasse.classfile.ClassFileReader;
import dev.navin.demitasse.classfile.ClassFormatException;
import dev.navin.demitasse.disasm.Disassembler;
import dev.navin.demitasse.runtime.ClassPath;
import dev.navin.demitasse.runtime.VmError;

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
              demitasse disasm [-p] <file.class>...        disassemble, like javap -c
                  -p    also dump the constant pool

              demitasse run [-cp <path>] <class> [args...]  interpret a program
                  -cp   class path: directories and jars, separated by '%s'
                        (defaults to the current directory)

            exit status: 0 on success, 1 on a failure in the program or its
            class files, 2 on bad usage
            """.formatted(java.io.File.pathSeparator);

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
            case "run" -> runProgram(args, out, err);
            default -> {
                err.println("unknown command: " + args[0]);
                err.print(USAGE);
                yield 2;
            }
        };
    }

    private static int runProgram(String[] args, PrintWriter out, PrintWriter err) {
        String classPathSpec = ".";
        int i = 1;
        while (i < args.length && args[i].startsWith("-")) {
            if (args[i].equals("-cp") || args[i].equals("-classpath")) {
                if (i + 1 >= args.length) {
                    err.println("run: " + args[i] + " needs an argument");
                    return 2;
                }
                classPathSpec = args[++i];
                i++;
            } else {
                err.println("run: unknown option " + args[i]);
                return 2;
            }
        }
        if (i >= args.length) {
            err.println("run: no main class given");
            return 2;
        }

        String mainClass = args[i++];
        List<String> programArgs = List.of(args).subList(i, args.length);

        try (ClassPath classPath = ClassPath.parse(classPathSpec)) {
            return new Launcher(classPath, out, err).run(mainClass, programArgs);
        } catch (IOException e) {
            err.println("run: " + e.getMessage());
            return 1;
        } catch (VmError e) {
            // The machine gave up, which is our bug, not the program's. Say so
            // plainly rather than dressing it up as a program failure.
            err.println("demitasse: internal error: " + e.getMessage());
            return 1;
        }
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
