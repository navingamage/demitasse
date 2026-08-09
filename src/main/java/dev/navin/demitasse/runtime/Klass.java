package dev.navin.demitasse.runtime;

import dev.navin.demitasse.classfile.AccessFlags;
import dev.navin.demitasse.classfile.ClassFile;
import dev.navin.demitasse.classfile.MemberInfo;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * A loaded and linked class.
 *
 * <p>Linking assigns every instance field a slot, continuing the superclass's
 * numbering, and allocates storage for the statics. Initialisation — running
 * {@code <clinit>} — is separate and lazy, because the JVM specifies precisely
 * when it happens (JVMS 5.5) and doing it eagerly changes observable behaviour.
 */
public final class Klass {

    /** JVMS 5.5: a class is initialised at most once, and re-entrantly from its own clinit. */
    public enum InitState { UNINITIALISED, IN_PROGRESS, INITIALISED, FAILED }

    private final String name;
    private final ClassFile classFile;
    private final Klass superKlass;
    private final List<Klass> interfaces;
    private final boolean builtin;

    private final Map<String, Method> methods = new LinkedHashMap<>();
    private final Map<String, Field> instanceFields = new LinkedHashMap<>();
    private final Map<String, Field> staticFields = new LinkedHashMap<>();

    private final int instanceSlots;

    /**
     * Static storage. Not final because a built-in class declares its fields as
     * the natives ask for them rather than from a class file, and a class file
     * class simply never grows past its initial size.
     */
    private long[] staticPrims;
    private Object[] staticRefs;
    private int nextStaticSlot;

    private InitState initState = InitState.UNINITIALISED;

    /**
     * Per-class cache of resolved constant pool entries, keyed by index.
     *
     * <p>Resolution is specified to happen once and to be visible thereafter
     * (JVMS 5.4.3), so caching is not merely an optimisation: a field reference
     * that resolved successfully must keep resolving successfully even if the
     * class path changes underneath us. It also turns a getfield in a loop from
     * a string-keyed lookup into a map hit, which is the cheap half of what a
     * real JVM's constant pool cache does.
     */
    private final Map<Integer, Object> resolved = new java.util.HashMap<>();

    Klass(String name, ClassFile classFile, Klass superKlass, List<Klass> interfaces, boolean builtin) {
        this.name = name;
        this.classFile = classFile;
        this.superKlass = superKlass;
        this.interfaces = List.copyOf(interfaces);
        this.builtin = builtin;

        int nextInstanceSlot = superKlass == null ? 0 : superKlass.instanceSlots;
        int nextStaticSlot = 0;

        if (classFile != null) {
            for (MemberInfo f : classFile.fields()) {
                if (f.isStatic()) {
                    staticFields.put(f.key(), new Field(this, f, nextStaticSlot));
                    nextStaticSlot += slotsFor(f);
                } else {
                    instanceFields.put(f.key(), new Field(this, f, nextInstanceSlot));
                    nextInstanceSlot += slotsFor(f);
                }
            }
            for (MemberInfo m : classFile.methods()) {
                methods.put(m.key(), new Method(this, m));
            }
        }

        this.instanceSlots = nextInstanceSlot;
        this.nextStaticSlot = nextStaticSlot;
        this.staticPrims = new long[nextStaticSlot];
        this.staticRefs = new Object[nextStaticSlot];
    }

    /**
     * Declares a method that only the natives implement.
     *
     * <p>A built-in class has no class file, so a {@code Methodref} naming one
     * has nothing to resolve against. Synthesising the declaration from the
     * reference itself is sound because the descriptor at the call site is
     * exactly what the native was bound under — and if no native was bound, the
     * call fails at invocation with {@code AbstractMethodError}, which is the
     * same thing a real JVM reports for a native without an implementation.
     */
    public Method declareNative(String methodName, String descriptor, boolean isStatic) {
        if (!builtin) {
            throw new VmError("cannot synthesise " + methodName + " on non-built-in " + name);
        }
        int flags = AccessFlags.PUBLIC | AccessFlags.NATIVE | (isStatic ? AccessFlags.STATIC : 0);
        return methods.computeIfAbsent(methodName + ":" + descriptor,
                key -> new Method(this, new MemberInfo(flags, methodName, descriptor, List.of())));
    }

    /** Declares a static field on a built-in class, allocating storage for it. */
    public Field declareStaticField(String fieldName, String descriptor) {
        if (!builtin) {
            throw new VmError("cannot synthesise field " + fieldName + " on non-built-in " + name);
        }
        return staticFields.computeIfAbsent(fieldName + ":" + descriptor, key -> {
            MemberInfo info = new MemberInfo(
                    AccessFlags.PUBLIC | AccessFlags.STATIC | AccessFlags.FINAL, fieldName, descriptor, List.of());
            Field field = new Field(this, info, nextStaticSlot);
            nextStaticSlot += slotsFor(info);
            if (nextStaticSlot > staticPrims.length) {
                staticPrims = java.util.Arrays.copyOf(staticPrims, nextStaticSlot);
                staticRefs = java.util.Arrays.copyOf(staticRefs, nextStaticSlot);
            }
            return field;
        });
    }

