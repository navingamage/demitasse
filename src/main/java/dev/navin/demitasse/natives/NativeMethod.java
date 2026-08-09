package dev.navin.demitasse.natives;

import dev.navin.demitasse.runtime.Vm;

/**
 * A method implemented by the host rather than by bytecode.
 *
 * <p>Arguments arrive boxed, with the receiver at index 0 for instance methods,
 * and the return value goes back boxed ({@code null} for {@code void}). That is
 * the one place this VM boxes on purpose: natives are the boundary where the
 * guest's world meets the host's, they are called orders of magnitude less often
 * than {@code iadd}, and a pleasant signature is worth more here than a saved
 * allocation.
 */
@FunctionalInterface
public interface NativeMethod {

    /**
     * @param vm   the machine, for allocating guest objects and raising guest exceptions
     * @param args receiver first for instance methods, then the declared parameters
     * @return the return value, boxed; {@code null} for {@code void}
     */
    Object invoke(Vm vm, Object[] args);
}
