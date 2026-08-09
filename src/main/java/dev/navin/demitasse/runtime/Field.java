package dev.navin.demitasse.runtime;

import dev.navin.demitasse.classfile.MemberInfo;

/**
 * A linked field, with the slot it occupies already assigned.
 *
 * <p>Instance field slots are allocated at link time by continuing the
 * superclass's numbering, so a subclass instance is laid out as
 * {@code [super's fields][own fields]} and a field resolved against a supertype
 * reads the same slot whatever the runtime type is. That property is the whole
 * reason field access can be an array index instead of a hash lookup.
 */
public record Field(Klass owner, MemberInfo info, int slot) {

    public String name() {
        return info.name();
    }

    public String descriptor() {
        return info.descriptor();
    }

    public boolean isStatic() {
        return info.isStatic();
    }

    /** The descriptor's first character, which is all the interpreter needs. */
    public char kind() {
        return info.descriptor().charAt(0);
    }

    /** True if this field's type is a reference, i.e. lives in the ref array. */
    public boolean isReference() {
        char k = kind();
        return k == 'L' || k == '[';
    }

    /** True if this field occupies two slots. */
    public boolean isWide() {
        char k = kind();
        return k == 'J' || k == 'D';
    }

    @Override
    public String toString() {
        return owner.name() + "." + info.name() + ":" + info.descriptor();
    }
}
