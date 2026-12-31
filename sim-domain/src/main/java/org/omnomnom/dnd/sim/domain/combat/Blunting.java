package org.omnomnom.dnd.sim.domain.combat;

import java.util.function.ToIntFunction;
import org.omnomnom.dnd.sim.domain.dice.Dice;

/**
 * A Reaction to a hit that leaves less of its damage: half of it (Uncanny Dodge), or less by what is rolled (Deflect Attacks).
 *
 * @param name what the log calls it
 * @param halves half of the damage is left, rounded down
 * @param less what is rolled and taken off the damage; null when nothing is
 */
public record Blunting(String name, boolean halves, Dice less) {

    /** Half of the damage is left. */
    public static Blunting halving(String name) {
        return new Blunting(name, true, null);
    }

    /** The damage is less by this roll. */
    public static Blunting by(String name, Dice less) {
        return new Blunting(name, false, less);
    }

    /** What is left of so much damage: never less than none, and never more, as a roll below 0 takes nothing off. */
    int leaves(int damage, ToIntFunction<Dice> roll) {
        int left = halves ? damage / 2 : damage;
        return less == null ? left : Math.max(0, left - Math.max(0, roll.applyAsInt(less)));
    }
}
