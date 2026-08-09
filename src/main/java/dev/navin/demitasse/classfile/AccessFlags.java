package dev.navin.demitasse.classfile;

import java.util.ArrayList;
import java.util.List;

/** {@code access_flags} bits and how to print them (JVMS tables 4.1-B, 4.5-A, 4.6-A). */
public final class AccessFlags {

    public static final int PUBLIC = 0x0001;
    public static final int PRIVATE = 0x0002;
    public static final int PROTECTED = 0x0004;
    public static final int STATIC = 0x0008;
    public static final int FINAL = 0x0010;
    public static final int SUPER = 0x0020;       // classes
    public static final int SYNCHRONIZED = 0x0020; // methods — same bit, different meaning
    public static final int VOLATILE = 0x0040;
    public static final int BRIDGE = 0x0040;
    public static final int TRANSIENT = 0x0080;
    public static final int VARARGS = 0x0080;
    public static final int NATIVE = 0x0100;
    public static final int INTERFACE = 0x0200;
    public static final int ABSTRACT = 0x0400;
    public static final int STRICT = 0x0800;
    public static final int SYNTHETIC = 0x1000;
    public static final int ANNOTATION = 0x2000;
    public static final int ENUM = 0x4000;
    public static final int MODULE = 0x8000;

    /** Where a flag word came from, since 0x0020 and 0x0040 are overloaded by context. */
    public enum Context { CLASS, FIELD, METHOD }

    public static boolean isSet(int flags, int mask) {
        return (flags & mask) != 0;
    }

    public static String describe(int flags, Context context) {
        List<String> out = new ArrayList<>();
        if (isSet(flags, PUBLIC)) out.add("public");
        if (isSet(flags, PRIVATE)) out.add("private");
        if (isSet(flags, PROTECTED)) out.add("protected");
        if (isSet(flags, STATIC)) out.add("static");
        if (isSet(flags, FINAL)) out.add("final");
        switch (context) {
            case CLASS -> { if (isSet(flags, SUPER)) out.add("super"); }
            case METHOD -> { if (isSet(flags, SYNCHRONIZED)) out.add("synchronized"); }
            case FIELD -> { }
        }
        switch (context) {
            case FIELD -> { if (isSet(flags, VOLATILE)) out.add("volatile"); }
            case METHOD -> { if (isSet(flags, BRIDGE)) out.add("bridge"); }
            case CLASS -> { }
        }
        switch (context) {
            case FIELD -> { if (isSet(flags, TRANSIENT)) out.add("transient"); }
            case METHOD -> { if (isSet(flags, VARARGS)) out.add("varargs"); }
            case CLASS -> { }
        }
        if (context == Context.METHOD && isSet(flags, NATIVE)) out.add("native");
        if (isSet(flags, INTERFACE)) out.add("interface");
        if (isSet(flags, ABSTRACT)) out.add("abstract");
        if (context == Context.METHOD && isSet(flags, STRICT)) out.add("strictfp");
        if (isSet(flags, SYNTHETIC)) out.add("synthetic");
        if (isSet(flags, ANNOTATION)) out.add("@interface");
        if (isSet(flags, ENUM)) out.add("enum");
        if (isSet(flags, MODULE)) out.add("module");
        return String.join(" ", out);
    }

    private AccessFlags() {
    }
}
