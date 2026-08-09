package dev.navin.demitasse.interp;

import dev.navin.demitasse.bytecode.Instruction;
import dev.navin.demitasse.bytecode.Opcode;
import dev.navin.demitasse.classfile.Attribute;
import dev.navin.demitasse.classfile.Constant;
import dev.navin.demitasse.classfile.ConstantPool;
import dev.navin.demitasse.classfile.Descriptor;
import dev.navin.demitasse.natives.NativeMethod;
import dev.navin.demitasse.runtime.ArrayRef;
import dev.navin.demitasse.runtime.Field;
import dev.navin.demitasse.runtime.Frame;
import dev.navin.demitasse.runtime.Instance;
import dev.navin.demitasse.runtime.JavaException;
import dev.navin.demitasse.runtime.Klass;
import dev.navin.demitasse.runtime.Method;
import dev.navin.demitasse.runtime.Vm;
import dev.navin.demitasse.runtime.VmError;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Optional;

/**
 * The bytecode interpreter.
 *
 * <p>A straightforward fetch-decode-execute loop over instructions that were
 * decoded once at link time, with guest method calls implemented as host
 * recursion. Recursion is the honest choice for a first implementation: it makes
 * guest frames and host frames unwind together, which is what lets a guest
 * {@code athrow} be a host {@code throw} and the exception table search be a
 * {@code catch}. The cost is that guest stack depth is bounded by host stack
 * depth, so {@link #maxFrames} trips first and reports a guest stack trace
 * rather than letting a host {@code StackOverflowError} escape with none.
 *
 * <p>This does not verify bytecode. A real JVM proves, before execution, that
 * every instruction finds the types it expects on the stack; here the checks
 * that survive are the ones with observable semantics — null, array bounds,
 * division by zero — plus enough structural checking in {@link Frame} that
 * malformed input fails as a diagnosable {@link VmError} rather than as garbage.
 */
public final class Interpreter {

    private final Vm vm;
    private final Deque<Frame> frames = new ArrayDeque<>();
    private int maxFrames = 1024;

    public Interpreter(Vm vm) {
        this.vm = vm;
    }

    /** Guest stack depth limit, below the host's so we can report a guest trace. */
    public void maxFrames(int maxFrames) {
        this.maxFrames = maxFrames;
    }

    /** Frames currently on the stack, innermost first. */
    public List<Frame> stackTrace() {
        return List.copyOf(frames);
    }

    // ------------------------------------------------------------- entry points

    /** Calls a static method that takes no arguments — {@code <clinit>}, mainly. */
    public void callStatic(Method method) {
        call(method, null, new Object[0]);
    }

    /**
     * Calls a method from host code, with boxed arguments.
     *
     * @return the return value, boxed, or null for {@code void}
     */
    public Object call(Method method, Object receiver, Object... args) {
        Frame bootstrap = new Frame(method.owner(), method, new Instruction[0], 0, method.incomingSlots() + 2);
        int pushed = 0;
        if (!method.isStatic()) {
            bootstrap.pushRef(receiver);
            pushed++;
        }
        List<Descriptor.Type> parameters = Descriptor.parseMethod(method.descriptor()).parameters();
        if (parameters.size() != args.length) {
            throw new VmError("%s takes %d argument(s), got %d"
                    .formatted(method, parameters.size(), args.length));
        }
        for (int i = 0; i < args.length; i++) {
            pushBoxed(bootstrap, parameters.get(i), args[i]);
            pushed += parameters.get(i).slots();
        }
        if (pushed != method.incomingSlots()) {
            throw new VmError("argument slots do not match " + method);
        }

        invoke(method, bootstrap);
        return popBoxed(bootstrap, method.returnKind());
    }

    // ------------------------------------------------------------- invocation

    /**
     * Finds the native body for a method, searching the supertype chain.
     *
     * <p>Inheritance has to apply here for the same reason it does to bytecode
     * bodies: {@code IllegalStateException} declares no constructor of its own,
     * so {@code new IllegalStateException(msg)} has to reach the one bound on
     * {@code Throwable}. Without the walk, every built-in subclass would need
     * every inherited method rebound.
     */
    private Optional<NativeMethod> findNative(Method method) {
        for (Klass k = method.owner(); k != null; k = k.superKlass()) {
            Optional<NativeMethod> body = vm.natives().find(k.name(), method.name(), method.descriptor());
            if (body.isPresent()) {
                return body;
            }
        }
        return Optional.empty();
    }

    /** Calls {@code method} with its arguments already on {@code caller}'s stack. */
    public void invoke(Method method, Frame caller) {
        Optional<NativeMethod> nativeBody = findNative(method);
        if (nativeBody.isPresent()) {
            invokeNative(method, nativeBody.get(), caller);
            return;
        }
        if (!method.hasCode()) {
            throw new JavaException("java/lang/AbstractMethodError", method.toString());
        }
        if (frames.size() >= maxFrames) {
            throw new JavaException("java/lang/StackOverflowError", method.toString());
        }

        Attribute.Code code = method.codeAttribute();
        Frame callee = new Frame(method.owner(), method, method.code(), code.maxLocals(), code.maxStack());
        caller.transferArguments(callee, method.incomingSlots());

        frames.push(callee);
        try {
            execute(callee, caller);
        } finally {
            frames.pop();
        }
    }

