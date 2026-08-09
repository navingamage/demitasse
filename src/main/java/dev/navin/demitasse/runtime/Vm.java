package dev.navin.demitasse.runtime;

import dev.navin.demitasse.interp.Interpreter;
import dev.navin.demitasse.natives.CoreNatives;
import dev.navin.demitasse.natives.Natives;

import java.io.PrintWriter;
import java.util.HashMap;
import java.util.Map;

/**
 * The machine: a method area, a set of natives, an interpreter, and the two
 * output streams the guest can reach.
 *
 * <p>Not thread safe, and deliberately so — there is one interpreter and one
 * stack. Adding threads to a bytecode interpreter is not hard; adding the
 * memory model they are supposed to observe is, and a half-implemented one is
 * worse than none.
 */
public final class Vm {

    private final ClassPath classPath;
    private final MethodArea methodArea;
    private final Natives natives;
    private final Interpreter interpreter;
    private final PrintWriter out;
    private final PrintWriter err;

    /**
     * The string pool. {@code ldc} of the same literal must yield the same
     * reference (JVMS 5.1), which programs observe with {@code ==} far more
     * often than they should.
     */
    private final Map<String, Instance> internedStrings = new HashMap<>();

    /** One {@code java.lang.Class} instance per loaded class. */
    private final Map<Klass, Instance> classObjects = new HashMap<>();

    public Vm(ClassPath classPath, PrintWriter out, PrintWriter err) {
        this.classPath = classPath;
        this.methodArea = new MethodArea(classPath);
        this.natives = new Natives();
        this.out = out;
        this.err = err;
        this.interpreter = new Interpreter(this);

        CoreNatives.install(natives);
        natives.builtinClasses().forEach(methodArea::registerBuiltin);
        installBuiltinFields();
    }

    /**
     * Materialises the built-in static fields, e.g. {@code System.out}.
     *
     * <p>Eager, unlike {@code <clinit>}: these fields have no initialiser
     * bytecode to run lazily, and a {@code getstatic} of one has to find real
     * storage already allocated. If a class path supplies the real class, that
     * one wins and we leave it alone — a JDK's own {@code System} initialises
     * itself and would not thank us for reaching in.
     */
    private void installBuiltinFields() {
        for (dev.navin.demitasse.natives.BuiltinField declared : natives.builtinFields()) {
            Klass klass = load(declared.owner());
            if (!klass.isBuiltin()) {
                continue;
            }
            Field field = klass.declareStaticField(declared.name(), declared.descriptor());
            klass.setStaticReference(field, declared.initialValue().apply(this));
        }
    }

    /**
     * The guest {@code Class} object for a klass, one per klass.
     *
     * <p>Identity matters here for the same reason it does for interned strings:
     * {@code a.getClass() == b.getClass()} is how programs test for exact type.
     */
    public Instance classObject(Klass klass) {
        return classObjects.computeIfAbsent(klass, k -> {
            Instance instance = load("java/lang/Class").newInstance();
            instance.payload(k);
            return instance;
        });
    }

    public MethodArea methodArea() {
        return methodArea;
    }

    public Natives natives() {
        return natives;
    }

    public Interpreter interpreter() {
        return interpreter;
    }

    public ClassPath classPath() {
        return classPath;
    }

    public PrintWriter out() {
        return out;
    }

    public PrintWriter err() {
        return err;
    }

    public Klass load(String internalName) {
        return methodArea.load(internalName);
    }

    /**
     * Runs {@code <clinit>} if it has not run yet (JVMS 5.5).
     *
     * <p>The IN_PROGRESS state is what makes mutually recursive initialisers
     * terminate: a class whose {@code <clinit>} reaches back into itself must
     * observe the half-initialised statics, not deadlock and not re-run.
     */
    public void ensureInitialised(Klass klass) {
        switch (klass.initState()) {
            case INITIALISED, IN_PROGRESS -> {
                return;
            }
            case FAILED -> throw new JavaException("java/lang/NoClassDefFoundError",
                    "could not initialise " + klass.name());
            case UNINITIALISED -> { }
        }

        klass.initState(Klass.InitState.IN_PROGRESS);
        try {
            if (klass.superKlass() != null) {
                ensureInitialised(klass.superKlass());
            }
            klass.declaredMethod("<clinit>", "()V")
                    .filter(Method::hasCode)
                    .ifPresent(interpreter::callStatic);
            klass.initState(Klass.InitState.INITIALISED);
        } catch (RuntimeException e) {
            klass.initState(Klass.InitState.FAILED);
            throw e;
        }
    }

    // ------------------------------------------------------------- strings

    /** The interned guest {@code String} for a host string. */
    public Instance internString(String value) {
        return internedStrings.computeIfAbsent(value, this::newStringUninterned);
    }

    /** A fresh guest {@code String}, not interned — what {@code new String(...)} makes. */
    public Instance newStringUninterned(String value) {
        Instance instance = load("java/lang/String").newInstance();
        instance.payload(value);
        return instance;
    }

    /** The host string behind a guest {@code String}, or null for a null reference. */
    public String stringValue(Object ref) {
        if (ref == null) {
            return null;
        }
        if (ref instanceof Instance instance && instance.payload() instanceof String s) {
            return s;
        }
        throw new VmError("not a String: " + ref);
    }

    /** Renders any guest value the way {@code String.valueOf} would, without calling guest code. */
    public String describe(Object ref) {
        if (ref == null) {
            return "null";
        }
        if (ref instanceof Instance instance && instance.payload() instanceof String s) {
            return s;
        }
        return String.valueOf(ref);
    }

    // ---------------------------------------------------------- exceptions

    /**
     * Gives a VM-raised exception a guest object, so a handler can catch it and
     * call {@code getMessage()} on it.
     *
     * <p>Deferred until someone actually catches: raising a
     * {@code NullPointerException} should not require loading its class, because
     * the most common reason to be raising one at all is that something is
     * already badly wrong.
     */
    public Instance materialise(JavaException e) {
        if (e.instance() != null) {
            return e.instance();
        }
        Klass klass = load(e.className());
        Instance instance = klass.newInstance();
        klass.findField("message", "Ljava/lang/String;")
                .ifPresent(f -> instance.setReference(f, internString(e.detailMessage())));
        if (instance.payload() == null && e.detailMessage() != null) {
            instance.payload(e.detailMessage());
        }
        return instance;
    }
}
