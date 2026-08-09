package dev.navin.demitasse.classfile;

/**
 * Thrown when a class file is structurally invalid. The real JVM would raise
 * {@code java.lang.ClassFormatError} here; we keep it a checked-free runtime
 * exception so the reader stays readable, but every throw site carries the
 * byte offset that failed.
 */
public class ClassFormatException extends RuntimeException {

    public ClassFormatException(String message) {
        super(message);
    }

    public ClassFormatException(String message, Throwable cause) {
        super(message, cause);
    }

    static ClassFormatException at(int offset, String message) {
        return new ClassFormatException("at byte 0x%04x: %s".formatted(offset, message));
    }
}