    private void invokeNative(Method method, NativeMethod body, Frame caller) {
        List<Descriptor.Type> parameters = Descriptor.parseMethod(method.descriptor()).parameters();
        int count = parameters.size() + (method.isStatic() ? 0 : 1);
        Object[] args = new Object[count];

        // Pop in reverse: the last declared parameter is on top.
        for (int i = parameters.size() - 1; i >= 0; i--) {
            args[i + (method.isStatic() ? 0 : 1)] = popBoxed(caller, kindOf(parameters.get(i)));
        }
        if (!method.isStatic()) {
            args[0] = caller.popRef();
            if (args[0] == null) {
                throw JavaException.nullPointer("receiver of " + method);
            }
        }

        Object result = body.invoke(vm, args);
        if (method.returnKind() != 'V') {
            pushBoxed(caller, method.returnKind(), result);
        }
    }

    // ------------------------------------------------------------ the main loop

    private void execute(Frame frame, Frame caller) {
        Instruction[] code = frame.code();
        while (true) {
            int pc = frame.pc();
            if (pc < 0 || pc >= code.length || code[pc] == null) {
                throw new VmError("pc %d is not an instruction boundary in %s".formatted(pc, frame.method()));
            }
            Instruction insn = code[pc];
            frame.pc(insn.nextPc());

            try {
                if (step(frame, caller, insn)) {
                    return;
                }
            } catch (JavaException e) {
                int handler = findHandler(frame, pc, e);
                if (handler < 0) {
                    e.addFrame(describeFrame(frame, pc));
                    throw e;
                }
                // JVMS 2.10: entering a handler discards the operand stack and
                // leaves exactly the exception on it.
                frame.clearStack();
                frame.pushRef(vm.materialise(e));
                frame.pc(handler);
            }
        }
    }

