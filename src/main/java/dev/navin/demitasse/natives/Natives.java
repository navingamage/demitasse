package dev.navin.demitasse.natives;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;

/**
 * The registry of host-implemented methods and the built-in classes that own
 * them.
 *
 * <p>Keys are {@code owner.name:descriptor}, the same triple a {@code Methodref}
 * resolves to, so a lookup needs no special casing at the call site: the
 * interpreter asks whether the resolved method has a native body, and it either
 * does or it doesn't.
 */
public final class Natives {

    private final Map<String, NativeMethod> methods = new LinkedHashMap<>();
    private final Map<String, String> builtinClasses = new LinkedHashMap<>();
    private final List<BuiltinField> builtinFields = new ArrayList<>();

    /**
     * Declares a class that exists even with no class file on the class path.
     *
     * @param superName the supertype's internal name, or null for {@code java/lang/Object}
     */
    public Natives declareClass(String internalName, String superName) {
        builtinClasses.put(internalName, superName);
        return this;
    }

    public Natives bind(String owner, String name, String descriptor, NativeMethod body) {
        methods.put(key(owner, name, descriptor), body);
        return this;
    }

    /** Declares a static field on a built-in class, e.g. {@code System.out}. */
    public Natives declareStaticField(String owner, String name, String descriptor,
                                      Function<dev.navin.demitasse.runtime.Vm, Object> initialValue) {
        builtinFields.add(new BuiltinField(owner, name, descriptor, initialValue));
        return this;
    }

    public List<BuiltinField> builtinFields() {
        return java.util.Collections.unmodifiableList(builtinFields);
    }

    public Optional<NativeMethod> find(String owner, String name, String descriptor) {
        return Optional.ofNullable(methods.get(key(owner, name, descriptor)));
    }

    public Map<String, String> builtinClasses() {
        return java.util.Collections.unmodifiableMap(builtinClasses);
    }

    /** Every bound method, for diagnostics and for {@code demitasse natives}. */
    public java.util.Set<String> boundMethods() {
        return java.util.Collections.unmodifiableSet(methods.keySet());
    }

    private static String key(String owner, String name, String descriptor) {
        return owner + "." + name + ":" + descriptor;
    }
}
