package org.omnomnom.dnd.sim.domain.ai;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.omnomnom.dnd.sim.domain.combat.AttackKind;
import org.omnomnom.dnd.sim.domain.combat.AttackProfile;
import org.omnomnom.dnd.sim.domain.combat.AttackRoutine;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.CombatantSpec;
import org.omnomnom.dnd.sim.domain.combat.Encounter;
import org.omnomnom.dnd.sim.domain.combat.TurnPolicy;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.event.EventLog;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.grid.Grid;
import org.omnomnom.dnd.sim.domain.rng.LabeledRandom;

/** How the policy plays a monster whose stat block was compiled into attack routines. */
class AttackRoutinePolicyTest {

    static final AttackProfile BITE = melee("Bite", Dice.of(2, 10, 4), 10); // 15
    static final AttackProfile CLAW = melee("Claw", Dice.of(1, 8, 4), 5); // 8.5
    static final AttackProfile SLAM = melee("Slam", Dice.of(2, 8, 5), 5); // 14
    static final AttackProfile SWORD = melee("Sword", Dice.of(2, 6, 3), 5); // 10
    static final AttackProfile CROSSBOW = ranged("Crossbow", Dice.of(1, 10, 1), 100, 400); // 6.5
    static final AttackProfile ROCK = ranged("Rock", Dice.of(3, 10, 5), 60, 240); // 21.5

    private static AttackProfile melee(String name, Dice damage, int reachFt) {
        return AttackProfile.builder(name, AttackKind.MELEE, 8, damage, DamageType.SLASHING).reachFt(reachFt).build();
    }

    private static AttackProfile ranged(String name, Dice damage, int rangeFt, int longFt) {
        return AttackProfile.builder(name, AttackKind.RANGED, 8, damage, DamageType.PIERCING).rangeFt(rangeFt).rangeLongFt(longFt).build();
    }

    private static AttackRoutine routine(List<?>... slots) {
        return new AttackRoutine(List.of(slots).stream()
                .map(options -> new AttackRoutine.Slot(options.stream().map(AttackProfile.class::cast).toList()))
                .toList());
    }

    private static Combatant monster(int speedFt, List<AttackRoutine> routines) {
        List<AttackProfile> attacks = routines.stream()
                .flatMap(r -> r.slots().stream()).flatMap(s -> s.options().stream()).distinct().toList();
        int mostAttacks = routines.stream().mapToInt(r -> r.slots().size()).max().orElseThrow();
        return new Combatant(CombatantSpec.builder("monster", "Monster", Side.ENEMY, 1, AbilityScores.of(18, 12, 16, 3, 12, 6), 15, 100)
                .attacks(attacks)
                .extraAttacks(mostAttacks - 1)
                .routines(routines)
                .speedFt(speedFt)
                .position(new Cell(2, 2))
                .build());
    }

    /** A target that stands still and cannot be brought down in a round. */
    private static Combatant dummy(Cell at) {
        return new Combatant(CombatantSpec.builder("dummy", "Dummy", Side.PARTY, 1, AbilityScores.of(10, 10, 10, 10, 10, 10), 10, 2000)
                .position(at)
                .build());
    }

    /** The weapons the monster attacks with in the first round, in order. */
    private static List<String> firstRound(Combatant monster, Combatant dummy, EventLog log) {
        Encounter e = Encounter.builder(Grid.open(30, 30), List.of(monster, dummy), new LabeledRandom(11))
                .policyFor(c -> c == monster ? TacticalPolicy.DEFAULT : TurnPolicy.IDLE)
                .sink(log)
                .build();
        e.rollInitiative();
        e.runRound();
        return log.of(CombatEvent.Attack.class).stream()
                .filter(a -> a.attacker().equals("monster"))
                .map(CombatEvent.Attack::weapon)
                .toList();
    }

    private static List<String> firstRound(Combatant monster, Combatant dummy) {
        return firstRound(monster, dummy, new EventLog());
    }

    @Test
    void makesEveryAttackOfItsRoutineInOrder() {
        Combatant m = monster(30, List.of(routine(List.of(BITE), List.of(CLAW), List.of(CLAW))));
        assertThat(firstRound(m, dummy(new Cell(3, 2)))).containsExactly("Bite", "Claw", "Claw");
    }

    @Test
    void threatIsTheStrongestRoutineNotTheStrongestAttackRepeated() {
        Combatant m = monster(30, List.of(routine(List.of(BITE), List.of(CLAW), List.of(CLAW)), routine(List.of(ROCK))));
        assertThat(TacticalPolicy.threatOf(m)).isEqualTo(15 + 8.5 + 8.5);
    }

    @Test
    void closesInForItsStrongestRoutine() {
        Combatant m = monster(30, List.of(routine(List.of(SWORD, CROSSBOW), List.of(SWORD, CROSSBOW))));
        EventLog log = new EventLog();
        assertThat(firstRound(m, dummy(new Cell(8, 2)), log)).containsExactly("Sword", "Sword"); // 30 ft away
        assertThat(log.of(CombatEvent.Move.class)).anyMatch(move -> move.id().equals("monster"));
    }

    @Test
    void shootsWhenItCannotGetIntoReach() {
        Combatant held = monster(0, List.of(routine(List.of(SWORD, CROSSBOW), List.of(SWORD, CROSSBOW))));
        assertThat(firstRound(held, dummy(new Cell(8, 2)))).containsExactly("Crossbow", "Crossbow");
    }

    @Test
    void makesOnlyTheAttacksThatReach() {
        // Bite reaches 10 ft, Claw 5 ft: from 10 ft away and unable to move, it bites and no more.
        Combatant held = monster(0, List.of(routine(List.of(BITE), List.of(CLAW), List.of(CLAW))));
        assertThat(firstRound(held, dummy(new Cell(4, 2)))).containsExactly("Bite");
    }

    @Test
    void playsTheRoutineThatDoesMostFromWhereItStands() {
        List<AttackRoutine> routines = List.of(routine(List.of(SLAM), List.of(SLAM)), routine(List.of(ROCK)));
        // In reach, two Slams (28) beat one Rock (21.5); out of reach only the Rock can be made.
        assertThat(firstRound(monster(30, routines), dummy(new Cell(3, 2)))).containsExactly("Slam", "Slam");
        assertThat(firstRound(monster(0, routines), dummy(new Cell(10, 2)))).containsExactly("Rock");
    }

    @Test
    void aCreatureWithoutRoutinesRepeatsItsStrongestAttack() {
        Combatant plain = new Combatant(CombatantSpec.builder("monster", "Monster", Side.ENEMY, 1, AbilityScores.of(18, 12, 16, 3, 12, 6), 15, 100)
                .attacks(List.of(CLAW, BITE))
                .extraAttacks(1)
                .position(new Cell(2, 2))
                .build());
        assertThat(firstRound(plain, dummy(new Cell(3, 2)))).containsExactly("Bite", "Bite");
    }
}