    /** @return true if this instruction returned from the method */
    private boolean step(Frame frame, Frame caller, Instruction insn) {
        Opcode op = insn.opcode();
        switch (op) {
            // ------------------------------------------------------- constants
            case NOP -> { }
            case ACONST_NULL -> frame.pushRef(null);
            case ICONST_M1, ICONST_0, ICONST_1, ICONST_2, ICONST_3, ICONST_4, ICONST_5 ->
                    frame.pushInt(op.code() - Opcode.ICONST_0.code());
            case LCONST_0, LCONST_1 -> frame.pushLong(op.code() - Opcode.LCONST_0.code());
            case FCONST_0, FCONST_1, FCONST_2 -> frame.pushFloat(op.code() - Opcode.FCONST_0.code());
            case DCONST_0, DCONST_1 -> frame.pushDouble(op.code() - Opcode.DCONST_0.code());
            case BIPUSH, SIPUSH -> frame.pushInt(((Instruction.Immediate) insn).value());
            case LDC, LDC_W, LDC2_W -> loadConstant(frame, ((Instruction.ConstantRef) insn).index());

            // ---------------------------------------------------------- locals
            case ILOAD -> frame.pushInt(frame.loadInt(slot(insn)));
            case LLOAD -> frame.pushLong(frame.loadLong(slot(insn)));
            case FLOAD -> frame.pushFloat(frame.loadFloat(slot(insn)));
            case DLOAD -> frame.pushDouble(frame.loadDouble(slot(insn)));
            case ALOAD -> frame.pushRef(frame.loadRef(slot(insn)));
            case ILOAD_0, ILOAD_1, ILOAD_2, ILOAD_3 ->
                    frame.pushInt(frame.loadInt(op.code() - Opcode.ILOAD_0.code()));
            case LLOAD_0, LLOAD_1, LLOAD_2, LLOAD_3 ->
                    frame.pushLong(frame.loadLong(op.code() - Opcode.LLOAD_0.code()));
            case FLOAD_0, FLOAD_1, FLOAD_2, FLOAD_3 ->
                    frame.pushFloat(frame.loadFloat(op.code() - Opcode.FLOAD_0.code()));
            case DLOAD_0, DLOAD_1, DLOAD_2, DLOAD_3 ->
                    frame.pushDouble(frame.loadDouble(op.code() - Opcode.DLOAD_0.code()));
            case ALOAD_0, ALOAD_1, ALOAD_2, ALOAD_3 ->
                    frame.pushRef(frame.loadRef(op.code() - Opcode.ALOAD_0.code()));

            case ISTORE -> frame.storeInt(slot(insn), frame.popInt());
            case LSTORE -> frame.storeLong(slot(insn), frame.popLong());
            case FSTORE -> frame.storeFloat(slot(insn), frame.popFloat());
            case DSTORE -> frame.storeDouble(slot(insn), frame.popDouble());
            case ASTORE -> frame.storeRef(slot(insn), frame.popRef());
            case ISTORE_0, ISTORE_1, ISTORE_2, ISTORE_3 ->
                    frame.storeInt(op.code() - Opcode.ISTORE_0.code(), frame.popInt());
            case LSTORE_0, LSTORE_1, LSTORE_2, LSTORE_3 ->
                    frame.storeLong(op.code() - Opcode.LSTORE_0.code(), frame.popLong());
            case FSTORE_0, FSTORE_1, FSTORE_2, FSTORE_3 ->
                    frame.storeFloat(op.code() - Opcode.FSTORE_0.code(), frame.popFloat());
            case DSTORE_0, DSTORE_1, DSTORE_2, DSTORE_3 ->
                    frame.storeDouble(op.code() - Opcode.DSTORE_0.code(), frame.popDouble());
            case ASTORE_0, ASTORE_1, ASTORE_2, ASTORE_3 ->
                    frame.storeRef(op.code() - Opcode.ASTORE_0.code(), frame.popRef());
            case IINC -> {
                Instruction.Increment inc = (Instruction.Increment) insn;
                frame.incrementLocal(inc.slot(), inc.delta());
            }

            // ---------------------------------------------------------- arrays
            case IALOAD, BALOAD, CALOAD, SALOAD -> {
                int index = frame.popInt();
                frame.pushInt(array(frame).getInt(index));
            }
            case LALOAD -> {
                int index = frame.popInt();
                frame.pushLong(array(frame).getLong(index));
            }
            case FALOAD -> {
                int index = frame.popInt();
                frame.pushFloat(array(frame).getFloat(index));
            }
            case DALOAD -> {
                int index = frame.popInt();
                frame.pushDouble(array(frame).getDouble(index));
            }
            case AALOAD -> {
                int index = frame.popInt();
                frame.pushRef(array(frame).getReference(index));
            }
            case IASTORE, BASTORE, CASTORE, SASTORE -> {
                int value = frame.popInt();
                int index = frame.popInt();
                array(frame).setInt(index, value);
            }
            case LASTORE -> {
                long value = frame.popLong();
                int index = frame.popInt();
                array(frame).setLong(index, value);
            }
            case FASTORE -> {
                float value = frame.popFloat();
                int index = frame.popInt();
                array(frame).setFloat(index, value);
            }
            case DASTORE -> {
                double value = frame.popDouble();
                int index = frame.popInt();
                array(frame).setDouble(index, value);
            }
            case AASTORE -> {
                Object value = frame.popRef();
                int index = frame.popInt();
                array(frame).setReference(index, value);
            }
            case ARRAYLENGTH -> frame.pushInt(array(frame).length());

            // ------------------------------------------------------ stack shape
            case POP -> frame.popSlot();
            case POP2 -> {
                frame.popSlot();
                frame.popSlot();
            }
            case DUP -> frame.duplicate(1, 0);
            case DUP_X1 -> frame.duplicate(1, 1);
            case DUP_X2 -> frame.duplicate(1, 2);
            case DUP2 -> frame.duplicate(2, 0);
            case DUP2_X1 -> frame.duplicate(2, 1);
            case DUP2_X2 -> frame.duplicate(2, 2);
            case SWAP -> frame.swap();

            // ------------------------------------------------------ arithmetic
            case IADD -> frame.pushInt(frame.popInt() + frame.popInt());
            case IMUL -> frame.pushInt(frame.popInt() * frame.popInt());
            case ISUB -> {
                int b = frame.popInt();
                frame.pushInt(frame.popInt() - b);
            }
            case IDIV -> {
                int b = frame.popInt();
                int a = frame.popInt();
                if (b == 0) {
                    throw JavaException.arithmetic("/ by zero");
                }
                frame.pushInt(a / b);
            }
            case IREM -> {
                int b = frame.popInt();
                int a = frame.popInt();
                if (b == 0) {
                    throw JavaException.arithmetic("/ by zero");
                }
                frame.pushInt(a % b);
            }
            case INEG -> frame.pushInt(-frame.popInt());
            // JVMS 6.5: only the low 5 bits of the shift distance are used for int.
            case ISHL -> {
                int s = frame.popInt();
                frame.pushInt(frame.popInt() << (s & 0x1F));
            }
            case ISHR -> {
                int s = frame.popInt();
                frame.pushInt(frame.popInt() >> (s & 0x1F));
            }
            case IUSHR -> {
                int s = frame.popInt();
                frame.pushInt(frame.popInt() >>> (s & 0x1F));
            }
            case IAND -> frame.pushInt(frame.popInt() & frame.popInt());
            case IOR -> frame.pushInt(frame.popInt() | frame.popInt());
            case IXOR -> frame.pushInt(frame.popInt() ^ frame.popInt());

            case LADD -> frame.pushLong(frame.popLong() + frame.popLong());
            case LMUL -> frame.pushLong(frame.popLong() * frame.popLong());
            case LSUB -> {
                long b = frame.popLong();
                frame.pushLong(frame.popLong() - b);
            }
            case LDIV -> {
                long b = frame.popLong();
                long a = frame.popLong();
                if (b == 0) {
                    throw JavaException.arithmetic("/ by zero");
                }
                frame.pushLong(a / b);
            }
            case LREM -> {
                long b = frame.popLong();
                long a = frame.popLong();
                if (b == 0) {
                    throw JavaException.arithmetic("/ by zero");
                }
                frame.pushLong(a % b);
            }
            case LNEG -> frame.pushLong(-frame.popLong());
            // The shift distance for a long shift is an int, and only 6 bits of it.
            case LSHL -> {
                int s = frame.popInt();
                frame.pushLong(frame.popLong() << (s & 0x3F));
            }
            case LSHR -> {
                int s = frame.popInt();
                frame.pushLong(frame.popLong() >> (s & 0x3F));
            }
            case LUSHR -> {
                int s = frame.popInt();
                frame.pushLong(frame.popLong() >>> (s & 0x3F));
            }
            case LAND -> frame.pushLong(frame.popLong() & frame.popLong());
            case LOR -> frame.pushLong(frame.popLong() | frame.popLong());
            case LXOR -> frame.pushLong(frame.popLong() ^ frame.popLong());
            case LCMP -> {
                long b = frame.popLong();
                frame.pushInt(Long.compare(frame.popLong(), b));
            }

            case FADD -> frame.pushFloat(frame.popFloat() + frame.popFloat());
            case FMUL -> frame.pushFloat(frame.popFloat() * frame.popFloat());
            case FSUB -> {
                float b = frame.popFloat();
                frame.pushFloat(frame.popFloat() - b);
            }
            case FDIV -> {
                float b = frame.popFloat();
                frame.pushFloat(frame.popFloat() / b);
            }
            case FREM -> {
                float b = frame.popFloat();
                frame.pushFloat(frame.popFloat() % b);
            }
            case FNEG -> frame.pushFloat(-frame.popFloat());
            // fcmpl and fcmpg differ only in which way NaN falls, which is how
            // javac encodes the asymmetry of < and > against NaN.
            case FCMPL, FCMPG -> {
                float b = frame.popFloat();
                float a = frame.popFloat();
                frame.pushInt(compareFloating(Float.isNaN(a) || Float.isNaN(b),
                        Double.compare(a, b), op == Opcode.FCMPG));
            }

            case DADD -> frame.pushDouble(frame.popDouble() + frame.popDouble());
            case DMUL -> frame.pushDouble(frame.popDouble() * frame.popDouble());
            case DSUB -> {
                double b = frame.popDouble();
                frame.pushDouble(frame.popDouble() - b);
            }
            case DDIV -> {
                double b = frame.popDouble();
                frame.pushDouble(frame.popDouble() / b);
            }
            case DREM -> {
                double b = frame.popDouble();
                frame.pushDouble(frame.popDouble() % b);
            }
            case DNEG -> frame.pushDouble(-frame.popDouble());
            case DCMPL, DCMPG -> {
                double b = frame.popDouble();
                double a = frame.popDouble();
                frame.pushInt(compareFloating(Double.isNaN(a) || Double.isNaN(b),
                        Double.compare(a, b), op == Opcode.DCMPG));
            }

            // ------------------------------------------------------ conversions
            case I2L -> frame.pushLong(frame.popInt());
            case I2F -> frame.pushFloat(frame.popInt());
            case I2D -> frame.pushDouble(frame.popInt());
            case L2I -> frame.pushInt((int) frame.popLong());
            case L2F -> frame.pushFloat(frame.popLong());
            case L2D -> frame.pushDouble(frame.popLong());
            case F2I -> frame.pushInt((int) frame.popFloat());
            case F2L -> frame.pushLong((long) frame.popFloat());
            case F2D -> frame.pushDouble(frame.popFloat());
            case D2I -> frame.pushInt((int) frame.popDouble());
            case D2L -> frame.pushLong((long) frame.popDouble());
            case D2F -> frame.pushFloat((float) frame.popDouble());
            case I2B -> frame.pushInt((byte) frame.popInt());
            case I2C -> frame.pushInt((char) frame.popInt());
            case I2S -> frame.pushInt((short) frame.popInt());

            // -------------------------------------------------------- branching
            case IFEQ, IFNE, IFLT, IFGE, IFGT, IFLE -> {
                int value = frame.popInt();
                if (compare(op, value, 0)) {
                    frame.pc(((Instruction.Branch) insn).target());
                }
            }
            case IF_ICMPEQ, IF_ICMPNE, IF_ICMPLT, IF_ICMPGE, IF_ICMPGT, IF_ICMPLE -> {
                int b = frame.popInt();
                int a = frame.popInt();
                if (compare(op, a, b)) {
                    frame.pc(((Instruction.Branch) insn).target());
                }
            }
            case IF_ACMPEQ, IF_ACMPNE -> {
                Object b = frame.popRef();
                Object a = frame.popRef();
                boolean equal = a == b;
                if (equal == (op == Opcode.IF_ACMPEQ)) {
                    frame.pc(((Instruction.Branch) insn).target());
                }
            }
            case IFNULL, IFNONNULL -> {
                boolean isNull = frame.popRef() == null;
                if (isNull == (op == Opcode.IFNULL)) {
                    frame.pc(((Instruction.Branch) insn).target());
                }
            }
            case GOTO, GOTO_W -> frame.pc(((Instruction.Branch) insn).target());
            case TABLESWITCH -> frame.pc(((Instruction.TableSwitch) insn).targetFor(frame.popInt()));
            case LOOKUPSWITCH -> frame.pc(((Instruction.LookupSwitch) insn).targetFor(frame.popInt()));

            // ---------------------------------------------------------- returns
            case RETURN -> {
                return true;
            }
            case IRETURN -> {
                int value = frame.popInt();
                if (caller != null) {
                    caller.pushInt(value);
                }
                return true;
            }
            case LRETURN -> {
                long value = frame.popLong();
                if (caller != null) {
                    caller.pushLong(value);
                }
                return true;
            }
            case FRETURN -> {
                float value = frame.popFloat();
                if (caller != null) {
                    caller.pushFloat(value);
                }
                return true;
            }
            case DRETURN -> {
                double value = frame.popDouble();
                if (caller != null) {
                    caller.pushDouble(value);
                }
                return true;
            }
            case ARETURN -> {
                Object value = frame.popRef();
                if (caller != null) {
                    caller.pushRef(value);
                }
                return true;
            }

            // ----------------------------------------------------------- fields
            case GETSTATIC -> {
                Field field = resolveField(frame, index(insn));
                vm.ensureInitialised(field.owner());
                pushField(frame, field, null);
            }
            case PUTSTATIC -> {
                Field field = resolveField(frame, index(insn));
                vm.ensureInitialised(field.owner());
                popField(frame, field, null);
            }
            case GETFIELD -> {
                Field field = resolveField(frame, index(insn));
                Instance instance = receiver(frame.popRef(), field);
                pushField(frame, field, instance);
            }
            case PUTFIELD -> {
                Field field = resolveField(frame, index(insn));
                popFieldOnInstance(frame, field);
            }

            // ------------------------------------------------------ allocation
            case NEW -> {
                Klass klass = resolveClass(frame, index(insn));
                vm.ensureInitialised(klass);
                frame.pushRef(klass.newInstance());
            }
            case NEWARRAY -> frame.pushRef(
                    ArrayRef.ofPrimitive(((Instruction.Immediate) insn).value(), frame.popInt()));
            case ANEWARRAY -> {
                String element = constantPool(frame).className(index(insn));
                String descriptor = element.startsWith("[") ? element : "L" + element + ";";
                frame.pushRef(ArrayRef.ofReference(descriptor, frame.popInt()));
            }
            case MULTIANEWARRAY -> {
                Instruction.MultiNewArray m = (Instruction.MultiNewArray) insn;
                int[] lengths = new int[m.dimensions()];
                for (int i = m.dimensions() - 1; i >= 0; i--) {
                    lengths[i] = frame.popInt();
                }
                frame.pushRef(ArrayRef.multi(constantPool(frame).className(m.index()), lengths, m.dimensions()));
            }

            // --------------------------------------------------------- dispatch
            case INVOKESTATIC -> {
                Method method = resolveMethod(frame, index(insn), true);
                vm.ensureInitialised(method.owner());
                invoke(method, frame);
            }
            case INVOKESPECIAL -> invoke(resolveMethod(frame, index(insn), false), frame);
            case INVOKEVIRTUAL -> invokeVirtual(frame, resolveMethod(frame, index(insn), false));
            case INVOKEINTERFACE -> invokeVirtual(frame, resolveMethod(frame, index(insn), false));
            case INVOKEDYNAMIC -> invokeDynamic(frame, (Instruction.Invoke) insn);

            // -------------------------------------------------------- type tests
            case CHECKCAST -> {
                Object ref = frame.peekRef(0);
                Klass target = resolveClass(frame, index(insn));
                if (ref != null && !klassOf(ref).isSubclassOf(target)) {
                    throw JavaException.classCast(klassOf(ref).name(), target.name());
                }
            }
            case INSTANCEOF -> {
                Object ref = frame.popRef();
                Klass target = resolveClass(frame, index(insn));
                frame.pushInt(ref != null && klassOf(ref).isSubclassOf(target) ? 1 : 0);
            }

            // -------------------------------------------------------- exceptions
            case ATHROW -> {
                Object ref = frame.popRef();
                if (ref == null) {
                    throw JavaException.nullPointer("athrow of null");
                }
                if (ref instanceof Instance instance) {
                    throw new JavaException(instance);
                }
                throw new VmError("athrow of a non-object: " + ref);
            }

            // Single-threaded, so a monitor is a null check and nothing else. Saying
            // so is more honest than pretending to lock something.
            case MONITORENTER, MONITOREXIT -> {
                if (frame.popRef() == null) {
                    throw JavaException.nullPointer("monitor on null");
                }
            }

            case JSR, JSR_W, RET -> throw new VmError(
                    "%s was removed from the format in Java 7 and is not supported".formatted(op.mnemonic()));

            default -> throw new VmError("unimplemented opcode " + op.mnemonic());
        }
        return false;
    }

