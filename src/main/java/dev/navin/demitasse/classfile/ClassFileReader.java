package dev.navin.demitasse.classfile;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Turns {@code .class} bytes into a {@link ClassFile}.
 *
 * <p>Single pass, no reflection, no dependencies. Structure only: this checks
 * that the file parses, not that the bytecode verifies. Verification is a
 * separate problem and the interpreter is written to survive without it.
 */
public final class ClassFileReader {

    /** Java SE 21. Newer files usually still parse; we warn rather than refuse. */
    private static final int MAX_KNOWN_MAJOR = 65;

    private final ByteReader r;

    private ClassFileReader(byte[] bytes) {
        this.r = new ByteReader(bytes);
    }

    public static ClassFile read(byte[] bytes) {
        return new ClassFileReader(bytes).parse();
    }

    public static ClassFile read(Path path) throws IOException {
        return read(Files.readAllBytes(path));
    }

    public static ClassFile read(InputStream in) throws IOException {
        return read(in.readAllBytes());
    }

    private ClassFile parse() {
        long magic = r.u4();
        if (magic != ClassFile.MAGIC) {
            throw new ClassFormatException(
                    "not a class file: magic is 0x%08X, expected 0xCAFEBABE".formatted(magic));
        }

        int minor = r.u2();
        int major = r.u2();
        if (major < 45) {
            throw new ClassFormatException("implausible class file major version " + major);
        }

        ConstantPool pool = ConstantPool.read(r);

        int accessFlags = r.u2();
        String thisClass = pool.className(r.u2());

        // Only java/lang/Object may have super_class == 0 (JVMS 4.1).
        int superIndex = r.u2();
        String superClass = superIndex == 0 ? null : pool.className(superIndex);

        int interfaceCount = r.u2();
        List<String> interfaces = new ArrayList<>(interfaceCount);
        for (int i = 0; i < interfaceCount; i++) {
            interfaces.add(pool.className(r.u2()));
        }

        List<MemberInfo> fields = readMembers(pool);
        List<MemberInfo> methods = readMembers(pool);
        List<Attribute> attributes = readAttributes(pool);

        if (r.hasRemaining()) {
            throw ClassFormatException.at(r.position(),
                    "%d trailing byte(s) after the class file".formatted(r.remaining()));
        }

        return new ClassFile(minor, major, pool, accessFlags, thisClass, superClass,
                List.copyOf(interfaces), fields, methods, attributes);
    }

    /** True if this file is newer than the format revision we were written against. */
    public static boolean isNewerThanSupported(ClassFile cf) {
        return cf.majorVersion() > MAX_KNOWN_MAJOR;
    }

    private List<MemberInfo> readMembers(ConstantPool pool) {
        int count = r.u2();
        List<MemberInfo> out = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            int flags = r.u2();
            String name = pool.utf8(r.u2());
            String descriptor = pool.utf8(r.u2());
            out.add(new MemberInfo(flags, name, descriptor, readAttributes(pool)));
        }
        return List.copyOf(out);
    }

    private List<Attribute> readAttributes(ConstantPool pool) {
        int count = r.u2();
        List<Attribute> out = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            out.add(readAttribute(pool));
        }
        return List.copyOf(out);
    }

    private Attribute readAttribute(ConstantPool pool) {
        String name = pool.utf8(r.u2());
        long length = r.u4();
        if (length > r.remaining()) {
            throw ClassFormatException.at(r.position(),
                    "attribute %s claims %d bytes, only %d remain".formatted(name, length, r.remaining()));
        }
        int end = r.position() + (int) length;

        Attribute attr = switch (name) {
            case "Code" -> readCode(pool);
            case "ConstantValue" -> new Attribute.ConstantValue(r.u2());
            case "Exceptions" -> readExceptions();
            case "SourceFile" -> new Attribute.SourceFile(r.u2());
            case "LineNumberTable" -> readLineNumberTable();
            case "Signature" -> new Attribute.Signature(r.u2());
            case "BootstrapMethods" -> readBootstrapMethods();
            default -> new Attribute.Raw(name, r.bytes((int) length));
        };

        // Trust the declared length over our parser: an attribute we half-understand
        // must not desynchronise everything that follows it.
        if (r.position() != end) {
            r.position(end);
        }
        return attr;
    }

    private Attribute.Code readCode(ConstantPool pool) {
        int maxStack = r.u2();
        int maxLocals = r.u2();
        long codeLength = r.u4();
        if (codeLength == 0 || codeLength >= 65536) {
            // JVMS 4.7.3 requires 0 < code_length < 65536.
            throw ClassFormatException.at(r.position(), "illegal code_length " + codeLength);
        }
        byte[] code = r.bytes((int) codeLength);

        int exceptionCount = r.u2();
        List<Attribute.Code.ExceptionEntry> table = new ArrayList<>(exceptionCount);
        for (int i = 0; i < exceptionCount; i++) {
            table.add(new Attribute.Code.ExceptionEntry(r.u2(), r.u2(), r.u2(), r.u2()));
        }

        return new Attribute.Code(maxStack, maxLocals, code, List.copyOf(table), readAttributes(pool));
    }

    private Attribute.Exceptions readExceptions() {
        int count = r.u2();
        List<Integer> indices = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            indices.add(r.u2());
        }
        return new Attribute.Exceptions(List.copyOf(indices));
    }

    private Attribute.BootstrapMethods readBootstrapMethods() {
        int count = r.u2();
        List<Attribute.BootstrapMethods.Entry> entries = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            int handleIndex = r.u2();
            int argumentCount = r.u2();
            List<Integer> arguments = new ArrayList<>(argumentCount);
            for (int j = 0; j < argumentCount; j++) {
                arguments.add(r.u2());
            }
            entries.add(new Attribute.BootstrapMethods.Entry(handleIndex, List.copyOf(arguments)));
        }
        return new Attribute.BootstrapMethods(List.copyOf(entries));
    }

    private Attribute.LineNumberTable readLineNumberTable() {
        int count = r.u2();
        List<Attribute.LineNumberTable.Entry> entries = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            entries.add(new Attribute.LineNumberTable.Entry(r.u2(), r.u2()));
        }
        return new Attribute.LineNumberTable(List.copyOf(entries));
    }
}
