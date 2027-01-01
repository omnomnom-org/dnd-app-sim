package org.omnomnom.dnd.sim.application.encounter;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;

/** Which fight of each step a {@link Story} names: the one nearest to the middle of its step. */
class StoryExamplesTest {

    private static final Story.HpMax MAX = new Story.HpMax(100, 400);
    private static final long SEED = 9;

    private static List<Story.Example> told(int[]... fights) {
        StoryExamples examples = new StoryExamples();
        for (int[] fight : fights) {
            examples.add(fight[0], fight[1], fight[2], fight[3]);
        }
        return examples.told(SEED, MAX);
    }

    private static int[] fight(int step, int rounds, int party, int monsters) {
        return new int[] {step, rounds, party, monsters};
    }

    private static Story.Example run(int step, int run, int rounds) {
        return new Story.Example(step, SEED, run, rounds);
    }

    @Test
    void eachStepThatOccurredHasOneInTheOrderOfTheSteps() {
        assertThat(told(fight(4, 3, 0, 10), fight(0, 2, 100, 0))).containsExactly(run(0, 1, 2), run(4, 0, 3));
    }

    @Test
    void theOneInTheMiddleOfTheRounds() {
        assertThat(told(fight(0, 2, 50, 0), fight(0, 9, 50, 0), fight(0, 4, 50, 0))).containsExactly(run(0, 2, 4));
    }

    @Test
    void theOneInTheMiddleOfTheHitPointsOfEachSide() {
        assertThat(told(fight(4, 3, 0, 10), fight(4, 3, 0, 390), fight(4, 3, 0, 200))).containsExactly(run(4, 2, 3));
        assertThat(told(fight(0, 3, 5, 0), fight(0, 3, 95, 0), fight(0, 3, 40, 0))).containsExactly(run(0, 2, 3));
    }

    /** Between two and four rounds the median is three: a quarter of it apart weighs more than a fifth of the party. */
    @Test
    void theRoundsAreAShareOfTheirMedianAndTheHitPointsAShareOfTheMaximum() {
        assertThat(told(
                        fight(0, 4, 50, 0), fight(0, 4, 50, 0), fight(0, 3, 70, 0), fight(0, 2, 50, 0), fight(0, 2, 50, 0)))
                .containsExactly(run(0, 2, 3));
        // The same twenty Hit Points are a twentieth of the monsters' four hundred and a fifth of the party's hundred.
        assertThat(told(fight(1, 5, 30, 200), fight(1, 5, 70, 200), fight(1, 5, 50, 180), fight(1, 5, 50, 220)))
                .containsExactly(run(1, 2, 5));
    }

    /** One round of ten is a tenth: less apart than twenty of the party's hundred Hit Points. */
    @Test
    void aRoundWeighsLessTheLongerTheStepsFightsAre() {
        assertThat(told(fight(0, 9, 50, 0), fight(0, 11, 50, 0), fight(0, 10, 70, 0), fight(0, 10, 30, 0)))
                .containsExactly(run(0, 0, 9));
    }

    @Test
    void ofTwoAsNearTheFirstRun() {
        assertThat(told(fight(0, 2, 50, 0), fight(0, 4, 50, 0))).containsExactly(run(0, 0, 2));
        assertThat(told(fight(0, 4, 50, 0), fight(0, 2, 50, 0))).containsExactly(run(0, 0, 4));
    }

    @Test
    void aStepWhoseFightsAreAllAlikeNamesItsFirst() {
        assertThat(told(fight(4, 1, 0, 400), fight(0, 2, 10, 0), fight(0, 2, 10, 0))).containsExactly(run(0, 1, 2), run(4, 0, 1));
    }
}