    /**
     * A class with no class file behind it, implemented entirely by natives.
     * {@code java/lang/Object} and {@code java/lang/String} arrive this way when
     * no real JDK class path is configured.
     */
    static Klass builtin(String name, Klass superKlass) {
        return new Klass(name, null, superKlass, List.of(), true);
    }

    private static int slotsFor(MemberInfo field) {
        char kind = field.descriptor().charAt(0);
        return kind == 'J' || kind == 'D' ? 2 : 1;
    }

    public String name() {
        return name;
    }

    /** Null for built-ins, which have no class file. */
    public ClassFile classFile() {
        return classFile;
    }

    public boolean isBuiltin() {
        return builtin;
    }

    public Klass superKlass() {
        return superKlass;
    }

    public List<Klass> interfaces() {
        return interfaces;
    }

    public boolean isInterface() {
        return classFile != null && classFile.isInterface();
    }

    public InitState initState() {
        return initState;
    }

    void initState(InitState state) {
        this.initState = state;
    }

    /** Reads a cached resolution for a constant pool index, if there is one. */
    @SuppressWarnings("unchecked")
    public <T> Optional<T> cachedResolution(int index, Class<T> type) {
        Object value = resolved.get(index);
        return type.isInstance(value) ? Optional.of((T) value) : Optional.empty();
    }

    public void cacheResolution(int index, Object value) {
        resolved.put(index, value);
    }

    /** Methods declared directly by this class, not inherited. */
    public Map<String, Method> declaredMethods() {
        return java.util.Collections.unmodifiableMap(methods);
    }

    public Optional<Method> declaredMethod(String name, String descriptor) {
        return Optional.ofNullable(methods.get(name + ":" + descriptor));
    }

    /**
     * Method resolution: this class, then superclasses, then superinterfaces
     * (JVMS 5.4.3.3). The interface search is last and breadth-first, because a
     * concrete inherited method always beats a default method.
     */
    public Optional<Method> findMethod(String name, String descriptor) {
        for (Klass k = this; k != null; k = k.superKlass) {
            Method m = k.methods.get(name + ":" + descriptor);
            if (m != null) {
                return Optional.of(m);
            }
        }
        return findInterfaceMethod(name, descriptor);
    }

    private Optional<Method> findInterfaceMethod(String name, String descriptor) {
        List<Klass> queue = new ArrayList<>();
        for (Klass k = this; k != null; k = k.superKlass) {
            queue.addAll(k.interfaces);
        }
        for (int i = 0; i < queue.size(); i++) {
            Klass itf = queue.get(i);
            Method m = itf.methods.get(name + ":" + descriptor);
            if (m != null && !m.isAbstract()) {
                return Optional.of(m);
            }
            queue.addAll(itf.interfaces);
        }
        return Optional.empty();
    }

    /** Field resolution: this class, then superinterfaces, then superclasses (JVMS 5.4.3.2). */
    public Optional<Field> findField(String name, String descriptor) {
        String key = name + ":" + descriptor;
        for (Klass k = this; k != null; k = k.superKlass) {
            Field f = k.instanceFields.get(key);
            if (f != null) {
                return Optional.of(f);
            }
            f = k.staticFields.get(key);
            if (f != null) {
                return Optional.of(f);
            }
            for (Klass itf : k.interfaces) {
                Optional<Field> inherited = itf.findField(name, descriptor);
                if (inherited.isPresent()) {
                    return inherited;
                }
            }
        }
        return Optional.empty();
    }

    /** True if an instance of this class is assignable to {@code target}. */
    public boolean isSubclassOf(Klass target) {
        for (Klass k = this; k != null; k = k.superKlass) {
            if (k == target) {
                return true;
            }
            if (k.implementsInterface(target)) {
                return true;
            }
        }
        return false;
    }

    private boolean implementsInterface(Klass target) {
        for (Klass itf : interfaces) {
            if (itf == target || itf.implementsInterface(target)) {
                return true;
            }
        }
        return false;
    }

    public Instance newInstance() {
        if (isInterface()) {
            throw new VmError("cannot instantiate interface " + name);
        }
        return new Instance(this, instanceSlots);
    }

    // -------------------------------------------------------- static storage

    private void checkStatic(Field field) {
        if (!field.isStatic()) {
            throw new VmError("instance field read as static: " + field);
        }
        if (field.owner() != this) {
            throw new VmError("field %s does not belong to %s".formatted(field, name));
        }
    }

    public long getStaticPrimitive(Field field) {
        checkStatic(field);
        return staticPrims[field.slot()];
    }

    public void setStaticPrimitive(Field field, long value) {
        checkStatic(field);
        staticPrims[field.slot()] = value;
    }

    public Object getStaticReference(Field field) {
        checkStatic(field);
        return staticRefs[field.slot()];
    }

    public void setStaticReference(Field field, Object value) {
        checkStatic(field);
        staticRefs[field.slot()] = value;
    }

    @Override
    public String toString() {
        return name;
    }
}
