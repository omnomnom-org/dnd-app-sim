package org.omnomnom.dnd.sim.domain.dice;

import org.omnomnom.dnd.sim.domain.rng.Rng;

/**
 * A dice term: {@code count}d{@code sides} plus a flat {@code bonus}, with the roll and closed-form expected
 * value helpers from the TypeScript {@code dice.ts}. Every roll draws from a named {@link Rng} stream, so the
 * common-random-numbers guarantee carries through.
 *
 * <p>A flat amount is represented as {@code Dice.of(0, 1, amount)}.
 */
public record Dice(int count, int sides, int bonus) {

    public static Dice of(int count, int sides) {
        return new Dice(count, sides, 0);
    }

    public static Dice of(int count, int sides, int bonus) {
        return new Dice(count, sides, bonus);
    }

    /** Rolls this term: {@code count} dice of {@code sides} faces, plus the bonus. */
    public int roll(Rng rng) {
        return rollDice(rng, count, sides) + bonus;
    }

    /**
     * Rolls this term, counting every die that shows less than {@code minimumFace} as {@code minimumFace} (Great
     * Weapon Fighting treats a 1 or a 2 as a 3). It draws exactly what {@link #roll(Rng)} draws, in the same order.
     */
    public int roll(Rng rng, int minimumFace) {
        int total = bonus;
        for (int i = 0; i < count; i++) {
            total += Math.max(minimumFace, rollDie(rng, sides));
        }
        return total;
    }

    /** Expected value of this term. */
    public double mean() {
        return count * meanDie(sides) + bonus;
    }

    /** The same dice with the flat bonus dropped (used for the extra dice on a critical hit). */
    public Dice withoutBonus() {
        return new Dice(count, sides, 0);
    }

    /** Rolls one die of {@code sides} faces: an integer in [1, sides]. */
    public static int rollDie(Rng rng, int sides) {
        if (sides < 1) {
            throw new IllegalArgumentException("sides must be a positive integer, got " + sides);
        }
        return 1 + (int) Math.floor(rng.next() * sides);
    }

    /** Rolls {@code count}d{@code sides} and sums them (no bonus). */
    public static int rollDice(Rng rng, int count, int sides) {
        if (count < 0) {
            throw new IllegalArgumentException("count must be a non-negative integer, got " + count);
        }
        int total = 0;
        for (int i = 0; i < count; i++) {
            total += rollDie(rng, sides);
        }
        return total;
    }

    /**
     * The faces of one d20 roll: the one that counts and, of a roll with Advantage or Disadvantage, the one that does not. A roll
     * with neither has one die, which is both.
     */
    public record Faces(int counted, int other) {}

    /**
     * Rolls a d20 under (dis)advantage. Advantage keeps the higher of two rolls, disadvantage the lower. The raw
     * die face is returned; crit and modifier handling belong to the attack resolver.
     */
    public static int rollD20(Rng rng, Advantage adv) {
        return rollD20Faces(rng, adv, false).counted();
    }

    /**
     * The same for a roller who rolls a 1 again and uses the new face (Luck): a die that shows a 1 is rolled once more on
     * the same stream, and of two dice only one of them.
     */
    public static int rollD20(Rng rng, Advantage adv, boolean rerollsOnes) {
        return rollD20Faces(rng, adv, rerollsOnes).counted();
    }

    /** The same roll with the die that does not count, for whoever may roll one of the two again. */
    public static Faces rollD20Faces(Rng rng, Advantage adv, boolean rerollsOnes) {
        int a = rollDie(rng, 20);
        if (adv == Advantage.NORMAL) {
            int only = rerollsOnes && a == 1 ? rollDie(rng, 20) : a;
            return new Faces(only, only);
        }
        int b = rollDie(rng, 20);
        if (rerollsOnes && a == 1) {
            a = rollDie(rng, 20);
        } else if (rerollsOnes && b == 1) {
            b = rollDie(rng, 20);
        }
        int high = Math.max(a, b);
        int low = Math.min(a, b);
        return adv == Advantage.ADVANTAGE ? new Faces(high, low) : new Faces(low, high);
    }

    /** Rolls a d20 with no (dis)advantage. */
    public static int rollD20(Rng rng) {
        return rollD20(rng, Advantage.NORMAL);
    }

    /** Expected value of a single die of {@code sides} faces: (sides + 1) / 2. */
    public static double meanDie(int sides) {
        return (sides + 1) / 2.0;
    }

    /** Expected value of a d20 face under (dis)advantage. */
    public static double meanD20(Advantage adv) {
        // E[max] = sum_{k=1..20} k*(2k-1)/400 = 13.825; E[min] = 7.175 by symmetry.
        return switch (adv) {
            case ADVANTAGE -> 13.825;
            case DISADVANTAGE -> 7.175;
            case NORMAL -> 10.5;
        };
    }

    /**
     * The same for a roller who rolls a 1 again and uses the new face ({@link #rollD20(Rng, Advantage, boolean)}). A target
     * that every face reaches is reached.
     */
    public static double chanceToHit(int target, Advantage adv, boolean rerollsOnes) {
        double without = chanceToHit(target, adv);
        if (!rerollsOnes || target <= 1) {
            return without;
        }
        // The share of the faces of one die that miss, and the share a single face has.
        double miss = Math.min(target - 1, 20) / 20.0;
        double face = 1 / 20.0;
        return switch (adv) {
            case NORMAL -> without * (1 + face);
            // Both dice miss with a 1 among them, and the new face of that one reaches the target.
            case ADVANTAGE -> without + (miss * miss - (miss - face) * (miss - face)) * (1 - miss);
            // Exactly one die shows a 1, the other reaches the target, and so does the new face.
            case DISADVANTAGE -> without + 2 * face * (1 - miss) * (1 - miss);
        };
    }

    /**
     * Probability that a d20 roll meets or beats {@code target} (the number needed on the die face), under
     * (dis)advantage, clamped to [0, 1]. This is the raw face probability; the attack resolver layers the nat-1
     * and nat-20 rules on top.
     */
    public static double chanceToHit(int target, Advantage adv) {
        int need = Math.clamp(target, 1, 21);
        double p = (21 - need) / 20.0;
        return switch (adv) {
            case ADVANTAGE -> 1 - (1 - p) * (1 - p);
            case DISADVANTAGE -> p * p;
            case NORMAL -> p;
        };
    }

    public static double chanceToHit(int target) {
        return chanceToHit(target, Advantage.NORMAL);
    }
}
