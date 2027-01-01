package org.omnomnom.dnd.sim.domain.scenario;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

/** The budget table, written a second time here: a figure changed in one place and not the other fails. */
class XpBudgetTest {

    /** Low, Moderate and High for levels 1 to 20, as the 2024 rules give them (see the caveat on {@link XpBudget}). */
    private static final int[][] TABLE = {
        {50, 75, 100}, {100, 150, 200}, {150, 225, 400}, {250, 375, 500}, {500, 750, 1100},
        {600, 1000, 1400}, {750, 1300, 1700}, {1000, 1700, 2100}, {1300, 2000, 2600}, {1600, 2300, 3100},
        {1900, 2900, 4100}, {2200, 3700, 4700}, {2600, 4200, 5400}, {2900, 4900, 6200}, {3300, 5400, 7800},
        {3800, 6100, 9800}, {4500, 7200, 11700}, {5000, 8700, 14200}, {5500, 10700, 17200}, {6400, 13200, 22000}
    };

    @Test
    void everyRowIsTheTable() {
        assertThat(TABLE).hasNumberOfRows(XpBudget.MAX_LEVEL);
        for (int level = 1; level <= 20; level++) {
            assertThat(new int[] {
                XpBudget.perCharacter(level, Difficulty.LOW), XpBudget.perCharacter(level, Difficulty.MODERATE),
                XpBudget.perCharacter(level, Difficulty.HIGH)
            }).as("level %d", level).containsExactly(TABLE[level - 1]);
        }
    }

    @Test
    void theCellsCheckedAgainstPublicWriteUpsOfTheRules() {
        assertThat(XpBudget.perCharacter(3, Difficulty.LOW)).isEqualTo(150);
        assertThat(XpBudget.perCharacter(3, Difficulty.MODERATE)).isEqualTo(225);
        assertThat(XpBudget.perCharacter(5, Difficulty.MODERATE)).isEqualTo(750);
        assertThat(XpBudget.perCharacter(5, Difficulty.HIGH)).isEqualTo(1100);
        assertThat(XpBudget.of(11, Difficulty.HIGH, 4)).isEqualTo(16_400);
        assertThat(XpBudget.of(17, Difficulty.HIGH, 4)).isEqualTo(46_800);
        assertThat(XpBudget.perCharacter(20, Difficulty.HIGH)).isEqualTo(22_000);
    }

    @Test
    void easyIsHalfOfLowRoundedDownAndIsTheLowestStep() {
        for (int level = 1; level <= 20; level++) {
            assertThat(XpBudget.perCharacter(level, Difficulty.EASY)).as("level %d", level).isEqualTo(TABLE[level - 1][0] / 2);
        }
        assertThat(XpBudget.perCharacter(1, Difficulty.EASY)).isEqualTo(25);
        assertThat(XpBudget.perCharacter(3, Difficulty.EASY)).isEqualTo(75);
        assertThat(Difficulty.values())
                .containsExactly(Difficulty.EASY, Difficulty.LOW, Difficulty.MODERATE, Difficulty.HIGH, Difficulty.ABOVE_HIGH);
        assertThat(Difficulty.EASY.below()).isEmpty();
        assertThat(Difficulty.LOW.below()).contains(Difficulty.EASY);
        assertThat(Difficulty.MODERATE.below()).contains(Difficulty.LOW);
        assertThat(Difficulty.HIGH.below()).contains(Difficulty.MODERATE);
    }

    @Test
    void aboveHighIsAQuarterMoreThanHighAndIsTheHighestStep() {
        for (int level = 1; level <= 20; level++) {
            assertThat(XpBudget.perCharacter(level, Difficulty.ABOVE_HIGH)).as("level %d", level).isEqualTo(TABLE[level - 1][2] * 5 / 4);
        }
        assertThat(XpBudget.perCharacter(1, Difficulty.ABOVE_HIGH)).isEqualTo(125);
        assertThat(XpBudget.perCharacter(5, Difficulty.ABOVE_HIGH)).isEqualTo(1_375);
        assertThat(XpBudget.perCharacter(11, Difficulty.ABOVE_HIGH)).isEqualTo(5_125);
        assertThat(XpBudget.perCharacter(17, Difficulty.ABOVE_HIGH)).isEqualTo(14_625);
        assertThat(Difficulty.ABOVE_HIGH.code()).isEqualTo(EncounterDifficulty.Rating.ABOVE_HIGH.code());
        assertThat(Difficulty.ABOVE_HIGH.below()).contains(Difficulty.HIGH);
    }

    @Test
    void theBudgetOfAnEncounterIsTheFigureTimesThePartySize() {
        assertThat(XpBudget.of(5, Difficulty.LOW, 1)).isEqualTo(500);
        assertThat(XpBudget.of(5, Difficulty.LOW, 6)).isEqualTo(3000);
        assertThat(XpBudget.of(17, Difficulty.EASY, 3)).isEqualTo(6750);
    }

    @Test
    void levelsOutsideTheTableAndEmptyPartiesAreRefused() {
        assertThatThrownBy(() -> XpBudget.perCharacter(0, Difficulty.LOW)).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("level 0");
        assertThatThrownBy(() -> XpBudget.perCharacter(21, Difficulty.LOW)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> XpBudget.of(5, Difficulty.LOW, 0)).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("party");
    }

    @Test
    void theRotationOfADifficultyIsItsOwnNumberAndNotItsPlaceInTheOrder() {
        // Easy was added below Low and Above High on top without moving which monster the other three take.
        assertThat(Difficulty.LOW.rotation()).isZero();
        assertThat(Difficulty.MODERATE.rotation()).isEqualTo(1);
        assertThat(Difficulty.HIGH.rotation()).isEqualTo(2);
        assertThat(Difficulty.EASY.rotation()).isEqualTo(3);
        assertThat(Difficulty.ABOVE_HIGH.rotation()).isEqualTo(4);
    }
}
