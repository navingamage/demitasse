package dev.navin.demitasse.cli;

import dev.navin.demitasse.runtime.ArrayRef;
import dev.navin.demitasse.runtime.ClassPath;
import dev.navin.demitasse.runtime.Instance;
import dev.navin.demitasse.runtime.JavaException;
import dev.navin.demitasse.runtime.Klass;
import dev.navin.demitasse.runtime.Method;
import dev.navin.demitasse.runtime.Vm;

import java.io.PrintWriter;
import java.util.List;

/**
 * Starts a program the way {@code java} does: load the main class, initialise
 * it, build the {@code String[]}, call {@code main}.
 */
public final class Launcher {

    private final Vm vm;

    public Launcher(ClassPath classPath, PrintWriter out, PrintWriter err) {
        this.vm = new Vm(classPath, out, err);
    }

    public Vm vm() {
        return vm;
    }

    /**
     * Runs {@code mainClass.main(args)}.
     *
     * @return 0 on a normal return, 1 if the program terminated with an exception
     */
    public int run(String mainClass, List<String> args) {
        String internalName = mainClass.replace('.', '/');
        try {
            Klass klass = vm.load(internalName);
            Method main = klass.findMethod("main", "([Ljava/lang/String;)V")
                    .orElseThrow(() -> new JavaException("java/lang/NoSuchMethodError",
                            internalName + ".main([Ljava/lang/String;)V"));
            if (!main.isStatic()) {
                throw new JavaException("java/lang/NoSuchMethodError",
                        "main in " + internalName + " is not static");
            }

            vm.ensureInitialised(klass);
            vm.interpreter().call(main, null, (Object) argumentArray(args));
            vm.out().flush();
            return 0;
        } catch (JavaException e) {
            reportUncaught(e);
            return 1;
        }
    }

    /** The {@code String[]} handed to {@code main}, with guest strings inside it. */
    private ArrayRef argumentArray(List<String> args) {
        Object[] backing = new Object[args.size()];
        for (int i = 0; i < args.size(); i++) {
            backing[i] = vm.internString(args.get(i));
        }
        return ArrayRef.adopt("[Ljava/lang/String;", backing);
    }

    /**
     * Prints what the default uncaught handler would: the exception, its message,
     * and the guest stack. The guest trace is captured before unwinding finishes,
     * which is the only reason there is anything left to print.
     */
    private void reportUncaught(JavaException e) {
        vm.out().flush();
        PrintWriter err = vm.err();
        err.println("Exception in thread \"main\" " + describe(e));
        err.print(dev.navin.demitasse.interp.Interpreter.formatStackTrace(e));
        err.flush();
    }

    private String describe(JavaException e) {
        String name = e.className().replace('/', '.');
        Instance instance = e.instance();
        if (instance != null && instance.payload() != null) {
            return name + ": " + instance.payload();
        }
        String message = e.detailMessage();
        return message == null ? name : name + ": " + message;
    }
}