    // -------------------------------------------------------------- helpers

    private static int slot(Instruction insn) {
        return ((Instruction.Local) insn).slot();
    }

    private static int index(Instruction insn) {
        return switch (insn) {
            case Instruction.ConstantRef c -> c.index();
            case Instruction.Invoke i -> i.index();
            default -> throw new VmError("no constant pool index on " + insn.opcode().mnemonic());
        };
    }

    private static boolean compare(Opcode op, int a, int b) {
        return switch (op) {
            case IFEQ, IF_ICMPEQ -> a == b;
            case IFNE, IF_ICMPNE -> a != b;
            case IFLT, IF_ICMPLT -> a < b;
            case IFGE, IF_ICMPGE -> a >= b;
            case IFGT, IF_ICMPGT -> a > b;
            case IFLE, IF_ICMPLE -> a <= b;
            default -> throw new VmError("not a comparison: " + op.mnemonic());
        };
    }

    /** The {@code *cmpl}/{@code *cmpg} result: NaN pushes -1 or 1 depending on the opcode. */
    private static int compareFloating(boolean unordered, int ordered, boolean nanIsGreater) {
        if (unordered) {
            return nanIsGreater ? 1 : -1;
        }
        return ordered;
    }

    private ArrayRef array(Frame frame) {
        Object ref = frame.popRef();
        if (ref == null) {
            throw JavaException.nullPointer("array access on null");
        }
        if (ref instanceof ArrayRef array) {
            return array;
        }
        throw new VmError("array instruction applied to " + ref);
    }

