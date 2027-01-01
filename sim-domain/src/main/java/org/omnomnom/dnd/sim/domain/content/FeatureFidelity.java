package org.omnomnom.dnd.sim.domain.content;

import org.omnomnom.dnd.sim.domain.content.spell.SpellGrade;
import org.omnomnom.dnd.sim.domain.core.Coded;

/**
 * How much of one class or subclass feature the simulator plays, from one level on: a row of
 * {@code mechanics/feature-fidelity.tsv}, which is graded by hand.
 *
 * @param subclass null for a feature of the class
 * @param slug the seed's slug of the feature; a feature that is graded anew at a higher level has a second row with it
 * @param level the level the class gets the feature at
 * @param from the hero level this row holds from; {@code level}, or higher for a later grade
 * @param plays what the part that is played is worth in a fight; null where nothing is played or there is nothing to play
 * @param gap what the part that is missing is worth; null where nothing is missing
 * @param bias which way the gap moves a result; null where nothing is missing
 * @param with the slug of the feature that says this row's gap when the hero has both; null for a row that stands alone
 * @param shown how a test shows that the feature is played; null where nothing is played
 * @param text what of the hero is not played, in plain words; null where nothing is missing
 */
public record FeatureFidelity(
        String classSlug,
        String subclass,
        String slug,
        String name,
        int level,
        int from,
        SpellGrade grade,
        Weight plays,
        Weight gap,
        Bias bias,
        String with,
        String shown,
        String text) {

    /** The same row where no other says what it misses. */
    public FeatureFidelity standingAlone() {
        return new FeatureFidelity(classSlug, subclass, slug, name, level, from, grade, plays, gap, bias, null, shown, text);
    }

    /** What a part of a feature is worth in a fight: about five points of the win rate or more, or less. */
    public enum Weight implements Coded {
        MAIN("main"),
        SIDE("side");

        private final String code;

        Weight(String code) {
            this.code = code;
        }

        @Override
        public String code() {
            return code;
        }
    }

    /** Which way a gap moves a result. */
    public enum Bias implements Coded {
        /** The hero is weaker than at the table. */
        WEAK("weak"),
        /** The gap cuts both ways, and the text shows both. */
        UNCLEAR("unclear");

        private final String code;

        Bias(String code) {
            this.code = code;
        }

        @Override
        public String code() {
            return code;
        }
    }
}
