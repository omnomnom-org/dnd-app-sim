package org.omnomnom.dnd.sim.application.encounter;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;

/** What each event adds to a combatant's totals. */
class CombatTallyTest {

    private static final String DRAGON = "dragon";
    private static final String BREATH = "Fire Breath";

    @Test
    void anAbilityUseCountsAsItsSourcesDamageWhateverItCost() {
        CombatTally tally = new CombatTally();
        tally.accept(new CombatEvent.AbilityUse(DRAGON, BREATH, "action", 3, 40, 40));
        tally.accept(new CombatEvent.AbilityUse(DRAGON, "Tail Sweep", "legendary", 1, 7, 7));
        tally.accept(new CombatEvent.AbilityUse("wyrmling", BREATH, "bonus-action", 1, 5, 5));
        assertThat(tally.counts(DRAGON).damage).isEqualTo(47.0);
        assertThat(tally.counts("wyrmling").damage).isEqualTo(5.0);
        assertThat(tally.counts(DRAGON).healing).isZero();
    }

    @Test
    void itAddsToTheDamageOfAttacksAndLegendaryAttacks() {
        CombatTally tally = new CombatTally();
        tally.accept(new CombatEvent.Attack(DRAGON, "hero", "Rend", 15, true, false, 13, 13));
        tally.accept(new CombatEvent.Legendary(DRAGON, "hero", 9, 5));
        tally.accept(new CombatEvent.AbilityUse(DRAGON, BREATH, "action", 2, 30, 30));
        assertThat(tally.counts(DRAGON).damage).isEqualTo(52.0);
    }

    /** A dragon's spell counts as a hero's does, once, whether its action or a legendary one paid for it. */
    @Test
    void aCastCountsOnceWhateverItCost() {
        CombatTally tally = new CombatTally();
        tally.accept(new CombatEvent.SpellCast(DRAGON, "Scorching Ray", 3, 2, 21, 21, 0));
        tally.accept(new CombatEvent.SpellCast(DRAGON, "Scorching Ray", 3, 1, 14, 14, 0, "legendary"));
        assertThat(tally.counts(DRAGON).damage).isEqualTo(35.0);
        assertThat(tally.counts(DRAGON).healing).isZero();
    }

    /** What its area did to its own side is no damage dealt. */
    @Test
    void friendsCaughtCountForNothing() {
        CombatTally tally = new CombatTally();
        tally.accept(new CombatEvent.CaughtFriends(DRAGON, BREATH, 2, 40, 30));
        tally.accept(new CombatEvent.AbilityUse(DRAGON, BREATH, "action", 1, 20, 20));
        assertThat(tally.counts(DRAGON).damage).isEqualTo(20.0);
    }

    @Test
    void aRechargeRollCountsForNothing() {
        CombatTally tally = new CombatTally();
        tally.accept(new CombatEvent.Recharge(DRAGON, BREATH, 6, true));
        CombatTally.Counts counts = tally.counts(DRAGON);
        assertThat(counts.damage).isZero();
        assertThat(counts.healing).isZero();
        assertThat(counts.buffAssists).isZero();
        assertThat(counts.denied).isZero();
    }
}
