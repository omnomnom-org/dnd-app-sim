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
import org.omnomnom.dnd.sim.domain.rng.Seeds;

/** What a hero takes from one fight of an adventuring day into the next, and what a short rest gives back between them. */
class CampaignTest {

    private static final HitDice NO_DICE = new HitDice(0, 8, () -> 0);

    @Test
    void aHeroEntersTheNextFightOfTheDaySustainingNothing() {
        // It won its last fight hasted by its own spell and with a mark placed. The Haste would last a thousand rounds
        // more, so nothing but the end of the fight can have ended it.
        Combatant hero = new Combatant(CombatantSpec.builder("hero", "hero", Side.PARTY, 5, AbilityScores.allTens(), 15, 40).build());
        hero.applyBuff(new BuffSpec("haste", hero.id(), 1000, null, null, 2, true, hero.id(), false));
        hero.setConcentratingOn("haste");
        hero.setMarkedTarget("prey");
        assertThat(hero.effectiveAc()).isEqualTo(17);

        Campaign.rest(hero, NO_DICE, true);

        assertThat(hero.hasBuff("haste")).isFalse();
        assertThat(hero.effectiveAc()).isEqualTo(15);
        assertThat(hero.concentratingOn()).isNull();
        assertThat(hero.markedTarget()).isNull();
    }

    /** A hero that a monster has just bitten: it lies Prone, is held and is Poisoned for a moment that has not come. */
    private static Combatant bitten() {
        AttackProfile bite = AttackProfile.builder("Bite", AttackKind.MELEE, 1000, Dice.of(0, 1, 1), DamageType.PIERCING)
                .onHit(Rider.of(Condition.PRONE, Rider.Until.OPEN), 
                        new Rider(Set.of(Condition.POISONED), Rider.Until.START_OF_SOURCE_TURN, null, Limits.NONE.withoutHealing(), null, false),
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
        Campaign.rest(hero, NO_DICE, true);
        assertThat(hero.conditionList()).containsExactly(Condition.DEAFENED);
        assertThat(hero.isHeld()).isFalse();
        assertThat(Conditions.effectiveSpeedFt(hero)).isEqualTo(hero.speedFt());
    }

    /** The fight ends before the rest begins: what kept the hero from regaining Hit Points in it does not spoil the rest. */
    @Test
    void aHeroThatCouldNotRegainHitPointsInTheFightRegainsThemAtTheRest() {
        Combatant hero = bitten();
        assertThat(hero.hp()).isEqualTo(39);
        hero.takeDamage(30);
        assertThat(hero.heal(5)).as("in the fight").isZero();
        Campaign.rest(hero, new HitDice(4, 8, () -> 0.5), true); // each a 5
        assertThat(hero.hp()).isEqualTo(9 + 20);
    }

    @Test
    void aLongRestTakesItAwayToo() {
        Combatant hero = bitten();
        hero.longRest();
        assertThat(hero.conditionList()).containsExactly(Condition.DEAFENED);
        assertThat(hero.isHeld()).isFalse();
    }

    /** It rests in its own form: its Hit Dice are rolled with its own Constitution, and it enters the next fight as itself. */
    @Test
    void aHeroRestsInItsOwnForm() {
        CombatantSpec bear = CombatantSpec.builder("bear", "Bear", Side.PARTY, 5, AbilityScores.of(20, 10, 30, 10, 10, 10), 12, 30).build();
        Combatant druid = new Combatant(CombatantSpec.builder("hero", "Hero", Side.PARTY, 5, AbilityScores.allTens(), 10, 40).build());
        druid.enterForm(bear);
        druid.takeDamage(20);

        Campaign.rest(druid, new HitDice(1, 8, () -> 0), true);

        assertThat(druid.activeForm()).isNull();
        assertThat(druid.hp()).as("a 1 and no modifier").isEqualTo(20 + 1);
    }

    /** The day's fights are seeded as they were before the Hit Dice, which have a seed of the day itself. */
    @Test
    void theFightsOfADayKeepTheirSeeds() {
        for (int day = 0; day < 3; day++) {
            for (int fight = 0; fight < 4; fight++) {
                assertThat(Campaign.seedFor(null, day, fight)).isEqualTo(Seeds.seedFrom("day", day, fight)).isNotEqualTo(Campaign.seedOf(null, day));
                assertThat(Campaign.seedFor(9L, day, fight)).isEqualTo(Seeds.seedFrom("day", 9L, day, fight)).isNotEqualTo(Campaign.seedOf(9L, day));
            }
        }
        assertThat(Campaign.seedOf(null, 1)).isNotEqualTo(Campaign.seedOf(null, 2));
        assertThat(Campaign.seedOf(9L, 1)).isNotEqualTo(Campaign.seedOf(9L, 2)).isNotEqualTo(Campaign.seedOf(8L, 1));
    }
}