    private Instance receiver(Object ref, Object what) {
        if (ref == null) {
            throw JavaException.nullPointer("access to " + what + " on null");
        }
        if (ref instanceof Instance instance) {
            return instance;
        }
        throw new VmError("field access on a non-object: " + ref);
    }

    private ConstantPool constantPool(Frame frame) {
        Klass klass = frame.klass();
        if (klass.classFile() == null) {
            throw new VmError("no constant pool for built-in class " + klass.name());
        }
        return klass.classFile().constantPool();
    }

    private Klass klassOf(Object ref) {
        return switch (ref) {
            case Instance instance -> instance.klass();
            case ArrayRef array -> vm.load(array.descriptor());
            case null -> throw new VmError("no class for null");
            default -> throw new VmError("not a guest reference: " + ref.getClass());
        };
    }

    // ------------------------------------------------------------- resolution

    private Klass resolveClass(Frame frame, int index) {
        Klass current = frame.klass();
        Optional<Klass> cached = current.cachedResolution(index, Klass.class);
        if (cached.isPresent()) {
            return cached.get();
        }
        Klass resolved = vm.load(constantPool(frame).className(index));
        current.cacheResolution(index, resolved);
        return resolved;
    }

    private Field resolveField(Frame frame, int index) {
        Klass current = frame.klass();
        Optional<Field> cached = current.cachedResolution(index, Field.class);
        if (cached.isPresent()) {
            return cached.get();
        }
        ConstantPool.Ref ref = constantPool(frame).ref(index);
        Klass owner = vm.load(ref.owner());
        Field field = owner.findField(ref.name(), ref.descriptor())
                .orElseThrow(() -> new JavaException("java/lang/NoSuchFieldError", ref.toString()));
        current.cacheResolution(index, field);
        return field;
    }

