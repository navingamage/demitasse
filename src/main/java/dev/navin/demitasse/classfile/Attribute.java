package dev.navin.demitasse.classfile;

import java.util.List;

/**
 * An {@code attribute_info} (JVMS 4.7).
 *
 * <p>Only the attributes the interpreter or the disassembler actually consume
 * get a dedicated shape. Everything else — {@code StackMapTable},
 * annotations, {@code BootstrapMethods} — is kept as {@link Raw} with its bytes
 * intact. The spec requires an implementation to silently skip attributes it
 * does not recognise, and keeping the payload means a later commit can parse
 * one without touching the reader.
 */
public sealed interface Attribute {

    String name();

    /** An attribute we do not interpret; payload preserved verbatim. */
    record Raw(String name, byte[] data) implements Attribute {
    }

    /** {@code Code} (JVMS 4.7.3): the actual bytecode plus its frame sizes. */
    record Code(int maxStack,
                int maxLocals,
                byte[] code,
                List<ExceptionEntry> exceptionTable,
                List<Attribute> attributes) implements Attribute {

        @Override
        public String name() {
            return "Code";
        }

        /** One row of the exception table; {@code catchType == 0} means "any" (i.e. finally). */
        public record ExceptionEntry(int startPc, int endPc, int handlerPc, int catchType) {
            public boolean isCatchAll() {
                return catchType == 0;
            }

            /** Handler range is half-open: {@code [startPc, endPc)} (JVMS 4.7.3). */
            public boolean covers(int pc) {
                return pc >= startPc && pc < endPc;
            }
        }

        public java.util.Optional<LineNumberTable> lineNumbers() {
            return attributes.stream()
                    .filter(LineNumberTable.class::isInstance)
                    .map(LineNumberTable.class::cast)
                    .findFirst();
        }
    }

    /** {@code ConstantValue} (JVMS 4.7.2) on a static final field. */
    record ConstantValue(int constantValueIndex) implements Attribute {
        @Override public String name() { return "ConstantValue"; }
    }

    /** {@code Exceptions} (JVMS 4.7.5): the {@code throws} clause. */
    record Exceptions(List<Integer> exceptionIndexTable) implements Attribute {
        @Override public String name() { return "Exceptions"; }
    }

    /** {@code SourceFile} (JVMS 4.7.10). */
    record SourceFile(int sourceFileIndex) implements Attribute {
        @Override public String name() { return "SourceFile"; }
    }

    /** {@code LineNumberTable} (JVMS 4.7.12) — what turns a pc into a stack trace line. */
    record LineNumberTable(List<Entry> entries) implements Attribute {
        @Override public String name() { return "LineNumberTable"; }

        public record Entry(int startPc, int lineNumber) {
        }

        /**
         * The line for {@code pc}: the entry with the greatest {@code startPc}
         * not past it. The table is not required to be sorted, so this scans.
         */
        public int lineFor(int pc) {
            int bestPc = -1;
            int line = -1;
            for (Entry e : entries) {
                if (e.startPc() <= pc && e.startPc() > bestPc) {
                    bestPc = e.startPc();
                    line = e.lineNumber();
                }
            }
            return line;
        }
    }

    /**
     * {@code BootstrapMethods} (JVMS 4.7.23): the table {@code invokedynamic}
     * indexes into. Without it an {@code InvokeDynamic} constant is only half a
     * reference — it names the call site but not what builds it.
     */
    record BootstrapMethods(List<Entry> entries) implements Attribute {
        @Override public String name() { return "BootstrapMethods"; }

        /** One bootstrap: the method handle to call, and its constant arguments. */
        public record Entry(int methodHandleIndex, List<Integer> argumentIndexes) {
        }
    }

    /** {@code Signature} (JVMS 4.7.9): the generic type, erased out of the descriptor. */
    record Signature(int signatureIndex) implements Attribute {
        @Override public String name() { return "Signature"; }
    }
}
