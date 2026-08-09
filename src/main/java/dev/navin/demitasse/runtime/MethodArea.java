package dev.navin.demitasse.runtime;

import dev.navin.demitasse.classfile.ClassFile;
import dev.navin.demitasse.classfile.ClassFileReader;
import dev.navin.demitasse.classfile.ClassFormatException;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Loads and links classes, and remembers them.
 *
 * <p>Loading is recursive — a class cannot be linked before its superclass,
 * because field slots continue the superclass's numbering — so the in-progress
 * set is not defensive programming: a class whose supertype chain loops would
 * otherwise recurse until the host stack gives out, and the resulting
 * {@code StackOverflowError} tells you nothing about which class was at fault.
 *
 * <p>A class not found on the class path may still be satisfied by a built-in,
 * which is how a program can call {@code System.out.println} without a JDK's
 * {@code java.base} being mounted.
 */
public final class MethodArea {

    private final ClassPath classPath;
    private final Map<String, Klass> loaded = new LinkedHashMap<>();
    private final Map<String, String> builtins = new LinkedHashMap<>();
    private final Set<String> loading = new LinkedHashSet<>();

    public MethodArea(ClassPath classPath) {
        this.classPath = classPath;
    }

    /**
     * Declares that {@code name} can be satisfied without a class file, with
     * {@code superName} as its supertype (null only for {@code java/lang/Object}).
     * The class path still wins: a real JDK on the class path should be used.
     */
    public void registerBuiltin(String name, String superName) {
        builtins.put(name, superName);
    }

    public Optional<Klass> ifLoaded(String internalName) {
        return Optional.ofNullable(loaded.get(internalName));
    }

    public Set<String> loadedNames() {
        return java.util.Collections.unmodifiableSet(loaded.keySet());
    }

    /** Loads and links a class, or throws {@link JavaException} if it cannot be found. */
    public Klass load(String internalName) {
        Klass existing = loaded.get(internalName);
        if (existing != null) {
            return existing;
        }
        if (internalName.startsWith("[")) {
            // Array classes have no class file; they are synthesised on demand and
            // inherit from Object, which is what makes arr.getClass() work at all.
            return defineArrayKlass(internalName);
        }
        if (!loading.add(internalName)) {
            throw new JavaException("java/lang/ClassCircularityError",
                    String.join(" -> ", loading) + " -> " + internalName);
        }
        try {
            return define(internalName);
        } finally {
            loading.remove(internalName);
        }
    }

    private Klass define(String internalName) {
        Optional<byte[]> bytes = classPath.find(internalName);
        if (bytes.isEmpty()) {
            if (builtins.containsKey(internalName)) {
                return defineBuiltin(internalName);
            }
            throw new JavaException("java/lang/NoClassDefFoundError", internalName);
        }

        ClassFile cf;
        try {
            cf = ClassFileReader.read(bytes.get());
        } catch (ClassFormatException e) {
            throw new JavaException("java/lang/ClassFormatError", internalName + ": " + e.getMessage());
        }
        if (!cf.thisClass().equals(internalName)) {
            throw new JavaException("java/lang/NoClassDefFoundError",
                    "%s (wrong name: %s)".formatted(internalName, cf.thisClass()));
        }

        Klass superKlass = cf.hasSuperClass() ? load(cf.superClass()) : null;
        List<Klass> interfaces = new ArrayList<>(cf.interfaces().size());
        for (String itf : cf.interfaces()) {
            interfaces.add(load(itf));
        }

        Klass klass = new Klass(internalName, cf, superKlass, interfaces, false);
        loaded.put(internalName, klass);
        return klass;
    }

    private Klass defineBuiltin(String internalName) {
        String superName = builtins.get(internalName);
        Klass superKlass = superName == null ? null : load(superName);
        Klass klass = Klass.builtin(internalName, superKlass);
        loaded.put(internalName, klass);
        return klass;
    }

    private Klass defineArrayKlass(String descriptor) {
        Klass object = load("java/lang/Object");
        Klass klass = Klass.builtin(descriptor, object);
        loaded.put(descriptor, klass);
        return klass;
    }
}
