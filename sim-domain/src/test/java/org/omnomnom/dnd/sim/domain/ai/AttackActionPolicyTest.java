package org.omnomnom.dnd.sim.domain.ai;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.omnomnom.dnd.sim.domain.combat.AttackKind;
import org.omnomnom.dnd.sim.domain.combat.AttackProfile;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.CombatantSpec;
import org.omnomnom.dnd.sim.domain.combat.EffectSpec;
import org.omnomnom.dnd.sim.domain.combat.Encounter;
import org.omnomnom.dnd.sim.domain.combat.Ending;
import org.omnomnom.dnd.sim.domain.combat.Limits;
import org.omnomnom.dnd.sim.domain.combat.TurnPolicy;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.event.EventLog;
import org.omnomnom.dnd.sim.domain.content.feature.SteadyAimFeature;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.grid.Grid;
import org.omnomnom.dnd.sim.domain.rng.LabeledRandom;

/** How the policy makes its attacks: whether it takes aim first, and where the attacks go when their target has dropped. */
class AttackActionPolicyTest {

    private static final long SEED = 11;
    private static final Grid FIELD = Grid.open(40, 12);
    private static final String ACTOR = "actor";
    private static final String NEAR = "near";
    private static final String FAR = "far";
    private static final String AIM = "Steady Aim";

    private static Cell at(int x, int y) {
        return new Cell(x, y);
    }

    /** A melee attack at +20 with this reach that deals exactly {@code damage}. */
    private static AttackProfile melee(String name, int reachFt, int damage) {
        return AttackProfile.builder(name, AttackKind.MELEE, 20, Dice.of(0, 1, damage), DamageType.SLASHING).reachFt(reachFt).build();
    }

    /** A shortbow: 80 ft, and 320 at long range. */
    private static AttackProfile bow(int damage) {
        return AttackProfile.builder("Bow", AttackKind.RANGED, 20, Dice.of(0, 1, damage), DamageType.PIERCING)
                .rangeFt(80).rangeLongFt(320).build();
    }

    private static CombatantSpec.Builder spec(String id, Side side, Cell at, int hp) {
        return CombatantSpec.builder(id, id, side, 5, AbilityScores.allTens(), 1, hp).position(at);
    }

    /** An opponent of these Hit Points whose one attack deals {@code damage}; the more, the rather it is attacked. */
    private static Combatant foe(String id, Cell at, int hp, int damage) {
        return new Combatant(spec(id, Side.ENEMY, at, hp).attacks(List.of(melee("Club", 5, damage))).build());
    }

    /** The creature under a Hypnotic Pattern: any damage would free it. */
    private static Combatant asleep(Combatant c) {
        c.applyEffect(EffectSpec.of("somebody", "Hypnotic Pattern", new Ending.Rounds(10), Condition.INCAPACITATED)
                .limiting(Limits.NONE.withSpeed(Limits.Speed.ZERO).endingOnDamage()).heldBy("somebody"));
        return c;
    }

    private static Combatant rogue(Cell at, AttackProfile weapon) {
        return new Combatant(spec(ACTOR, Side.PARTY, at, 60).attacks(List.of(weapon)).features(List.of(SteadyAimFeature::new)).build());
    }

    /** One round in which {@code actor} is played by the policy and everybody else stands still. */
    private static EventLog turn(Combatant actor, Combatant... others) {
        List<Combatant> all = new ArrayList<>(List.of(actor));
        all.addAll(List.of(others));
        EventLog log = new EventLog();
        Encounter e = Encounter.builder(FIELD, all, new LabeledRandom(SEED))
                .policyFor(c -> c == actor ? TacticalPolicy.DEFAULT : TurnPolicy.IDLE).sink(log).build();
        e.rollInitiative();
        e.runRound();
        return log;
    }