    private Method resolveMethod(Frame frame, int index, boolean isStatic) {
        Klass current = frame.klass();
        Optional<Method> cached = current.cachedResolution(index, Method.class);
        if (cached.isPresent()) {
            return cached.get();
        }
        ConstantPool.Ref ref = constantPool(frame).ref(index);
        Klass owner = vm.load(ref.owner());
        Method method = owner.findMethod(ref.name(), ref.descriptor())
                .or(() -> builtinStub(owner, ref, isStatic))
                .orElseThrow(() -> new JavaException("java/lang/NoSuchMethodError", ref.toString()));
        current.cacheResolution(index, method);
        return method;
    }

    /**
     * A built-in class has no class file to declare its methods, so a reference
     * to one resolves to a synthetic declaration whose body the natives supply.
     */
    private Optional<Method> builtinStub(Klass owner, ConstantPool.Ref ref, boolean isStatic) {
        if (!owner.isBuiltin()) {
            return Optional.empty();
        }
        return Optional.of(owner.declareNative(ref.name(), ref.descriptor(), isStatic));
    }

    /**
     * {@code invokedynamic}, for the one bootstrap we implement.
     *
     * <p>A faithful implementation would run the bootstrap method, get a
     * {@code CallSite} back, and link it — which requires method handles, which
     * requires most of {@code java.lang.invoke}. Instead we recognise
     * {@code StringConcatFactory} by name and perform the concatenation
     * directly. Everything else fails loudly and says what it was asked to do,
     * because silently producing the wrong answer is the one outcome a VM must
     * never have.
     */
    private void invokeDynamic(Frame frame, Instruction.Invoke insn) {
        ConstantPool pool = constantPool(frame);
        Constant.InvokeDynamic site = pool.at(insn.index(), Constant.InvokeDynamic.class);
        Constant.NameAndType nameAndType = pool.nameAndType(site.nameAndTypeIndex());
        String name = pool.utf8(nameAndType.nameIndex());
        String descriptor = pool.utf8(nameAndType.descriptorIndex());

        Attribute.BootstrapMethods table = frame.klass().classFile().bootstrapMethods()
                .orElseThrow(() -> new VmError(
                        "invokedynamic in " + frame.klass().name() + " with no BootstrapMethods attribute"));
        int bootstrapIndex = site.bootstrapMethodAttrIndex();
        if (bootstrapIndex < 0 || bootstrapIndex >= table.entries().size()) {
            throw new VmError("bootstrap method index " + bootstrapIndex + " out of range");
        }
        Attribute.BootstrapMethods.Entry bootstrap = table.entries().get(bootstrapIndex);

        Constant.MethodHandle handle = pool.at(bootstrap.methodHandleIndex(), Constant.MethodHandle.class);
        ConstantPool.Ref target = pool.ref(handle.referenceIndex());

        if (target.owner().equals(StringConcat.FACTORY)) {
            boolean withConstants = target.name().equals(StringConcat.MAKE_CONCAT_WITH_CONSTANTS);
            if (withConstants || target.name().equals(StringConcat.MAKE_CONCAT)) {
                StringConcat.apply(vm, frame, pool, descriptor, bootstrap, withConstants);
                return;
            }
        }
        throw new VmError(("invokedynamic %s%s in %s bootstraps through %s, which is not implemented "
                + "(only string concatenation is)")
                .formatted(name, descriptor, frame.method(), target));
    }

