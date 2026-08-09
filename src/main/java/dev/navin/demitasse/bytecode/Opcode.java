package dev.navin.demitasse.bytecode;

/**
 * The JVM instruction set (JVMS 6.5).
 *
 * <p>Each constant carries its opcode byte and the shape of its operands, which
 * is enough to walk a code array without knowing what any instruction means.
 * That separation matters: the disassembler and the interpreter disagree about
 * almost everything except where the next instruction starts.
 */
public enum Opcode {

    NOP(0x00, Format.NONE),
    ACONST_NULL(0x01, Format.NONE),
    ICONST_M1(0x02, Format.NONE),
    ICONST_0(0x03, Format.NONE),
    ICONST_1(0x04, Format.NONE),
    ICONST_2(0x05, Format.NONE),
    ICONST_3(0x06, Format.NONE),
    ICONST_4(0x07, Format.NONE),
    ICONST_5(0x08, Format.NONE),
    LCONST_0(0x09, Format.NONE),
    LCONST_1(0x0a, Format.NONE),
    FCONST_0(0x0b, Format.NONE),
    FCONST_1(0x0c, Format.NONE),
    FCONST_2(0x0d, Format.NONE),
    DCONST_0(0x0e, Format.NONE),
    DCONST_1(0x0f, Format.NONE),
    BIPUSH(0x10, Format.S1),
    SIPUSH(0x11, Format.S2),
    LDC(0x12, Format.CONST_U1),
    LDC_W(0x13, Format.CONST_U2),
    LDC2_W(0x14, Format.CONST_U2),
    ILOAD(0x15, Format.LOCAL),
    LLOAD(0x16, Format.LOCAL),
    FLOAD(0x17, Format.LOCAL),
    DLOAD(0x18, Format.LOCAL),
    ALOAD(0x19, Format.LOCAL),
    ILOAD_0(0x1a, Format.NONE),
    ILOAD_1(0x1b, Format.NONE),
    ILOAD_2(0x1c, Format.NONE),
    ILOAD_3(0x1d, Format.NONE),
    LLOAD_0(0x1e, Format.NONE),
    LLOAD_1(0x1f, Format.NONE),
    LLOAD_2(0x20, Format.NONE),
    LLOAD_3(0x21, Format.NONE),
    FLOAD_0(0x22, Format.NONE),
    FLOAD_1(0x23, Format.NONE),
    FLOAD_2(0x24, Format.NONE),
    FLOAD_3(0x25, Format.NONE),
    DLOAD_0(0x26, Format.NONE),
    DLOAD_1(0x27, Format.NONE),
    DLOAD_2(0x28, Format.NONE),
    DLOAD_3(0x29, Format.NONE),
    ALOAD_0(0x2a, Format.NONE),
    ALOAD_1(0x2b, Format.NONE),
    ALOAD_2(0x2c, Format.NONE),
    ALOAD_3(0x2d, Format.NONE),
    IALOAD(0x2e, Format.NONE),
    LALOAD(0x2f, Format.NONE),
    FALOAD(0x30, Format.NONE),
    DALOAD(0x31, Format.NONE),
    AALOAD(0x32, Format.NONE),
    BALOAD(0x33, Format.NONE),
    CALOAD(0x34, Format.NONE),
    SALOAD(0x35, Format.NONE),
    ISTORE(0x36, Format.LOCAL),
    LSTORE(0x37, Format.LOCAL),
    FSTORE(0x38, Format.LOCAL),
    DSTORE(0x39, Format.LOCAL),
    ASTORE(0x3a, Format.LOCAL),
    ISTORE_0(0x3b, Format.NONE),
    ISTORE_1(0x3c, Format.NONE),
    ISTORE_2(0x3d, Format.NONE),
    ISTORE_3(0x3e, Format.NONE),
    LSTORE_0(0x3f, Format.NONE),
    LSTORE_1(0x40, Format.NONE),
    LSTORE_2(0x41, Format.NONE),
    LSTORE_3(0x42, Format.NONE),
    FSTORE_0(0x43, Format.NONE),
    FSTORE_1(0x44, Format.NONE),
    FSTORE_2(0x45, Format.NONE),
    FSTORE_3(0x46, Format.NONE),
    DSTORE_0(0x47, Format.NONE),
    DSTORE_1(0x48, Format.NONE),
    DSTORE_2(0x49, Format.NONE),
    DSTORE_3(0x4a, Format.NONE),
    ASTORE_0(0x4b, Format.NONE),
    ASTORE_1(0x4c, Format.NONE),
    ASTORE_2(0x4d, Format.NONE),
    ASTORE_3(0x4e, Format.NONE),
    IASTORE(0x4f, Format.NONE),
    LASTORE(0x50, Format.NONE),
    FASTORE(0x51, Format.NONE),
    DASTORE(0x52, Format.NONE),
    AASTORE(0x53, Format.NONE),
    BASTORE(0x54, Format.NONE),
    CASTORE(0x55, Format.NONE),
    SASTORE(0x56, Format.NONE),
    POP(0x57, Format.NONE),
    POP2(0x58, Format.NONE),
    DUP(0x59, Format.NONE),
    DUP_X1(0x5a, Format.NONE),
    DUP_X2(0x5b, Format.NONE),
    DUP2(0x5c, Format.NONE),
    DUP2_X1(0x5d, Format.NONE),
    DUP2_X2(0x5e, Format.NONE),
    SWAP(0x5f, Format.NONE),
    IADD(0x60, Format.NONE),
    LADD(0x61, Format.NONE),
    FADD(0x62, Format.NONE),
    DADD(0x63, Format.NONE),
    ISUB(0x64, Format.NONE),
    LSUB(0x65, Format.NONE),
    FSUB(0x66, Format.NONE),
    DSUB(0x67, Format.NONE),
    IMUL(0x68, Format.NONE),
    LMUL(0x69, Format.NONE),
    FMUL(0x6a, Format.NONE),
    DMUL(0x6b, Format.NONE),
    IDIV(0x6c, Format.NONE),
    LDIV(0x6d, Format.NONE),
    FDIV(0x6e, Format.NONE),
    DDIV(0x6f, Format.NONE),
    IREM(0x70, Format.NONE),
    LREM(0x71, Format.NONE),
    FREM(0x72, Format.NONE),
    DREM(0x73, Format.NONE),
    INEG(0x74, Format.NONE),
    LNEG(0x75, Format.NONE),
    FNEG(0x76, Format.NONE),
    DNEG(0x77, Format.NONE),
    ISHL(0x78, Format.NONE),
    LSHL(0x79, Format.NONE),
    ISHR(0x7a, Format.NONE),
    LSHR(0x7b, Format.NONE),
    IUSHR(0x7c, Format.NONE),
    LUSHR(0x7d, Format.NONE),
    IAND(0x7e, Format.NONE),
    LAND(0x7f, Format.NONE),
    IOR(0x80, Format.NONE),
    LOR(0x81, Format.NONE),
    IXOR(0x82, Format.NONE),
    LXOR(0x83, Format.NONE),
    IINC(0x84, Format.IINC),
    I2L(0x85, Format.NONE),
    I2F(0x86, Format.NONE),
    I2D(0x87, Format.NONE),
    L2I(0x88, Format.NONE),
    L2F(0x89, Format.NONE),
    L2D(0x8a, Format.NONE),
    F2I(0x8b, Format.NONE),
    F2L(0x8c, Format.NONE),
    F2D(0x8d, Format.NONE),
    D2I(0x8e, Format.NONE),
    D2L(0x8f, Format.NONE),
    D2F(0x90, Format.NONE),
    I2B(0x91, Format.NONE),
    I2C(0x92, Format.NONE),
    I2S(0x93, Format.NONE),
    LCMP(0x94, Format.NONE),
    FCMPL(0x95, Format.NONE),
    FCMPG(0x96, Format.NONE),
    DCMPL(0x97, Format.NONE),
    DCMPG(0x98, Format.NONE),
    IFEQ(0x99, Format.BRANCH_S2),
    IFNE(0x9a, Format.BRANCH_S2),
    IFLT(0x9b, Format.BRANCH_S2),
    IFGE(0x9c, Format.BRANCH_S2),
    IFGT(0x9d, Format.BRANCH_S2),
    IFLE(0x9e, Format.BRANCH_S2),
    IF_ICMPEQ(0x9f, Format.BRANCH_S2),
    IF_ICMPNE(0xa0, Format.BRANCH_S2),
    IF_ICMPLT(0xa1, Format.BRANCH_S2),
    IF_ICMPGE(0xa2, Format.BRANCH_S2),
    IF_ICMPGT(0xa3, Format.BRANCH_S2),
    IF_ICMPLE(0xa4, Format.BRANCH_S2),
    IF_ACMPEQ(0xa5, Format.BRANCH_S2),
    IF_ACMPNE(0xa6, Format.BRANCH_S2),
    GOTO(0xa7, Format.BRANCH_S2),
    JSR(0xa8, Format.BRANCH_S2),
    RET(0xa9, Format.LOCAL),
    TABLESWITCH(0xaa, Format.TABLESWITCH),
    LOOKUPSWITCH(0xab, Format.LOOKUPSWITCH),
    IRETURN(0xac, Format.NONE),
    LRETURN(0xad, Format.NONE),
    FRETURN(0xae, Format.NONE),
    DRETURN(0xaf, Format.NONE),
    ARETURN(0xb0, Format.NONE),
    RETURN(0xb1, Format.NONE),
    GETSTATIC(0xb2, Format.CONST_U2),
    PUTSTATIC(0xb3, Format.CONST_U2),
    GETFIELD(0xb4, Format.CONST_U2),
    PUTFIELD(0xb5, Format.CONST_U2),
    INVOKEVIRTUAL(0xb6, Format.CONST_U2),
    INVOKESPECIAL(0xb7, Format.CONST_U2),
    INVOKESTATIC(0xb8, Format.CONST_U2),
    INVOKEINTERFACE(0xb9, Format.INVOKE_INTERFACE),
    INVOKEDYNAMIC(0xba, Format.INVOKE_DYNAMIC),
    NEW(0xbb, Format.CONST_U2),
    NEWARRAY(0xbc, Format.ATYPE),
    ANEWARRAY(0xbd, Format.CONST_U2),
    ARRAYLENGTH(0xbe, Format.NONE),
    ATHROW(0xbf, Format.NONE),
    CHECKCAST(0xc0, Format.CONST_U2),
    INSTANCEOF(0xc1, Format.CONST_U2),
    MONITORENTER(0xc2, Format.NONE),
    MONITOREXIT(0xc3, Format.NONE),
    WIDE(0xc4, Format.WIDE),
    MULTIANEWARRAY(0xc5, Format.MULTIANEWARRAY),
    IFNULL(0xc6, Format.BRANCH_S2),
    IFNONNULL(0xc7, Format.BRANCH_S2),
    GOTO_W(0xc8, Format.BRANCH_S4),
    JSR_W(0xc9, Format.BRANCH_S4);

