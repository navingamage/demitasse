package dev.navin.demitasse.runtime;

/**
 * An ordinary object: a class pointer and a flat slot array laid out by
 * {@link Klass}, using the same primitive/reference split as {@link Frame}.
 *
 * <p>{@code payload} is how a built-in class carries host state. A guest
 * {@code java.lang.String} is an {@code Instance} of the built-in
 * {@code java/lang/String} klass whose payload is a real host {@code String}.
 * That keeps built-ins indistinguishable from ordinary objects to
 * {@code checkcast}, {@code instanceof} and the invoke instructions, while
 * letting the natives do the actual work — which is exactly the deal a real JVM
 * strikes with its intrinsics.
 */
public final class Instance {

    private final Klass klass;
    private final long[] prims;
    private final Object[] refs;
    private Object payload;

    Instance(Klass klass, int slots) {
        this.klass = klass;
        this.prims = new long[slots];
        this.refs = new Object[slots];
    }

    public Klass klass() {
        return klass;
    }

    public Object payload() {
        return payload;
    }

    public void payload(Object payload) {
        this.payload = payload;
    }

    /** The payload, checked — a native that expects a String should say so loudly. */
    public <T> T payload(Class<T> type) {
        if (!type.isInstance(payload)) {
            throw new VmError("%s carries a %s payload, expected %s".formatted(
                    klass.name(), payload == null ? "null" : payload.getClass().getName(), type.getName()));
        }
        return type.cast(payload);
    }

    private void check(Field field) {
        if (field.isStatic()) {
            throw new VmError("static field accessed on an instance: " + field);
        }
        if (field.slot() < 0 || field.slot() >= prims.length) {
            throw new VmError("field %s has slot %d, outside %s's %d slot(s)"
                    .formatted(field, field.slot(), klass.name(), prims.length));
        }
    }

    public long getPrimitive(Field field) {
        check(field);
        return prims[field.slot()];
    }

    public void setPrimitive(Field field, long value) {
        check(field);
        prims[field.slot()] = value;
    }

    public Object getReference(Field field) {
        check(field);
        return refs[field.slot()];
    }

    public void setReference(Field field, Object value) {
        check(field);
        refs[field.slot()] = value;
    }

    @Override
    public String toString() {
        if (payload != null) {
            return klass.name() + "(" + payload + ")";
        }
        // Deliberately not the guest's toString(): this is for VM diagnostics, and
        // calling back into interpreted code from a debug print is how debuggers
        // acquire their own stack overflows.
        return klass.name() + "@" + Integer.toHexString(System.identityHashCode(this));
    }
}