    private void invokeVirtual(Frame frame, Method resolved) {
        Object receiver = frame.peekRef(resolved.argumentSlots());
        if (receiver == null) {
            throw JavaException.nullPointer("invoke of " + resolved + " on null");
        }
        Klass runtimeKlass = klassOf(receiver);
        Method selected = runtimeKlass.findMethod(resolved.name(), resolved.descriptor())
                .orElse(resolved);
        invoke(selected, frame);
    }

    // ------------------------------------------------------------ field access

    private void pushField(Frame frame, Field field, Instance instance) {
        long bits = instance == null
                ? field.owner().getStaticPrimitive(field)
                : instance.getPrimitive(field);
        Object ref = instance == null
                ? field.owner().getStaticReference(field)
                : instance.getReference(field);

        switch (field.kind()) {
            case 'L', '[' -> frame.pushRef(ref);
            case 'J' -> frame.pushLong(bits);
            case 'D' -> frame.pushDouble(Double.longBitsToDouble(bits));
            case 'F' -> frame.pushFloat(Float.intBitsToFloat((int) bits));
            default -> frame.pushInt((int) bits);
        }
    }

    private void popField(Frame frame, Field field, Instance instance) {
        switch (field.kind()) {
            case 'L', '[' -> store(field, instance, frame.popRef());
            case 'J' -> store(field, instance, frame.popLong());
            case 'D' -> store(field, instance, Double.doubleToRawLongBits(frame.popDouble()));
            case 'F' -> store(field, instance, (long) Float.floatToRawIntBits(frame.popFloat()));
            // Narrowing on store is what makes a byte field hold a byte: the
            // operand stack only ever had an int.
            case 'B' -> store(field, instance, (long) (byte) frame.popInt());
            case 'S' -> store(field, instance, (long) (short) frame.popInt());
            case 'C' -> store(field, instance, (long) (char) frame.popInt());
            case 'Z' -> store(field, instance, frame.popInt() & 1L);
            default -> store(field, instance, (long) frame.popInt());
        }
    }

    /**
     * {@code putfield} pops the value first and the receiver second, so the null
     * check cannot happen until the value is off the stack.
     */
    private void popFieldOnInstance(Frame frame, Field field) {
        switch (field.kind()) {
            case 'L', '[' -> {
                Object value = frame.popRef();
                store(field, receiver(frame.popRef(), field), value);
            }
            case 'J' -> {
                long value = frame.popLong();
                store(field, receiver(frame.popRef(), field), value);
            }
            case 'D' -> {
                long value = Double.doubleToRawLongBits(frame.popDouble());
                store(field, receiver(frame.popRef(), field), value);
            }
            case 'F' -> {
                long value = Float.floatToRawIntBits(frame.popFloat());
                store(field, receiver(frame.popRef(), field), value);
            }
            default -> {
                int raw = frame.popInt();
                long value = switch (field.kind()) {
                    case 'B' -> (byte) raw;
                    case 'S' -> (short) raw;
                    case 'C' -> (char) raw;
                    case 'Z' -> raw & 1;
                    default -> raw;
                };
                store(field, receiver(frame.popRef(), field), value);
            }
        }
    }

    private void store(Field field, Instance instance, long value) {
        if (instance == null) {
            field.owner().setStaticPrimitive(field, value);
        } else {
            instance.setPrimitive(field, value);
        }
    }