    /** The shape of an instruction's operands, i.e. how to skip over it. */
    public enum Format {
        /** No operands. */
        NONE,
        /** One signed byte, e.g. {@code bipush}. */
        S1,
        /** One signed short, e.g. {@code sipush}. */
        S2,
        /** A one-byte local variable index. */
        LOCAL,
        /** A one-byte constant pool index, i.e. {@code ldc}. */
        CONST_U1,
        /** A two-byte constant pool index. */
        CONST_U2,
        /** A one-byte array type code, i.e. {@code newarray}. */
        ATYPE,
        /** A local index plus a signed byte increment. */
        IINC,
        /** A two-byte signed branch offset relative to the opcode. */
        BRANCH_S2,
        /** A four-byte signed branch offset, i.e. {@code goto_w}. */
        BRANCH_S4,
        /** Padding to a 4-byte boundary, then default/low/high and a jump table. */
        TABLESWITCH,
        /** Padding to a 4-byte boundary, then default/npairs and sorted match-offset pairs. */
        LOOKUPSWITCH,
        /** Constant pool index, argument count, and a zero byte. */
        INVOKE_INTERFACE,
        /** Constant pool index and two zero bytes. */
        INVOKE_DYNAMIC,
        /** Constant pool index and a dimension count. */
        MULTIANEWARRAY,
        /** A prefix that widens the following instruction's index to two bytes. */
        WIDE
    }

