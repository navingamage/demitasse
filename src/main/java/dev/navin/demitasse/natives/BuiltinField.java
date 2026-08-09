package dev.navin.demitasse.natives;

import dev.navin.demitasse.runtime.Vm;

import java.util.function.Function;

/**
 * A static field on a built-in class, with the value it holds from startup.
 *
 * <p>{@code System.out} is the motivating case: the guest reaches it with an
 * ordinary {@code getstatic}, which means it has to be a real field on a real
 * class, even though nothing about it comes from a class file.
 */
public record BuiltinField(String owner,
                           String name,
                           String descriptor,
                           Function<Vm, Object> initialValue) {
}
