package org.omnomnom.dnd.sim.domain.content.build;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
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

    // ---- the walk with what a person named ------------------------------------------------------

    private static final ClassInfo FIGHTER_CLASS = withFeatsAt("fighter", FIGHTER);
    private static final ClassInfo WIZARD_CLASS = withFeatsAt("wizard", MOST_CLASSES);
    private static final ClassInfo CLERIC_CLASS = withFeatsAt("cleric", MOST_CLASSES);

    private static ClassInfo withFeatsAt(String slug, List<Integer> levels) {
        return new ClassInfo(slug, 8, List.of(), levels, ClassTraining.EVERYTHING, Map.of());
    }

    private static FeatChoice atLevel(int level, Feat feat, Ability... raise) {
        return new FeatChoice(feat, FeatChoice.Source.CLASS, level, List.of(raise), null, null);
    }

    private static FeatChoice other(Feat feat, Ability... raise) {
        return new FeatChoice(feat, FeatChoice.Source.OTHER, null, List.of(raise), null, null);
    }

    private static FeatChoices named(FeatChoice... feats) {
        return new FeatChoices(null, List.of(feats));
    }

    private static FeatChoices soldier(Ability... raise) {
        return new FeatChoices(new BackgroundChoice(Background.SOLDIER, List.of(raise)), List.of());
    }

    @Test
    void withNothingNamedTheWalkComesToTheSameScores() {
        AbilityScores odd = AbilityScores.of(8, 14, 14, 12, 14, 10);
        for (List<Integer> levels : List.of(MOST_CLASSES, FIGHTER, ROGUE)) {
            for (int level = 1; level <= 20; level++) {
                for (AbilityScores base : List.of(STRENGTH_FIRST, odd)) {
                    ClassInfo cleric = withFeatsAt("cleric", levels);
                    assertThat(AbilityProgression.walk(base, FeatChoices.NONE, cleric, level).scores()).as("level %s", level)
                            .isEqualTo(AbilityProgression.at(base, levels, level));
                }
            }
        }
    }

    @Test
    void aNamedBackgroundRaisesWhatWasNamedInTheShapeItWasNamed() {
        Ability s = Ability.STR;
        Ability d = Ability.DEX;
        Ability c = Ability.CON;
        for (List<Ability> raise : List.of(List.of(s, s, d), List.of(s, s, c), List.of(d, d, s), List.of(d, d, c),
                List.of(c, c, s), List.of(c, c, d), List.of(s, d, c))) {
            AbilityScores scores = AbilityProgression
                    .walk(STRENGTH_FIRST, soldier(raise.toArray(Ability[]::new)), FIGHTER_CLASS, 1).scores();
            for (Ability a : Ability.values()) {
                assertThat(scores.get(a)).as("%s of %s", a, raise)
                        .isEqualTo(STRENGTH_FIRST.get(a) + Collections.frequency(raise, a));
            }
        }
    }

    @Test
    void theStepsAreTheBackgroundThenTheFeatsOfTheClassByLevelThenTheOthers() {
        FeatChoices choices = named(other(Feat.GRAPPLER, Ability.DEX), atLevel(8, Feat.ALERT), atLevel(4, Feat.SAVAGE_ATTACKER));
        List<AbilityProgression.Step> steps = AbilityProgression.walk(STRENGTH_FIRST, choices, FIGHTER_CLASS, 12).steps();
        assertThat(steps).extracting(AbilityProgression.Step::level).containsExactly(null, 4, 6, 8, 12, null);
        assertThat(steps).extracting(AbilityProgression.Step::feat).containsExactly(null, Feat.SAVAGE_ATTACKER,
                Feat.ABILITY_SCORE_IMPROVEMENT, Feat.ALERT, Feat.ABILITY_SCORE_IMPROVEMENT, Feat.GRAPPLER);
    }

    @Test
    void aNamedFeatThatRaisesNothingIsHadInsteadOfTheIncrease() {
        AbilityProgression.Walk walk = AbilityProgression.walk(STRENGTH_FIRST, named(atLevel(4, Feat.ALERT)), WIZARD_CLASS, 4);
        assertThat(walk.scores()).isEqualTo(AbilityScores.of(17, 13, 15, 8, 12, 10));
    }

    @Test
    void aNamedIncreaseGoesWhereItWasSent() {
        FeatChoices choices = named(atLevel(4, Feat.ABILITY_SCORE_IMPROVEMENT, Ability.WIS, Ability.CHA));
        AbilityProgression.Walk walk = AbilityProgression.walk(STRENGTH_FIRST, choices, WIZARD_CLASS, 4);
        assertThat(walk.scores()).isEqualTo(AbilityScores.of(17, 13, 15, 8, 13, 11));
        assertThat(walk.steps().get(1).raised()).containsExactly(Ability.WIS, Ability.CHA);
    }

    @Test
    void equalScoresOfANamedHeroGoToTheClasssAbilityThenToConstitution() {
        // Strength, Constitution and Intelligence are all at 14.
        AbilityScores even = AbilityScores.of(14, 10, 14, 14, 10, 10);
        FeatChoices alert = named(other(Feat.ALERT));
        assertThat(AbilityProgression.walk(even, alert, WIZARD_CLASS, 1).scores())
                .isEqualTo(AbilityScores.of(14, 10, 15, 16, 10, 10));
        assertThat(AbilityProgression.walk(even, alert, CLERIC_CLASS, 1).scores())
                .isEqualTo(AbilityScores.of(15, 10, 16, 14, 10, 10));
        assertThat(AbilityProgression.at(even, MOST_CLASSES, 1)).isEqualTo(AbilityScores.of(16, 10, 15, 14, 10, 10));
    }

    @Test
    void aBoonRaisesAScoreAboveTwentyAndNeverAboveThirty() {
        FeatChoices boon = named(other(Feat.BOON_OF_FATE, Ability.STR));
        AbilityScores twenty = AbilityScores.of(20, 10, 10, 10, 10, 10);
        // Level 1 has no feat of the class, and the background goes to the scores as they stand.
        FeatChoices withBackground = new FeatChoices(new BackgroundChoice(Background.CRIMINAL,
                List.of(Ability.DEX, Ability.CON, Ability.INT)), boon.feats());
        assertThat(AbilityProgression.walk(twenty, withBackground, WIZARD_CLASS, 1).scores().get(Ability.STR)).isEqualTo(21);
        AbilityProgression.Walk full = AbilityProgression.walk(AbilityScores.of(30, 10, 10, 10, 10, 10), withBackground,
                WIZARD_CLASS, 1);
        assertThat(full.scores().get(Ability.STR)).isEqualTo(30);
        assertThat(full.steps().get(1).lost()).isEqualTo(1);
        assertThat(full.steps().get(1).raised()).isEmpty();
    }

    @Test
    void anIncreaseThatStopsAtTwentyDoesNotLowerAScoreABoonTookHigher() {
        FeatChoices choices = new FeatChoices(new BackgroundChoice(Background.CRIMINAL,
                List.of(Ability.DEX, Ability.CON, Ability.INT)),
                List.of(atLevel(19, Feat.BOON_OF_FATE, Ability.STR),
                        other(Feat.ABILITY_SCORE_IMPROVEMENT, Ability.STR, Ability.STR)));
        AbilityScores strong = AbilityScores.of(20, 10, 10, 10, 10, 10);
        AbilityProgression.Walk walk = AbilityProgression.walk(strong, choices, WIZARD_CLASS, 19);
        assertThat(walk.scores().get(Ability.STR)).isEqualTo(21);
        assertThat(walk.steps().get(walk.steps().size() - 1).lost()).isEqualTo(2);
    }

    @Test
    void whatOfANamedBackgroundDidNotFitIsCounted() {
        AbilityScores high = AbilityScores.of(19, 10, 10, 10, 10, 10);
        AbilityProgression.Step step = AbilityProgression
                .walk(high, soldier(Ability.STR, Ability.STR, Ability.DEX), FIGHTER_CLASS, 1).steps().get(0);
        assertThat(step.raised()).containsExactly(Ability.STR, Ability.DEX);
        assertThat(step.lost()).isEqualTo(1);
    }

    @ParameterizedTest
    @CsvSource({
        "barbarian, STR", "bard, CHA", "cleric, WIS", "druid, WIS", "fighter, STR", "monk, DEX",
        "paladin, STR", "ranger, DEX", "rogue, DEX", "sorcerer, CHA", "warlock, CHA", "wizard, INT"
    })
    void withScoresAllAlikeTheRulesOfAHeroWhoNamedAFeatRaiseItsMainAbilityFirst(String classSlug, Ability main) {
        ClassInfo of = new ClassInfo(classSlug, 8, List.of(), MOST_CLASSES, ClassTraining.EVERYTHING, Map.of());
        FeatChoices feats = new FeatChoices(null,
                List.of(new FeatChoice(Feat.SKILLED, FeatChoice.Source.OTHER, null, List.of(), null, null)));

        AbilityProgression.Step background = AbilityProgression
                .walk(AbilityScores.of(10, 10, 10, 10, 10, 10), feats, of, 1).steps().get(0);

        assertThat(background.raised()).containsExactly(main, main, Ability.CON);
    }

    @Test
    void aCapstoneDoesNotLowerAScoreAlreadyAboveItsMaximum() {
        ClassInfo barbarian = new ClassInfo("barbarian", 12, List.of(), List.of(), ClassTraining.EVERYTHING,
                Map.of("barbarian-primal-champion", 20));
        AbilityScores boons = AbilityScores.of(26, 10, 24, 10, 10, 10);
        assertThat(AbilityProgression.withClassFeatures(boons, barbarian, 20)).isEqualTo(AbilityScores.of(26, 10, 25, 10, 10, 10));
    }
}