    private static final Opcode[] BY_CODE = new Opcode[256];

    static {
        for (Opcode op : values()) {
            BY_CODE[op.code] = op;
        }
    }

    private final int code;
    private final Format format;
    private final String mnemonic;

    Opcode(int code, Format format) {
        this.code = code;
        this.format = format;
        this.mnemonic = name().toLowerCase(java.util.Locale.ROOT);
    }

    public int code() {
        return code;
    }

    public Format format() {
        return format;
    }

    /** The {@code javap} spelling, e.g. {@code iconst_0} or {@code if_icmpne}. */
    public String mnemonic() {
        return mnemonic;
    }

    /** Null for the unassigned opcodes 0xCA-0xFF (and the reserved breakpoint/impdep). */
    public static Opcode fromCode(int code) {
        if (code < 0 || code > 0xFF) {
            throw new IllegalArgumentException("opcode byte out of range: " + code);
        }
        return BY_CODE[code];
    }

    /** True if this instruction leaves the current method or jumps unconditionally. */
    public boolean isUnconditionalTransfer() {
        return switch (this) {
            case GOTO, GOTO_W, RET, ATHROW,
                 IRETURN, LRETURN, FRETURN, DRETURN, ARETURN, RETURN,
                 TABLESWITCH, LOOKUPSWITCH -> true;
            default -> false;
        };
    }

    public boolean isReturn() {
        return switch (this) {
            case IRETURN, LRETURN, FRETURN, DRETURN, ARETURN, RETURN -> true;
            default -> false;
        };
    }
}
