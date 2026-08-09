package dev.navin.demitasse.runtime;

import java.util.ArrayList;
import java.util.List;

/**
 * A throwable belonging to the program being run, carried on the host stack so
 * that it unwinds interpreter frames for us.
 *
 * <p>Using a host exception to represent a guest one is the pragmatic choice:
 * the interpreter's own recursion for method calls means guest frames are host
 * frames, and a host {@code throw} unwinds both in step. The alternative — an
 * explicit result type threaded through every instruction — buys nothing here
 * except a slower {@code athrow}.
 *
 * <p>{@code instance} is the guest object once one exists. Exceptions the VM
 * raises itself (null dereference, division by zero, a bad array index) start
 * out with only a class name and a message, because building the guest object
 * requires loading its class, and the point of failure is a bad moment to
 * discover the class path is broken.
 */
public final class JavaException extends RuntimeException {

    private final String className;
    private final Instance instance;

    /**
     * The detail message alone. {@link #getMessage()} carries the class name too,
     * because that is what a host-side stack trace should show — but the guest's
     * {@code getMessage()} must return exactly what was passed in, and the two
     * are not the same string.
     */
    private final String detailMessage;

    /**
     * The guest stack trace, innermost first, accumulated as the exception
     * unwinds. It has to be built during unwinding rather than read off the
     * interpreter afterwards: by the time anyone catches this, every frame it
     * passed through has already been popped.
     */
    private final List<String> guestTrace = new ArrayList<>();

    /** A VM-raised exception, described but not yet materialised. */
    public JavaException(String className, String message) {
        super(className.replace('/', '.') + (message == null ? "" : ": " + message), null, false, false);
        this.className = className;
        this.instance = null;
        this.detailMessage = message;
    }

    /** A guest-thrown exception: {@code athrow} already has the object. */
    public JavaException(Instance instance) {
        super(instance.klass().name().replace('/', '.'), null, false, false);
        this.className = instance.klass().name();
        this.instance = instance;
        this.detailMessage = instance.payload() instanceof String s ? s : null;
    }

    /** Records a frame this exception passed through without being caught. */
    public void addFrame(String description) {
        guestTrace.add(description);
    }

    /** The guest stack trace, innermost first. */
    public List<String> guestTrace() {
        return java.util.Collections.unmodifiableList(guestTrace);
    }

    /** The detail message as the guest passed it, without the class name prefix. */
    public String detailMessage() {
        return detailMessage;
    }

    /** Internal name of the thrown class, e.g. {@code java/lang/NullPointerException}. */
    public String className() {
        return className;
    }

    /** The guest object, or null if the VM raised this and never materialised one. */
    public Instance instance() {
        return instance;
    }

    public static JavaException nullPointer(String detail) {
        return new JavaException("java/lang/NullPointerException", detail);
    }

    public static JavaException arithmetic(String detail) {
        return new JavaException("java/lang/ArithmeticException", detail);
    }

    public static JavaException classCast(String from, String to) {
        return new JavaException("java/lang/ClassCastException",
                "class %s cannot be cast to class %s".formatted(from.replace('/', '.'), to.replace('/', '.')));
    }
}
