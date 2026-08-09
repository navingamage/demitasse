package dev.navin.demitasse.classfile;

import java.util.List;
import java.util.Optional;

/**
 * A parsed class file (JVMS 4.1), one step above the raw bytes: indices into
 * the constant pool that name things are already resolved to strings, indices
 * that reference bytecode are not.
 */
public record ClassFile(int minorVersion,
                        int majorVersion,
                        ConstantPool constantPool,
                        int accessFlags,
                        String thisClass,
                        String superClass,
                        List<String> interfaces,
                        List<MemberInfo> fields,
                        List<MemberInfo> methods,
                        List<Attribute> attributes) {

    /** The class file magic, {@code 0xCAFEBABE}. */
    public static final long MAGIC = 0xCAFEBABEL;

    /** Java SE 21 is major 65; the mapping is major = version + 44. */
    public static String javaVersion(int major) {
        return major >= 49 ? "Java SE " + (major - 44) : "JDK 1." + (major - 44);
    }

    public boolean isInterface() {
        return AccessFlags.isSet(accessFlags, AccessFlags.INTERFACE);
    }

    /** Only {@code java/lang/Object} has no superclass. */
    public boolean hasSuperClass() {
        return superClass != null;
    }

    public Optional<MemberInfo> findMethod(String name, String descriptor) {
        return methods.stream()
                .filter(m -> m.name().equals(name) && m.descriptor().equals(descriptor))
                .findFirst();
    }

    public Optional<MemberInfo> findField(String name, String descriptor) {
        return fields.stream()
                .filter(f -> f.name().equals(name) && f.descriptor().equals(descriptor))
                .findFirst();
    }

    public Optional<Attribute.BootstrapMethods> bootstrapMethods() {
        return attributes.stream()
                .filter(Attribute.BootstrapMethods.class::isInstance)
                .map(Attribute.BootstrapMethods.class::cast)
                .findFirst();
    }

    public Optional<String> sourceFile() {
        return attributes.stream()
                .filter(Attribute.SourceFile.class::isInstance)
                .map(Attribute.SourceFile.class::cast)
                .findFirst()
                .map(a -> constantPool.utf8(a.sourceFileIndex()));
    }
}