    private void store(Field field, Instance instance, Object value) {
        if (instance == null) {
            field.owner().setStaticReference(field, value);
        } else {
            instance.setReference(field, value);
        }
    }

    // -------------------------------------------------------------- boxing

    private static char kindOf(Descriptor.Type type) {
        return switch (type) {
            case Descriptor.Type.Primitive p -> p.code();
            case Descriptor.Type.Reference ignored -> 'L';
            case Descriptor.Type.Array ignored -> '[';
        };
    }

    private void pushBoxed(Frame frame, Descriptor.Type type, Object value) {
        pushBoxed(frame, kindOf(type), value);
    }

    private void pushBoxed(Frame frame, char kind, Object value) {
        switch (kind) {
            case 'L', '[' -> frame.pushRef(value);
            case 'J' -> frame.pushLong(((Number) value).longValue());
            case 'D' -> frame.pushDouble(((Number) value).doubleValue());
            case 'F' -> frame.pushFloat(((Number) value).floatValue());
            case 'Z' -> frame.pushInt(Boolean.TRUE.equals(value) || isOne(value) ? 1 : 0);
            case 'C' -> frame.pushInt(value instanceof Character c ? c : ((Number) value).intValue());
            case 'V' -> { }
            default -> frame.pushInt(((Number) value).intValue());
        }
    }

    private static boolean isOne(Object value) {
        return value instanceof Number n && n.intValue() != 0;
    }

    private Object popBoxed(Frame frame, char kind) {
        return switch (kind) {
            case 'L', '[' -> frame.popRef();
            case 'J' -> frame.popLong();
            case 'D' -> frame.popDouble();
            case 'F' -> frame.popFloat();
            case 'Z' -> frame.popInt() != 0;
            case 'C' -> (char) frame.popInt();
            case 'B' -> (byte) frame.popInt();
            case 'S' -> (short) frame.popInt();
            case 'V' -> null;
            default -> frame.popInt();
        };
    }

    // ---------------------------------------------------------- exception table

    /** @return the handler pc, or -1 if this frame does not catch {@code e} */
    private int findHandler(Frame frame, int pc, JavaException e) {
        Method method = frame.method();
        if (!method.hasCode()) {
            return -1;
        }
        Klass thrown = e.instance() != null ? e.instance().klass() : loadQuietly(e.className());
        for (Attribute.Code.ExceptionEntry entry : method.codeAttribute().exceptionTable()) {
            if (!entry.covers(pc)) {
                continue;
            }
            if (entry.isCatchAll()) {
                return entry.handlerPc();
            }
            Klass caught = loadQuietly(catchTypeName(frame, entry.catchType()));
            if (thrown != null && caught != null && thrown.isSubclassOf(caught)) {
                return entry.handlerPc();
            }
        }
        return -1;
    }

    private String catchTypeName(Frame frame, int catchTypeIndex) {
        return constantPool(frame).className(catchTypeIndex);
    }

    /**
     * Handler search must not itself throw: we are already unwinding, and a
     * failure to load a catch type means that handler does not apply, not that
     * the program has a second problem.
     */
    private Klass loadQuietly(String internalName) {
        try {
            return vm.load(internalName);
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    /** One stack trace line: the class, the method, and the source line if we have one. */
    private static String describeFrame(Frame frame, int pc) {
        int line = frame.method().lineFor(pc);
        String where = line >= 0 ? "line " + line : "pc " + pc;
        return "%s.%s(%s)".formatted(
                frame.klass().name().replace('/', '.'), frame.method().name(), where);
    }

    /** The frames currently executing, innermost first — a live trace, not a thrown one. */
    public String formatStackTrace() {
        StringBuilder sb = new StringBuilder();
        for (Frame frame : frames) {
            sb.append("\tat ").append(describeFrame(frame, frame.pc())).append(System.lineSeparator());
        }
        return sb.toString();
    }

    /** Formats the trace an exception accumulated while unwinding. */
    public static String formatStackTrace(JavaException e) {
        StringBuilder sb = new StringBuilder();
        for (String frame : e.guestTrace()) {
            sb.append("\tat ").append(frame).append(System.lineSeparator());
        }
        return sb.toString();
    }

    /** The constant pool value {@code ldc} pushes. */
    private void loadConstant(Frame frame, int index) {
        Constant constant = constantPool(frame).at(index);
        switch (constant) {
            case Constant.IntegerConst c -> frame.pushInt(c.value());
            case Constant.FloatConst c -> frame.pushFloat(c.value());
            case Constant.LongConst c -> frame.pushLong(c.value());
            case Constant.DoubleConst c -> frame.pushDouble(c.value());
            case Constant.StringRef c -> frame.pushRef(
                    vm.internString(constantPool(frame).utf8(c.stringIndex())));
            case Constant.ClassRef c -> frame.pushRef(
                    vm.classObject(vm.load(constantPool(frame).utf8(c.nameIndex()))));
            default -> throw new VmError("ldc of an unsupported constant: " + constant);
        }
    }
}