    /** Whom the actor attacked with its action, in order. */
    private static List<String> attacked(EventLog log) {
        return log.of(CombatEvent.Attack.class).stream().filter(a -> a.attacker().equals(ACTOR)).map(CombatEvent.Attack::target).toList();
    }

    private static List<String> abilities(EventLog log) {
        return log.of(CombatEvent.AbilityUse.class).stream().map(CombatEvent.AbilityUse::ability).toList();
    }

    private static List<CombatEvent.Move> moves(EventLog log) {
        return log.of(CombatEvent.Move.class).stream().filter(m -> m.id().equals(ACTOR)).toList();
    }

    // ---- Steady Aim --------------------------------------------------------------------------------

    /** It would rather attack the dangerous one 20 ft away, and could walk there; it stays and aims at the one beside it. */
    @Test
    void aRogueThatCanAttackFromWhereItStandsStaysAndAims() {
        Combatant rogue = rogue(at(5, 5), melee("Rapier", 5, 4));

        EventLog log = turn(rogue, foe(NEAR, at(6, 5), 100, 1), foe(FAR, at(9, 5), 100, 30));

        assertThat(abilities(log)).containsExactly(AIM);
        assertThat(attacked(log)).containsExactly(NEAR);
        assertThat(moves(log)).isEmpty();
    }

    /** Of two it can attack from where it stands it aims at the one it would rather attack. */
    @Test
    void ofThoseInReachItAimsAtTheBest() {
        Combatant rogue = rogue(at(5, 5), melee("Rapier", 5, 4));

        EventLog log = turn(rogue, foe(NEAR, at(6, 5), 100, 1), foe("dangerous", at(4, 5), 100, 30));

        assertThat(abilities(log)).containsExactly(AIM);
        assertThat(attacked(log)).containsExactly("dangerous");
    }

    @Test
    void aRogueWithNobodyInReachWalksAndAttacksWithoutAiming() {
        Combatant rogue = rogue(at(5, 5), melee("Rapier", 5, 4));

        EventLog log = turn(rogue, foe(FAR, at(9, 5), 100, 30));

        assertThat(abilities(log)).isEmpty();
        assertThat(attacked(log)).containsExactly(FAR);
        assertThat(moves(log)).hasSize(1);
    }

    /** 100 ft is past the bow's 80 and within its 320: it can attack from where it stands. */
    @ParameterizedTest
    @CsvSource({"30", "100"})
    void anArcherInRangeAims(int distanceFt) {
        Combatant rogue = rogue(at(5, 5), bow(4));

        EventLog log = turn(rogue, foe(FAR, at(5 + distanceFt / 5, 5), 100, 30));

        assertThat(abilities(log)).containsExactly(AIM);
        assertThat(attacked(log)).containsExactly(FAR);
        assertThat(moves(log)).isEmpty();
    }

    /** The sleeper beside it is not worth waking while somebody else is up: it does not aim at it, and walks. */
    @Test
    void itDoesNotAimAtACreatureItWouldNotAttack() {
        Combatant rogue = rogue(at(5, 5), melee("Rapier", 5, 4));
        Combatant asleep = asleep(foe(NEAR, at(6, 5), 100, 1));

        EventLog log = turn(rogue, asleep, foe(FAR, at(9, 5), 100, 1));

        assertThat(abilities(log)).isEmpty();
        assertThat(attacked(log)).containsExactly(FAR);
        assertThat(asleep.heldUntilDamaged()).isTrue();
    }

    /** Prone beside its enemy it stands up, which is no step, and aims. */
    @Test
    void aRogueThatStoodUpAims() {
        Combatant rogue = rogue(at(5, 5), melee("Rapier", 5, 4));
        rogue.addCondition(Condition.PRONE);

        EventLog log = turn(rogue, foe(NEAR, at(6, 5), 100, 1));

        assertThat(rogue.hasCondition(Condition.PRONE)).isFalse();
        assertThat(abilities(log)).containsExactly(AIM);
        assertThat(attacked(log)).containsExactly(NEAR);
    }
}
