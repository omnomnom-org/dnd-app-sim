package org.omnomnom.dnd.sim.domain.combat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.event.EventLog;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.grid.Grid;
import org.omnomnom.dnd.sim.domain.rng.LabeledRandom;

/** Legendary actions: a port of {@code sim/src/combat/legendary.spec.ts}, then what the options of a stat block allow. */
class LegendaryActionsTest {

    static final AttackProfile CLAW =
            AttackProfile.builder("Claw", AttackKind.MELEE, 20, Dice.of(2, 6, 4), DamageType.SLASHING).reachFt(5).build();

    /** A boss that can spend each of its legendary actions on one Claw attack from where it stands. */
    static Combatant boss(int legendary) {
        return new Combatant(CombatantSpec.builder("boss", "Boss", Side.ENEMY, 1,
                        AbilityScores.of(20, 10, 18, 10, 12, 14), 18, 300)
                .attacks(List.of(CLAW))
                .legendaryActions(legendary)
                .legendaryOptions(List.of(new LegendaryOption("Claw", List.of(CLAW), 0, false)))
                .position(new Cell(5, 5))
                .build());
    }

    static Combatant hero(String id, Cell pos) {
        return new Combatant(CombatantSpec.builder(id, id, Side.PARTY, 11, AbilityScores.of(16, 12, 14, 10, 10, 10), 16, 90)
                .attacks(List.of(AttackProfile.builder("sword", AttackKind.MELEE, 8, Dice.of(1, 8, 3), DamageType.SLASHING)
                        .reachFt(5).build()))
                .position(pos)
                .build());
    }

    @Test
    void aBossAttacksBetweenOtherCreaturesTurnsUpToItsBudgetEachRound() {
        Combatant b = boss(3);
        List<Combatant> all = List.of(hero("h0", new Cell(4, 5)), hero("h1", new Cell(6, 5)), b);
        EventLog log = new EventLog();
        // Heroes stand and swing; the boss's own policy does nothing, so every legendary event comes from the
        // between-turns legendary action path.
        Encounter e = Encounter.builder(Grid.open(12, 12), all, new LabeledRandom(5))
                .policyFor(c -> c.side() == Side.PARTY
                        ? api -> {
                            var t = api.enemies();
                            if (!t.isEmpty()) {
                                api.attack(t.get(0), api.self().attacks().get(0));
                            }
                        }
                        : TurnPolicy.IDLE)
                .sink(log)
                .build();
        e.rollInitiative();
        e.runRound();
        var firstRound = log.of(CombatEvent.Legendary.class);
        assertThat(firstRound)
                .isNotEmpty()
                .hasSizeLessThanOrEqualTo(3)
                .allMatch(x -> x.source().equals("boss"));

        int afterFirst = firstRound.size();
        e.runRound();
        assertThat(log.of(CombatEvent.Legendary.class)).hasSizeGreaterThan(afterFirst);
    }

    @Test
    void anOrdinaryMonsterTakesNoLegendaryActions() {
        List<Combatant> all = List.of(hero("h0", new Cell(4, 5)), hero("h1", new Cell(6, 5)), boss(0));
        EventLog log = new EventLog();
        Encounter e = Encounter.builder(Grid.open(12, 12), all, new LabeledRandom(5)).sink(log).build();
        e.rollInitiative();
        e.runRound();
        assertThat(log.of(CombatEvent.Legendary.class)).isEmpty();
    }

    @Test
    void refreshesItsLegendaryBudgetAtTheStartOfItsOwnTurn() {
        Combatant b = boss(3);
        b.spendLegendary();
        b.spendLegendary();
        assertThat(b.legendaryRemaining()).isEqualTo(1);
        b.refreshLegendary();
        assertThat(b.legendaryRemaining()).isEqualTo(3);
    }

    @Test
    void aCreatureWithLegendaryActionsMustHaveAnOptionToSpendThemOn() {
        CombatantSpec.Builder withoutOptions = CombatantSpec.builder("boss", "Boss", Side.ENEMY, 1,
                        AbilityScores.of(20, 10, 18, 10, 12, 14), 18, 300)
                .attacks(List.of(CLAW))
                .legendaryActions(3);
        assertThatThrownBy(withoutOptions::build)
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("legendary option");
        // Options without legendary actions are harmless: there is nothing to spend on them.
        assertThat(withoutOptions.legendaryActions(0).build().legendaryActions()).isZero();
    }

    /**
     * Reachable only while two creatures can share a cell, which is a known defect of movement. When that is fixed
     * this test goes, and the golden fights in which it happens ({@code sweep-123} for one) are recorded again.
     */
    @Test
    void aBossDoesNotStrikeInMeleeAnOpponentStandingOnItsOwnCell() {
        Combatant b = boss(3);
        EventLog log = idleRound(b, hero("h0", new Cell(5, 5)));
        assertThat(log.of(CombatEvent.Legendary.class)).isEmpty();
        assertThat(b.legendaryRemaining()).isEqualTo(3);
    }

