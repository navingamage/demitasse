package dev.navin.demitasse.classfile;

import java.util.List;
import java.util.Optional;

/**
 * A field or method. {@code field_info} and {@code method_info} are the same
 * four fields on disk (JVMS 4.5, 4.6), so they are the same record here; what
 * differs is which attributes are legal, and that is an attribute-level
 * concern.
 */
public record MemberInfo(int accessFlags,
                         String name,
                         String descriptor,
                         List<Attribute> attributes) {

    public boolean isStatic() {
        return AccessFlags.isSet(accessFlags, AccessFlags.STATIC);
    }

    public boolean isAbstract() {
        return AccessFlags.isSet(accessFlags, AccessFlags.ABSTRACT);
    }

    public boolean isNative() {
        return AccessFlags.isSet(accessFlags, AccessFlags.NATIVE);
    }

    public boolean isPrivate() {
        return AccessFlags.isSet(accessFlags, AccessFlags.PRIVATE);
    }

    /** Empty for abstract and native methods, and for every field. */
    public Optional<Attribute.Code> code() {
        return attribute(Attribute.Code.class);
    }

    public <T extends Attribute> Optional<T> attribute(Class<T> type) {
        return attributes.stream().filter(type::isInstance).map(type::cast).findFirst();
    }

    /** {@code name:descriptor}, the key a method or field is actually looked up by. */
    public String key() {
        return name + ":" + descriptor;
    }

    @Override
    public String toString() {
        return key();
    }
}
