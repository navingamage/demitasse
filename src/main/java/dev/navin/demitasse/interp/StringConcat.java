package dev.navin.demitasse.interp;

import dev.navin.demitasse.classfile.Attribute;
import dev.navin.demitasse.classfile.Constant;
import dev.navin.demitasse.classfile.ConstantPool;
import dev.navin.demitasse.classfile.Descriptor;
import dev.navin.demitasse.runtime.Frame;
import dev.navin.demitasse.runtime.Vm;
import dev.navin.demitasse.runtime.VmError;

import java.util.ArrayList;
import java.util.List;

/**
 * The one {@code invokedynamic} bootstrap this VM understands:
 * {@code StringConcatFactory.makeConcatWithConstants}.
 *
 * <p>Since Java 9, {@code "a" + b} is not a {@code StringBuilder} chain in the
 * bytecode — it is a single {@code invokedynamic} whose bootstrap returns a
 * call site that knows how to splice the arguments together. Implementing
 * {@code invokedynamic} in general means implementing method handles, which is
 * a project of its own. Implementing <em>this</em> bootstrap means reading the
 * recipe string and doing the splice ourselves, which is a hundred lines and
 * makes almost every real program runnable.
 *
 * <p>The recipe (the JDK's {@code StringConcatFactory} contract) is a string
 * in which U+0001 means "the next dynamic argument goes here" and U+0002
 * means "the next constant from the bootstrap's static arguments goes here".
 * Every other character is a literal.
 *
 * <p>This is a deliberate, documented shortcut rather than a general
 * implementation: a class using {@code invokedynamic} for lambdas or pattern
 * matching will still fail, and it will say so.
 */
final class StringConcat {

    static final String FACTORY = "java/lang/invoke/StringConcatFactory";
    static final String MAKE_CONCAT_WITH_CONSTANTS = "makeConcatWithConstants";
    static final String MAKE_CONCAT = "makeConcat";

    private static final char ARGUMENT = '\u0001';
    private static final char CONSTANT = '\u0002';

    /**
     * Pops the call site's arguments off {@code frame} and pushes the joined
     * string.
     *
     * @param callSiteDescriptor the {@code NameAndType} descriptor of the indy site
     * @param bootstrap          the {@code BootstrapMethods} entry it names
     */
    static void apply(Vm vm, Frame frame, ConstantPool pool, String callSiteDescriptor,
                      Attribute.BootstrapMethods.Entry bootstrap, boolean withConstants) {

        List<Descriptor.Type> parameters = Descriptor.parseMethod(callSiteDescriptor).parameters();

        // Arguments are on the stack in declaration order, so they come off backwards.
        String[] arguments = new String[parameters.size()];
        for (int i = parameters.size() - 1; i >= 0; i--) {
            arguments[i] = pop(vm, frame, parameters.get(i));
        }

        List<Integer> staticArguments = bootstrap.argumentIndexes();
        String recipe;
        List<String> constants;
        if (withConstants) {
            if (staticArguments.isEmpty()) {
                throw new VmError(MAKE_CONCAT_WITH_CONSTANTS + " bootstrap has no recipe");
            }
            recipe = constantText(vm, pool, staticArguments.get(0));
            constants = new ArrayList<>();
            for (int i = 1; i < staticArguments.size(); i++) {
                constants.add(constantText(vm, pool, staticArguments.get(i)));
            }
        } else {
            // makeConcat has no recipe: it is just every argument, in order.
            recipe = String.valueOf(ARGUMENT).repeat(parameters.size());
            constants = List.of();
        }

        frame.pushRef(vm.newStringUninterned(splice(recipe, arguments, constants)));
    }

    private static String splice(String recipe, String[] arguments, List<String> constants) {
        StringBuilder sb = new StringBuilder(recipe.length() + 16 * arguments.length);
        int nextArgument = 0;
        int nextConstant = 0;
        for (int i = 0; i < recipe.length(); i++) {
            char c = recipe.charAt(i);
            switch (c) {
                case ARGUMENT -> {
                    if (nextArgument >= arguments.length) {
                        throw new VmError("concat recipe wants more arguments than the call site has");
                    }
                    sb.append(arguments[nextArgument++]);
                }
                case CONSTANT -> {
                    if (nextConstant >= constants.size()) {
                        throw new VmError("concat recipe wants more constants than the bootstrap has");
                    }
                    sb.append(constants.get(nextConstant++));
                }
                default -> sb.append(c);
            }
        }
        return sb.toString();
    }

    /** Renders one call site argument the way {@code String.valueOf} would. */
    private static String pop(Vm vm, Frame frame, Descriptor.Type type) {
        return switch (type) {
            case Descriptor.Type.Primitive p -> switch (p) {
                case LONG -> String.valueOf(frame.popLong());
                case DOUBLE -> String.valueOf(frame.popDouble());
                case FLOAT -> String.valueOf(frame.popFloat());
                case BOOLEAN -> String.valueOf(frame.popInt() != 0);
                case CHAR -> String.valueOf((char) frame.popInt());
                case BYTE, SHORT, INT -> String.valueOf(frame.popInt());
                case VOID -> throw new VmError("void argument in a concat call site");
            };
            case Descriptor.Type.Reference ignored -> vm.describe(frame.popRef());
            case Descriptor.Type.Array ignored -> vm.describe(frame.popRef());
        };
    }

    private static String constantText(Vm vm, ConstantPool pool, int index) {
        Constant constant = pool.at(index);
        return switch (constant) {
            case Constant.StringRef s -> pool.utf8(s.stringIndex());
            case Constant.Utf8 u -> u.value();
            case Constant.IntegerConst i -> String.valueOf(i.value());
            case Constant.LongConst l -> String.valueOf(l.value());
            case Constant.FloatConst f -> String.valueOf(f.value());
            case Constant.DoubleConst d -> String.valueOf(d.value());
            default -> throw new VmError("unsupported concat constant: " + constant);
        };
    }

    private StringConcat() {
    }
}