    // ---- what an option allows ------------------------------------------------------------------

    static final LegendaryOption POUNCE = new LegendaryOption("Pounce", List.of(CLAW), 20, true);
    static final LegendaryOption BLINK = new LegendaryOption("Blink", List.of(CLAW), 30, false);

    static Combatant bossWith(LegendaryOption... options) {
        return new Combatant(CombatantSpec.builder("boss", "Boss", Side.ENEMY, 1,
                        AbilityScores.of(20, 10, 18, 10, 12, 14), 18, 300)
                .attacks(List.of(CLAW))
                .legendaryActions(3)
                .legendaryOptions(List.of(options))
                .position(new Cell(5, 5))
                .build());
    }

    /** One round in which nobody acts on their own turn, so everything the boss does is a legendary action. */
    private static EventLog idleRound(Combatant boss, Combatant hero) {
        EventLog log = new EventLog();
        Encounter e = Encounter.builder(Grid.open(20, 12), List.of(hero, boss), new LabeledRandom(5))
                .policyFor(c -> TurnPolicy.IDLE)
                .sink(log)
                .build();
        e.rollInitiative();
        e.runRound();
        return log;
    }

    @Test
    void aBossMovesAsItsOptionAllowsAndThenStrikes() {
        Combatant b = bossWith(POUNCE);
        Combatant hero = hero("h0", new Cell(9, 5)); // 20 ft away: three steps bring the claw into reach
        EventLog log = idleRound(b, hero);
        assertThat(log.of(CombatEvent.Legendary.class)).hasSize(1).allMatch(x -> x.source().equals("boss") && x.target().equals("h0"));
        assertThat(b.position()).isEqualTo(new Cell(8, 5));
        assertThat(log.of(CombatEvent.Move.class)).containsExactly(new CombatEvent.Move("boss", new Cell(5, 5), new Cell(8, 5), 15));
    }

    @Test
    void aBossInReachStrikesWithoutMoving() {
        Combatant b = bossWith(POUNCE);
        EventLog log = idleRound(b, hero("h0", new Cell(6, 5)));
        assertThat(log.of(CombatEvent.Legendary.class)).hasSize(1);
        assertThat(log.of(CombatEvent.Move.class)).isEmpty();
    }

    @Test
    void aBossKeepsALegendaryActionItCannotUse() {
        Combatant b = bossWith(POUNCE);
        EventLog log = idleRound(b, hero("h0", new Cell(11, 5))); // 30 ft away: more than the 20 ft the option allows
        assertThat(log.of(CombatEvent.Legendary.class)).isEmpty();
        assertThat(b.position()).isEqualTo(new Cell(5, 5));
        assertThat(b.legendaryRemaining()).isEqualTo(3);
    }

    @Test
    void aBossThatCannotActTakesNoLegendaryActions() {
        Combatant b = bossWith(POUNCE);
        b.addCondition(Condition.STUNNED);
        assertThat(idleRound(b, hero("h0", new Cell(6, 5))).of(CombatEvent.Legendary.class)).isEmpty();
    }

    @Test
    void aHeldBossCanTeleportButNotWalk() {
        Combatant walker = bossWith(POUNCE);
        walker.addCondition(Condition.RESTRAINED);
        assertThat(idleRound(walker, hero("h0", new Cell(8, 5))).of(CombatEvent.Legendary.class)).isEmpty();

        Combatant teleporter = bossWith(BLINK);
        teleporter.addCondition(Condition.RESTRAINED);
        assertThat(idleRound(teleporter, hero("h0", new Cell(8, 5))).of(CombatEvent.Legendary.class)).hasSize(1);
        assertThat(teleporter.position()).isEqualTo(new Cell(7, 5));
    }

    @Test
    void aBossUsesTheOptionThatDealsTheMost() {
        AttackProfile tail = AttackProfile.builder("Tail", AttackKind.MELEE, 20, Dice.of(3, 8, 6), DamageType.BLUDGEONING).reachFt(15).build();
        Combatant b = new Combatant(CombatantSpec.builder("boss", "Boss", Side.ENEMY, 1,
                        AbilityScores.of(20, 10, 18, 10, 12, 14), 18, 300)
                .attacks(List.of(CLAW, tail))
                .legendaryActions(3)
                .legendaryOptions(List.of(POUNCE, new LegendaryOption("Tail Swipe", List.of(tail), 0, false)))
                .position(new Cell(5, 5))
                .build());
        // 15 ft away: the tail reaches from where the boss stands and hits harder than a claw after a pounce.
        EventLog log = idleRound(b, hero("h0", new Cell(8, 5)));
        assertThat(log.of(CombatEvent.Legendary.class)).hasSize(1);
        assertThat(log.of(CombatEvent.Move.class)).isEmpty();
    }
}
