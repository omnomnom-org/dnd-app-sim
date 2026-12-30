package org.omnomnom.dnd.sim.domain.core;

import java.util.Arrays;
import java.util.function.ToDoubleFunction;

/**
 * What a function says of each of a handful of things, asked once for each: for a search that comes back to the same creatures with
 * every aim it tries, while nothing of the fight changes. The things are told apart by what they are, not by {@code equals}.
 */
public final class AskedOnce<T> implements ToDoubleFunction<T> {

    private static final int FEW = 8;

    private final ToDoubleFunction<? super T> function;
    private Object[] asked = new Object[FEW];
    private double[] answers = new double[FEW];
    private int size;

    public AskedOnce(ToDoubleFunction<? super T> function) {
        this.function = function;
    }

    @Override
    public double applyAsDouble(T thing) {
        for (int i = 0; i < size; i++) {
            if (asked[i] == thing) {
                return answers[i];
            }
        }
        double answer = function.applyAsDouble(thing);
        if (size == asked.length) {
            asked = Arrays.copyOf(asked, 2 * size);
            answers = Arrays.copyOf(answers, 2 * size);
        }
        asked[size] = thing;
        answers[size] = answer;
        size++;
        return answer;
    }
}
