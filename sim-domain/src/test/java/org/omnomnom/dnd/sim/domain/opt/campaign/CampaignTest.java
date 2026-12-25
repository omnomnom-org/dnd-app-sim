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
import org.omnomnom.dnd.sim.domain.combat.spell.BuffSpec;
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

/** What a hero takes from one fight of an adventuring day into the next, and what a short rest gives back between them. */
class CampaignTest {

    /** A fight with nobody in it: it is won as it begins, so what the hero comes out with is what it went in with. */
    private static Scenario emptyRoom() {
        return new Scenario("empty", 5, Difficulty.EASY, Shape.SINGLE, "open-field", 0, 0, Grid.open(5, 5), new Cell(2, 2), List.of(), List.of());
    }

    @Test
    void aHeroEntersTheNextFightOfTheDaySustainingNothing() {
        // It won its last fight hasted by its own spell and with a mark placed. The Haste would last a thousand rounds
        // more, so nothing but the start of the next fight can have ended it.
        Combatant hero = new Combatant(CombatantSpec.builder("hero", "hero", Side.PARTY, 5, AbilityScores.allTens(), 15, 40).build());
        hero.applyBuff(new BuffSpec("haste", hero.id(), 1000, null, null, 2, true, hero.id()));
        hero.setConcentratingOn("haste");
        hero.setMarkedTarget("prey");
        assertThat(hero.effectiveAc()).isEqualTo(17);

        assertThat(Campaign.clears(hero, emptyRoom(), 1)).isTrue();

        assertThat(hero.hasBuff("haste")).isFalse();
        assertThat(hero.effectiveAc()).isEqualTo(15);
        assertThat(hero.concentratingOn()).isNull();
        assertThat(hero.markedTarget()).isNull();
    }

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
        Combatant hero = bitten();
        assertThat(Campaign.clears(hero, emptyRoom(), 1)).isTrue();
        assertThat(hero.conditionList()).containsExactly(Condition.DEAFENED);
        assertThat(hero.isHeld()).isFalse();
        assertThat(Conditions.effectiveSpeedFt(hero)).isEqualTo(hero.speedFt());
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
