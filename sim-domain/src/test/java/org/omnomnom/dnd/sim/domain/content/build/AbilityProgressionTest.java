package org.omnomnom.dnd.sim.domain.content.build;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.omnomnom.dnd.sim.domain.content.ClassInfo;
import org.omnomnom.dnd.sim.domain.content.ClassTraining;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;

/** The background and the Ability Score Improvements every hero gets, as a fixed function of its scores and level. */
class AbilityProgressionTest {

    private static final List<Integer> MOST_CLASSES = List.of(4, 8, 12, 16, 19);
    private static final List<Integer> FIGHTER = List.of(4, 6, 8, 12, 14, 16, 19);
    private static final List<Integer> ROGUE = List.of(4, 8, 10, 12, 16, 19);

    private static final AbilityScores STRENGTH_FIRST = AbilityScores.of(15, 13, 14, 8, 12, 10);

    @Test
    void theBackgroundAddsTwoToTheHighestAndOneToTheSecondHighest() {
        AbilityScores at = AbilityProgression.at(STRENGTH_FIRST, MOST_CLASSES, 1);
        assertThat(at).isEqualTo(AbilityScores.of(17, 13, 15, 8, 12, 10));
    }

    @Test
    void nothingIsAddedBetweenFeatLevels() {
        assertThat(AbilityProgression.at(STRENGTH_FIRST, MOST_CLASSES, 3)).isEqualTo(AbilityProgression.at(STRENGTH_FIRST, MOST_CLASSES, 1));
        assertThat(AbilityProgression.at(STRENGTH_FIRST, MOST_CLASSES, 7)).isEqualTo(AbilityProgression.at(STRENGTH_FIRST, MOST_CLASSES, 4));
    }

    @Test
    void anIncreaseAddsTwoToTheHighestScoreBelowTwenty() {
        assertThat(AbilityProgression.at(STRENGTH_FIRST, MOST_CLASSES, 4)).isEqualTo(AbilityScores.of(19, 13, 15, 8, 12, 10));
    }

    @Test
    void atNineteenAnIncreaseIsSplitWithTheNextHighest() {
        assertThat(AbilityProgression.at(STRENGTH_FIRST, MOST_CLASSES, 8)).isEqualTo(AbilityScores.of(20, 13, 16, 8, 12, 10));
    }

    @Test
    void theScheduleOfAnOrdinaryClassThroughLevelNineteen() {
        assertThat(AbilityProgression.at(STRENGTH_FIRST, MOST_CLASSES, 11)).isEqualTo(AbilityScores.of(20, 13, 16, 8, 12, 10));
        assertThat(AbilityProgression.at(STRENGTH_FIRST, MOST_CLASSES, 12)).isEqualTo(AbilityScores.of(20, 13, 18, 8, 12, 10));
        assertThat(AbilityProgression.at(STRENGTH_FIRST, MOST_CLASSES, 17)).isEqualTo(AbilityScores.of(20, 13, 20, 8, 12, 10));
        // Level 19 stands for the Epic Boon: one more increase, on the third score now that two are at 20.
        assertThat(AbilityProgression.at(STRENGTH_FIRST, MOST_CLASSES, 19)).isEqualTo(AbilityScores.of(20, 15, 20, 8, 12, 10));
    }

    @Test
    void theFightersTwoExtraFeatsAndTheRoguesOneComeAtTheirLevels() {
        assertThat(AbilityProgression.at(STRENGTH_FIRST, FIGHTER, 6)).isEqualTo(AbilityScores.of(20, 13, 16, 8, 12, 10));
        assertThat(AbilityProgression.at(STRENGTH_FIRST, FIGHTER, 11)).isEqualTo(AbilityScores.of(20, 13, 18, 8, 12, 10));
        assertThat(AbilityProgression.at(STRENGTH_FIRST, FIGHTER, 17)).isEqualTo(AbilityScores.of(20, 17, 20, 8, 12, 10));
        assertThat(AbilityProgression.at(STRENGTH_FIRST, ROGUE, 9)).isEqualTo(AbilityScores.of(20, 13, 16, 8, 12, 10));
        assertThat(AbilityProgression.at(STRENGTH_FIRST, ROGUE, 10)).isEqualTo(AbilityScores.of(20, 13, 18, 8, 12, 10));
    }

