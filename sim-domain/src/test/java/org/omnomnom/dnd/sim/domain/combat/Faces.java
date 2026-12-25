package org.omnomnom.dnd.sim.domain.combat;

import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.rng.LabeledRandom;
import org.omnomnom.dnd.sim.domain.rng.Rng;

/**
 * The first two d20 faces of a random stream of a {@link Skirmish}, by which a test tells how a roll was made: a plain
 * roll shows the first, one with Advantage the higher and one with Disadvantage the lower. A test makes the roll with
 * several weapons or creatures, so from several streams, since one pair of faces cannot tell all three apart.
 *
 * @param plain the first face
 * @param second the second face
 */
record Faces(int plain, int second) {

    static Faces of(String label) {
        Rng stream = new LabeledRandom(Skirmish.SEED).stream(label);
        int first = Dice.rollD20(stream);
        return new Faces(first, Dice.rollD20(stream));
    }

    int withAdvantage() {
        return Math.max(plain, second);
    }

    int withDisadvantage() {
        return Math.min(plain, second);
    }
}
