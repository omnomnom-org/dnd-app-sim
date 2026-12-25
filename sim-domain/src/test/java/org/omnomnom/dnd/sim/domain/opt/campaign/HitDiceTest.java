package org.omnomnom.dnd.sim.domain.opt.campaign;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.CombatantSpec;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.rng.LabeledRandom;
import org.omnomnom.dnd.sim.domain.rng.Rng;

/** When a hero spends a Hit Die at a Short Rest, and what it gives. */
class HitDiceTest {

    private static final int MAX_HP = 100;

    /** A hero of level 5 with this Constitution that misses so many Hit Points. */
    private static Combatant hero(int constitution, int missing) {
        Combatant hero = new Combatant(CombatantSpec.builder(
                "hero", "Hero", Side.PARTY, 5, AbilityScores.of(10, 10, constitution, 10, 10, 10), 10, MAX_HP).build());
        hero.takeDamage(missing);
        return hero;
    }

    /** A stream on which every die shows its highest face (or its lowest). */
    private static Rng always(boolean highest) {
        return () -> highest ? 0.999999 : 0;
    }

    private static Rng stream() {
        return new LabeledRandom(1).stream("hero:hit-dice");
    }

    /**
     * With a d10 and a Constitution modifier of +2 a die gives 7.5 on average: a hero that misses 7 keeps it, one that misses 8
     * spends it. A modifier of -5 leaves a d6 at -1.5 on average, and a die gives 1 at the least.
     */
    @ParameterizedTest
    @CsvSource({
        "10, 14, 7, 0", "10, 14, 8, 1",
        "12, 10, 6, 0", "12, 10, 7, 1",
        "8, 13, 5, 0", "8, 13, 6, 1",
        "6, 1, 0, 0", "6, 1, 1, 1",
        "6, 8, 2, 0", "6, 8, 3, 1"
    })
    void aDieIsSpentWhenItsAverageIsMissing(int sides, int constitution, int missing, int spent) {
        Combatant hero = hero(constitution, missing);
        HitDice dice = new HitDice(1, sides, always(true));
        dice.spendOn(hero);
        assertThat(1 - dice.left()).isEqualTo(spent);
    }

    /** Temporary Hit Points are no health: a hero that misses 20 spends its dice, whatever stands before what it has left. */
    @Test
    void temporaryHitPointsAreNoReasonToKeepADie() {
        Combatant hero = hero(10, 20);
        hero.grantTempHp(30);
        HitDice dice = new HitDice(5, 8, always(true));
        dice.spendOn(hero);
        assertThat(dice.left()).as("8, 8, and at 4 below its maximum it stops").isEqualTo(3);
        assertThat(List.of(hero.hp(), hero.tempHp())).containsExactly(MAX_HP - 4, 30);
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 8, 10, 20})
    void aHeroAtFullHealthSpendsNone(int constitution) {
        Combatant hero = hero(constitution, 0);
        for (int sides : new int[] {6, 8, 10, 12}) {
            HitDice dice = new HitDice(5, sides, stream());
            dice.spendOn(hero);
            assertThat(dice.left()).as("d%d", sides).isEqualTo(5);
        }
    }

    @Test
    void aDieGivesWhatItShowsAndTheConstitutionModifier() {
        Combatant hero = hero(16, 90);
        Rng sameStream = stream();
        int first = Dice.rollDie(sameStream, 8);
        int second = Dice.rollDie(sameStream, 8);

        new HitDice(2, 8, stream()).spendOn(hero);

        assertThat(hero.hp()).isEqualTo(10 + first + 3 + second + 3);
    }

    /** The dice of a hero that has lost its Constitution bonus: a 1 with a modifier of -5 is still a Hit Point. */
    @Test
    void aDieGivesOneHitPointAtTheLeast() {
        Combatant hero = hero(1, 50);
        new HitDice(3, 12, always(false)).spendOn(hero);
        assertThat(hero.hp()).isEqualTo(50 + 3);
        Combatant lucky = hero(1, 50);
        new HitDice(3, 12, always(true)).spendOn(lucky);
        assertThat(lucky.hp()).isEqualTo(50 + 3 * (12 - 5));
    }

    @Test
    void theDiceGoAroundOnceADay() {
        HitDice dice = new HitDice(5, 8, always(false));
        Combatant hero = hero(10, 90);
        dice.spendOn(hero);
        assertThat(hero.hp()).as("five dice, each a 1").isEqualTo(10 + 5);
        assertThat(dice.left()).isZero();
        dice.spendOn(hero);
        assertThat(hero.hp()).as("the next rest").isEqualTo(10 + 5);
    }

    @Test
    void whatIsNotNeededIsLeftForTheNextRest() {
        HitDice dice = new HitDice(5, 8, always(true));
        Combatant hero = hero(10, 20);
        dice.spendOn(hero); // 8, 8, and at 4 below its maximum it stops: 4.5 on average
        assertThat(hero.hp()).isEqualTo(MAX_HP - 4);
        assertThat(dice.left()).isEqualTo(3);
        hero.takeDamage(1);
        dice.spendOn(hero);
        assertThat(hero.hp()).as("no more than its maximum").isEqualTo(MAX_HP);
        assertThat(dice.left()).isEqualTo(2);
    }

    @Test
    void aHeroThatFellGetsUpAgain() {
        Combatant hero = hero(10, MAX_HP);
        assertThat(hero.isConscious()).isFalse();
        new HitDice(1, 8, always(false)).spendOn(hero);
        assertThat(List.of(hero.hp(), hero.deathFailures())).containsExactly(1, 0);
        assertThat(hero.isConscious()).isTrue();
    }
}