    @Test
    void noScoreEverExceedsTwenty() {
        AbilityScores high = AbilityScores.of(19, 19, 19, 19, 19, 19);
        AbilityScores at = AbilityProgression.at(high, FIGHTER, 20);
        for (Ability a : Ability.values()) {
            assertThat(at.get(a)).as(a.code()).isEqualTo(20);
        }
        assertThat(AbilityProgression.at(AbilityScores.of(20, 20, 20, 20, 20, 20), FIGHTER, 20)).isEqualTo(AbilityScores.of(20, 20, 20, 20, 20, 20));
    }

    @Test
    void primalChampionAndBodyAndMindAddFourToTwoScoresAndStopAtTwentyFive() {
        ClassInfo barbarian = new ClassInfo("barbarian", 12, List.of(), List.of(), ClassTraining.EVERYTHING,
                Map.of("barbarian-primal-champion", 20));
        ClassInfo monk = new ClassInfo("monk", 8, List.of(), List.of(), ClassTraining.EVERYTHING, Map.of("monk-body-and-mind", 20));
        AbilityScores scores = AbilityScores.of(23, 20, 20, 8, 22, 10);

        assertThat(AbilityProgression.withClassFeatures(scores, barbarian, 19)).isEqualTo(scores);
        assertThat(AbilityProgression.withClassFeatures(scores, barbarian, 20))
                .isEqualTo(AbilityScores.of(25, 20, 24, 8, 22, 10));
        assertThat(AbilityProgression.withClassFeatures(scores, monk, 20)).isEqualTo(AbilityScores.of(23, 24, 20, 8, 25, 10));
    }

    @Test
    void equalScoresAreRaisedInTheOrderABuildAssignsThem() {
        // Strength before Dexterity before Constitution, and so on.
        assertThat(AbilityProgression.at(AbilityScores.allTens(), List.of(), 1)).isEqualTo(AbilityScores.of(12, 11, 10, 10, 10, 10));
        assertThat(AbilityProgression.at(AbilityScores.of(8, 14, 10, 14, 10, 14), List.of(4), 4)).isEqualTo(AbilityScores.of(8, 18, 10, 15, 10, 14));
    }

    @Test
    void aClassWithoutFeatLevelsStillGetsItsBackground() {
        assertThat(AbilityProgression.at(STRENGTH_FIRST, List.of(), 20)).isEqualTo(AbilityScores.of(17, 13, 15, 8, 12, 10));
    }

    /** The order of equal scores never decides anything for a standard array: no two scores below 20 are ever equal. */
    @Test
    void underTheStandardArrayNoTwoScoresBelowTwentyAreEverEqual() {
        int[] array = {15, 14, 13, 12, 10, 8};
        List<int[]> permutations = new ArrayList<>();
        permute(array, 0, permutations);
        assertThat(permutations).hasSize(720);
        for (int[] p : permutations) {
            AbilityScores base = AbilityScores.of(p[0], p[1], p[2], p[3], p[4], p[5]);
            for (List<Integer> featLevels : List.of(MOST_CLASSES, FIGHTER, ROGUE)) {
                for (int l = 1; l <= 20; l++) {
                    int level = l;
                    AbilityScores at = AbilityProgression.at(base, featLevels, level);
                    List<Integer> below = new ArrayList<>();
                    int total = 0;
                    for (Ability a : Ability.values()) {
                        total += at.get(a);
                        if (at.get(a) < 20) {
                            below.add(at.get(a));
                        }
                    }
                    assertThat(below).as("%s at level %d", base, level).doesNotHaveDuplicates();
                    // 72 in the array, 3 from the background, 2 for each feat level reached.
                    long feats = featLevels.stream().filter(featLevel -> featLevel <= level).count();
                    assertThat(total).isEqualTo(72 + 3 + 2 * (int) feats);
                }
            }
        }
    }

    private static void permute(int[] a, int from, List<int[]> out) {
        if (from == a.length) {
            out.add(a.clone());
            return;
        }
        for (int i = from; i < a.length; i++) {
            swap(a, from, i);
            permute(a, from + 1, out);
            swap(a, from, i);
        }
    }

    private static void swap(int[] a, int i, int j) {
        int t = a[i];
        a[i] = a[j];
        a[j] = t;
    }
}
