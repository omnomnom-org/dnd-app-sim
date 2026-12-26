package org.omnomnom.dnd.sim.domain.ai;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.omnomnom.dnd.sim.domain.combat.AttackKind;
import org.omnomnom.dnd.sim.domain.combat.AttackProfile;
import org.omnomnom.dnd.sim.domain.combat.AttackRoutine;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.CombatantSpec;
import org.omnomnom.dnd.sim.domain.combat.CombatantTestAccess;
import org.omnomnom.dnd.sim.domain.combat.Encounter;
import org.omnomnom.dnd.sim.domain.combat.SaveAction;
import org.omnomnom.dnd.sim.domain.combat.TurnPolicy;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.event.EventLog;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Area;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.grid.Grid;
import org.omnomnom.dnd.sim.domain.grid.GridMath;
import org.omnomnom.dnd.sim.domain.rng.LabeledRandom;

/**
 * Whoever is fast does not run ahead of its friends to stand alone before the enemy. The runner has a Speed of 50 ft, its friend and the brute
 * one of 30 ft; so the brute, with its reach of 5 ft, strikes whoever is within 35 ft.
 */
class FriendsPaceTest {

    private static final int AC = 15;
    private static final int STURDY = 1000;
    private static final int RUNS = 50;
    private static final int WALKS = 30;
    private static final Grid FIELD = Grid.open(40, 20);
    private static final Cell START = new Cell(5, 10);
    private static final AttackProfile SWORD = SureBlow.even(AC, "Sword", AttackKind.MELEE, 10, DamageType.SLASHING).reachFt(5).build();
    private static final AttackProfile JAVELIN = SureBlow.even(AC, "Javelin", AttackKind.RANGED, 6, DamageType.PIERCING).rangeFt(30).build();

    private static CombatantSpec.Builder spec(String id, Side side, Cell at, int speedFt) {
        return CombatantSpec.builder(id, id, side, 5, AbilityScores.allTens(), AC, STURDY).position(at).speedFt(speedFt);
    }

    private static Combatant creature(String id, Side side, Cell at, int speedFt) {
        return new Combatant(spec(id, side, at, speedFt).attacks(List.of(SWORD)).build());
    }

    private static Combatant runner() {
        return creature("runner", Side.PARTY, START, RUNS);
    }

    private static Combatant friend(int y, int speedFt) {
        return creature("friend " + y, Side.PARTY, new Cell(4, y), speedFt);
    }

    private static Combatant brute(int feetOff) {
        return creature("brute", Side.ENEMY, new Cell(START.x() + feetOff / 5, 10), WALKS);
    }

    /** One round in which {@code runner} is played by the policy and everybody else stands still. Returns how far it has got from its start. */
    private static int walks(EventLog log, Combatant runner, Combatant... others) {
        Cell start = runner.position();
        List<Combatant> all = new ArrayList<>(List.of(runner));
        all.addAll(List.of(others));
        Encounter fight = Encounter.builder(FIELD, all, new LabeledRandom(7))
                .policyFor(c -> c == runner ? TacticalPolicy.DEFAULT : TurnPolicy.IDLE).sink(log).build();
        fight.rollInitiative();
        fight.runRound();
        return GridMath.distanceFt(start, runner.position());
    }

    private static int walks(Combatant runner, Combatant... others) {
        return walks(new EventLog(), runner, others);
    }

    @ParameterizedTest
    @EnumSource(Side.class)
    void oneThatWouldStandAloneBeforeTheEnemyWalksNoFartherThanItsFriendCould(Side side) {
        Side other = side == Side.PARTY ? Side.ENEMY : Side.PARTY;
        Combatant runner = creature("runner", side, START, RUNS);
        Combatant brute = creature("brute", other, new Cell(19, 10), WALKS);
        assertThat(walks(runner, creature("friend", side, new Cell(4, 10), WALKS), brute)).isEqualTo(WALKS);
    }

    @Test
    void aloneItWalksAsFarAsItCan() {
        Combatant fallen = friend(10, WALKS);
        CombatantTestAccess.setHp(fallen, 0);
        fallen.stabilize();
        assertThat(walks(runner(), fallen, brute(70))).isEqualTo(RUNS);
    }

    /** The brute is 50 ft off, and a blow away once the runner has come. */
    @Test
    void oneThatGetsToSomebodyDoesNotWait() {
        EventLog log = new EventLog();
        assertThat(walks(log, runner(), friend(10, WALKS), brute(50))).isEqualTo(45);
        assertThat(log.of(CombatEvent.Attack.class)).hasSize(1);
    }

    /** From 25 ft it can throw, and from 45 ft it could not; by a routine or without one. */
    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void norDoesOneThatCanThrowFromWhereItsWalkEnds(boolean byARoutine) {
        List<AttackProfile> weapons = List.of(SWORD, JAVELIN);
        CombatantSpec.Builder spec = spec("runner", Side.PARTY, START, RUNS).attacks(weapons);
        Combatant runner = new Combatant(
                byARoutine ? spec.routines(List.of(new AttackRoutine(List.of(new AttackRoutine.Slot(weapons))))).build() : spec.build());
        EventLog log = new EventLog();
        assertThat(walks(log, runner, friend(10, WALKS), brute(75))).isEqualTo(RUNS);
        assertThat(log.of(CombatEvent.Attack.class)).extracting(CombatEvent.Attack::weapon).containsExactly("Javelin");
    }

    /** It has breathed, and is a blow away from the brute after its walk: there it means to be when its next turn comes. */
    @ParameterizedTest
    @CsvSource({"50, 45", "70, 30"})
    void oneThatWalksOnAfterItsBreathGoesAheadOnlyWhereItArrives(int feetOff, int walkedFt) {
        SaveAction breath = new SaveAction("Breath", SaveAction.Cost.ACTION, new Area.Cone(90), Ability.DEX, 15, Dice.of(0, 1, 100), DamageType.FIRE,
                List.of(), false, false, new SaveAction.Usage.AtWill(), List.of(), null);
        Combatant drake = new Combatant(spec("runner", Side.PARTY, START, RUNS).attacks(List.of(SWORD)).saveActions(List.of(breath)).build());
        EventLog log = new EventLog();
        assertThat(walks(log, drake, friend(10, WALKS), brute(feetOff))).isEqualTo(walkedFt);
        assertThat(log.of(CombatEvent.AbilityUse.class)).hasSize(1);
    }

    /** After its walk it is 50 ft from the brute, which walks 30 ft and reaches 5 ft. */
    @Test
    void whereNobodyCouldStrikeItItGoesAhead() {
        assertThat(walks(runner(), friend(10, WALKS), brute(100))).isEqualTo(RUNS);
    }

    /** The slowest friend sets the pace, if it can walk at all. */
    @ParameterizedTest
    @CsvSource({"40, 35, 35", "35, 40, 35", "40, 0, 40", "0, 0, 50", "60, 60, 50"})
    void theSlowestFriendThatCanWalkSetsThePace(int oneFt, int otherFt, int walkedFt) {
        assertThat(walks(runner(), friend(10, oneFt), friend(11, otherFt), brute(70))).isEqualTo(walkedFt);
    }
}
