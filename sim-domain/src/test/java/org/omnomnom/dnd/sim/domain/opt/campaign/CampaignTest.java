package org.omnomnom.dnd.sim.domain.opt.campaign;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.CombatantSpec;
import org.omnomnom.dnd.sim.domain.combat.spell.BuffSpec;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.grid.Grid;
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
