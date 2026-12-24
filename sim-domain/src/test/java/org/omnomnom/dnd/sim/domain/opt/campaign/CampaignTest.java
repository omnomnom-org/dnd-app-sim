package org.omnomnom.dnd.sim.domain.opt.campaign;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.omnomnom.dnd.sim.domain.combat.AttackKind;
import org.omnomnom.dnd.sim.domain.combat.AttackProfile;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.CombatantSpec;
import org.omnomnom.dnd.sim.domain.combat.Conditions;
import org.omnomnom.dnd.sim.domain.combat.Encounter;
import org.omnomnom.dnd.sim.domain.combat.Limits;
import org.omnomnom.dnd.sim.domain.combat.Rider;
import org.omnomnom.dnd.sim.domain.combat.TurnPolicy;
import org.omnomnom.dnd.sim.domain.combat.event.EventSink;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.grid.Grid;
import org.omnomnom.dnd.sim.domain.rng.LabeledRandom;
import org.omnomnom.dnd.sim.domain.scenario.Difficulty;
import org.omnomnom.dnd.sim.domain.scenario.Scenario;
import org.omnomnom.dnd.sim.domain.scenario.Shape;

/** What a short rest gives back between the fights of an adventuring day, and what it takes away. */
class CampaignTest {

    /** A hero that a monster has just bitten: it lies Prone, is held and is Poisoned for a moment that has not come. */
    private static Combatant bitten() {
        AttackProfile bite = AttackProfile.builder("Bite", AttackKind.MELEE, 1000, Dice.of(0, 1, 1), DamageType.PIERCING)
                .onHit(Rider.of(Condition.PRONE, Rider.Until.OPEN), Rider.of(Condition.POISONED, Rider.Until.START_OF_SOURCE_TURN),
                        new Rider(Set.of(Condition.GRAPPLED), Rider.Until.OPEN, null,
                                Limits.NONE.withHold(new Limits.Hold(20, false, 5, 1, null)), null, false))
                .build();
        Combatant hero = new Combatant(CombatantSpec.builder("hero", "Hero", Side.PARTY, 5, AbilityScores.allTens(), 10, 40)
                .position(new Cell(2, 2)).build());
        hero.addCondition(Condition.DEAFENED); // born so: no fight did it
        Combatant beast = new Combatant(CombatantSpec.builder("enemy-0", "Beast", Side.ENEMY, 5, AbilityScores.allTens(), 10, 40)
                .attacks(List.of(bite)).position(new Cell(3, 2)).build());
        Encounter fight = Encounter.builder(Grid.open(6, 6), List.of(hero, beast), new LabeledRandom(1))
                .policyFor(c -> c == beast ? api -> api.attack(hero, bite) : TurnPolicy.IDLE).sink(EventSink.NOOP).build();
        fight.rollInitiative();
        fight.runRound();
        assertThat(hero.conditionList()).contains(Condition.PRONE, Condition.POISONED, Condition.GRAPPLED);
        assertThat(Conditions.effectiveSpeedFt(hero)).isZero();
        return hero;
    }

    @Test
    void nothingAFightDidToTheHeroGoesWithItIntoTheNext() {
        // The next fight has an enemy-0 of its own: without this it would hold the hero and set the poison's hour.
        Scenario next = new Scenario("next", 5, Difficulty.EASY, Shape.SINGLE, "open", 0, 0, Grid.open(9, 9), new Cell(7, 7), List.of(), List.of());
        Combatant hero = bitten();
        Campaign.goesInto(hero, next);
        assertThat(hero.conditionList()).containsExactly(Condition.DEAFENED);
        assertThat(hero.isHeld()).isFalse();
        assertThat(Conditions.effectiveSpeedFt(hero)).isEqualTo(hero.speedFt());
        assertThat(hero.position()).isEqualTo(new Cell(7, 7));
    }

    @Test
    void aLongRestTakesItAwayToo() {
        Combatant hero = bitten();
        hero.longRest();
        assertThat(hero.conditionList()).containsExactly(Condition.DEAFENED);
        assertThat(hero.isHeld()).isFalse();
    }

    @Test
    void aShortRestHealsTheFractionOfTheMaximumRoundedDown() {
        // Half of 27 is 13.5: 13 back, not 14.
        assertThat(Campaign.shortRestHeal(27, 0.5)).isEqualTo(13);
        assertThat(Campaign.shortRestHeal(28, 0.5)).isEqualTo(14);
        assertThat(Campaign.shortRestHeal(45, 0.3)).isEqualTo(13);
        assertThat(Campaign.shortRestHeal(1, Campaign.DEFAULT_SHORT_REST_HEAL_FRACTION)).isZero();
    }

    @Test
    void aShortRestWithNoFractionOrAllOfItHealsNothingOrEverything() {
        assertThat(Campaign.shortRestHeal(27, 0)).isZero();
        assertThat(Campaign.shortRestHeal(27, 1)).isEqualTo(27);
    }
}
