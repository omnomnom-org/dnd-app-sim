package org.omnomnom.dnd.sim.domain.ai;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.omnomnom.dnd.sim.domain.combat.AttackKind;
import org.omnomnom.dnd.sim.domain.combat.AttackProfile;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.CombatantSpec;
import org.omnomnom.dnd.sim.domain.combat.Encounter;
import org.omnomnom.dnd.sim.domain.combat.TurnPolicy;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.event.EventLog;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellcastingSpec;
import org.omnomnom.dnd.sim.domain.content.spell.SpellCatalog;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
import org.omnomnom.dnd.sim.domain.core.DamageResponse;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.grid.Grid;
import org.omnomnom.dnd.sim.domain.rng.LabeledRandom;

/**
 * What the policy takes Spike Growth to be worth: 8 for each enemy in melee that stands in it, at most what that one has left, nothing for
 * one that fights from afar, 5 off for each of its own that fights in melee, and 3 off for the slot. An attack is expected to deal six
 * tenths of its damage, so each row puts an attack just below or just above what the thorns are worth.
 */
class SpikeGrowthPolicyTest {

    private static final int AC = 12;
    private static final Grid FIELD = Grid.open(30, 12);
    private static final String SPIKES = "Spike Growth";
    private static final String BOW = "Bow";
    private static final String CLUB = "Club";

    private static AttackProfile claw(String name, int damage) {
        return SureBlow.usual(AC, name, AttackKind.MELEE, damage, DamageType.SLASHING).reachFt(5).build();
    }

    private static AttackProfile bow(int damage) {
        return SureBlow.usual(AC, BOW, AttackKind.RANGED, damage, DamageType.PIERCING).rangeFt(120).build();
    }

    private static CombatantSpec.Builder creature(String id, Side side, int x, int hp, AttackProfile attack) {
        return CombatantSpec.builder(id, id, side, 5, AbilityScores.allTens(), AC, hp)
                .position(new Cell(x, 5)).attacks(List.of(attack));
    }

    private static Combatant foe(String id, int x, int hp) {
        return new Combatant(creature(id, Side.ENEMY, x, hp, claw("Claw", 20)).build());
    }

    private static Combatant archer(String id, int x) {
        return new Combatant(creature(id, Side.ENEMY, x, 1000, bow(20)).build());
    }

    private static Combatant druid(int x, AttackProfile weapon) {
        return new Combatant(creature("druid", Side.PARTY, x, 1000, weapon)
                .spellcasting(new SpellcastingSpec(Ability.WIS, List.of(new SpellcastingSpec.Slot(2, 1)), List.of(),
                        List.of(SpellCatalog.SPIKE_GROWTH), false))
                .build());
    }

    private static List<String> does(Combatant active, List<Combatant> others) {
        List<Combatant> all = new ArrayList<>(List.of(active));
        all.addAll(others);
        EventLog log = new EventLog();
        Encounter fight = Encounter.builder(FIELD, all, new LabeledRandom(7))
                .policyFor(c -> c == active ? TacticalPolicy.DEFAULT : TurnPolicy.IDLE).sink(log).build();
        fight.rollInitiative();
        fight.runRound();
        List<String> done = new ArrayList<>();
        for (CombatEvent event : log.events()) {
            if (event instanceof CombatEvent.Attack attack && attack.attacker().equals(active.id())) {
                done.add(attack.weapon());
            } else if (event instanceof CombatEvent.SpellCast cast) {
                done.add(cast.spell());
            }
        }
        return done;
    }

    /** One enemy is worth 8 less 3, two are worth 16 less 3: 6 and 12 are dealt by a bow of 10 and of 20. */
    @ParameterizedTest
    @CsvSource({"1, 7, Spike Growth", "1, 10, Bow", "2, 20, Spike Growth", "2, 23, Bow"})
    void eightForEveryEnemyInMelee(int foes, int damage, String done) {
        List<Combatant> enemies = IntStream.range(0, foes).mapToObj(i -> foe("foe" + i, 15 + i, 1000)).toList();

        assertThat(does(druid(2, bow(damage)), enemies)).containsExactly(done);
    }

    /** Three Hit Points are worth 3 less 3: any bow does more. */
    @ParameterizedTest
    @CsvSource({"3, Bow", "1000, Spike Growth"})
    void noMoreThanAnEnemyHasLeft(int hp, String done) {
        assertThat(does(druid(2, bow(2)), List.of(foe("one", 15, hp)))).containsExactly(done);
    }

    @ParameterizedTest
    @CsvSource({"true", "false"})
    void nothingForEnemiesThatFightFromAfar(boolean archers) {
        List<Combatant> enemies = archers
                ? List.of(archer("one", 15), archer("two", 16))
                : List.of(foe("one", 15, 1000), foe("two", 16, 1000));

        assertThat(does(druid(2, bow(1)), enemies)).containsExactly(archers ? BOW : SPIKES);
    }

    @ParameterizedTest
    @CsvSource({"PIERCING, Bow", "FIRE, Spike Growth"})
    void nothingForEnemiesThatThornsDoNotHurt(DamageType immuneTo, String done) {
        List<Combatant> enemies = IntStream.range(0, 2)
                .mapToObj(i -> new Combatant(creature("foe" + i, Side.ENEMY, 15 + i, 1000, claw("Claw", 20))
                        .damageResponses(Map.of(immuneTo, DamageResponse.IMMUNE)).build()))
                .toList();

        assertThat(does(druid(2, bow(1)), enemies)).containsExactly(done);
    }

    /** A friend between the two stands in every sphere that takes both: 16 less 5 less 3 is 8, which a bow of 15 beats and one of 12 does not. */
    @ParameterizedTest
    @CsvSource({"12, Spike Growth", "15, Bow"})
    void fiveOffForAFriendInMelee(int damage, String done) {
        Combatant friend = new Combatant(creature("friend", Side.PARTY, 14, 1000, claw("Sword", 20)).build());

        assertThat(does(druid(2, bow(damage)), List.of(foe("one", 12, 1000), friend, foe("two", 16, 1000)))).containsExactly(done);
    }

    /** The caster that fights in melee is one of them: 8, not 13, with the club in its hand. */
    @ParameterizedTest
    @CsvSource({"12, Spike Growth", "15, Club"})
    void fiveOffForTheCasterThatFightsThere(int damage, String done) {
        assertThat(does(druid(14, claw(CLUB, damage)), List.of(foe("one", 13, 1000), foe("two", 15, 1000)))).containsExactly(done);
    }
}
