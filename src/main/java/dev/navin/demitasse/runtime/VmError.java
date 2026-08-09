package dev.navin.demitasse.runtime;

/**
 * Something went wrong inside the machine itself — a malformed frame, an
 * unlinkable class, an instruction we have not implemented.
 *
 * <p>Distinct from {@link JavaException}, which is a throwable belonging to the
 * <em>program being run</em> and can be caught by its own handlers. A
 * {@code VmError} is never catchable by the guest: it means the interpreter is
 * in a state the guest could not have produced through legal bytecode.
 */
public class VmError extends RuntimeException {

    public VmError(String message) {
        super(message);
    }

    public VmError(String message, Throwable cause) {
        super(message, cause);
    }
}
