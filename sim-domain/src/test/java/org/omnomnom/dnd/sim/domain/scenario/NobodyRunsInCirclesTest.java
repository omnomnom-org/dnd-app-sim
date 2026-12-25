package org.omnomnom.dnd.sim.domain.scenario;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.omnomnom.dnd.sim.adapter.out.content.SqliteContentSource;
import org.omnomnom.dnd.sim.domain.ai.TacticalPolicy;
import org.omnomnom.dnd.sim.domain.combat.AttackKind;
import org.omnomnom.dnd.sim.domain.combat.AttackProfile;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.CombatantSpec;
import org.omnomnom.dnd.sim.domain.combat.Encounter;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.event.EventLog;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellcastingSpec;
import org.omnomnom.dnd.sim.domain.content.build.SpellCatalog;
import org.omnomnom.dnd.sim.domain.content.feature.CunningActionFeature;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.rng.LabeledRandom;

/**
 * Creatures of both sides step away once their action is spent, and still every fight is fought to its end: none stands at the round cap
 * because somebody ran and somebody followed.
 */
class NobodyRunsInCirclesTest {

    private static final int ROUND_CAP = 50;
    private static final int FIGHTS = 200;
    private static final AttackProfile SWORD = weapon("Sword", AttackKind.MELEE).reachFt(5).build();
    private static final AttackProfile BOW = weapon("Bow", AttackKind.RANGED).rangeFt(150).build();
    private static final AttackProfile JAVELIN = weapon("Javelin", AttackKind.RANGED).rangeFt(30).rangeLongFt(120).build();

    private static AttackProfile.Builder weapon(String name, AttackKind kind) {
        return AttackProfile.builder(name, kind, 5, Dice.of(1, 8, 3), DamageType.SLASHING);
    }

    /** Who may be in a fight, on either side: whoever keeps its distance, whoever is gone after its blow, and those they do it to. */
    private enum Kind {
        ARCHER, CASTER, RAIDER, RUNNER, SWORDSMAN, THROWER, SLOW_ARCHER;

        CombatantSpec.Builder give(CombatantSpec.Builder spec) {
            return switch (this) {
                case ARCHER -> spec.attacks(List.of(BOW));
                case SLOW_ARCHER -> spec.attacks(List.of(BOW, SWORD)).speedFt(20);
                case CASTER -> spec.spellcasting(new SpellcastingSpec(Ability.INT, List.of(new SpellcastingSpec.Slot(1, 2)),
                        List.of(SpellCatalog.FIRE_BOLT), List.of(SpellCatalog.BURNING_HANDS), false));
                case RAIDER -> spec.attacks(List.of(SWORD)).speedFt(40).features(List.of(() -> new CunningActionFeature(true)));
                case RUNNER -> spec.attacks(List.of(SWORD)).speedFt(50);
                case SWORDSMAN -> spec.attacks(List.of(SWORD));
                case THROWER -> spec.attacks(List.of(SWORD, JAVELIN));
            };
        }
    }

    private static Combatant any(Random random, String id, Side side, Cell at) {
        Kind kind = Kind.values()[random.nextInt(Kind.values().length)];
        return new Combatant(kind.give(CombatantSpec.builder(id, id + " " + kind, side, 5, AbilityScores.of(12, 14, 12, 16, 10, 10), 14, 20 + random.nextInt(40))
                .position(at)).build());
    }

    private static List<Combatant> creatures(Random random, MapLayout map) {
        List<Combatant> all = new ArrayList<>();
        for (Side side : List.of(Side.PARTY, Side.ENEMY)) {
            List<Cell> starts = new ArrayList<>(side == Side.PARTY ? map.partyStarts() : map.enemyStarts());
            Collections.shuffle(starts, random);
            int many = 1 + random.nextInt(Math.min(4, starts.size()));
            for (int i = 0; i < many; i++) {
                all.add(any(random, side.name().toLowerCase(Locale.ROOT) + i, side, starts.get(i)));
            }
        }
        return all;
    }

    @Test
    void fightsOfArchersAndRaidersOnBothSidesComeToAnEnd() {
        int steppedAway = 0;
        int disengaged = 0;
        for (int seed = 1; seed <= FIGHTS; seed++) {
            Random random = new Random(seed);
            MapLayout map = Maps.all().get(seed % Maps.all().size());
            EventLog log = new EventLog();
            List<Combatant> all = creatures(random, map);
            var result = Encounter.builder(map.grid(), all, new LabeledRandom(seed)).policyFor(c -> TacticalPolicy.DEFAULT).sink(log).build().run(ROUND_CAP);

            assertThat(result.rounds()).as("fight %d of %s", seed, all.stream().map(Combatant::name).toList()).isLessThan(ROUND_CAP);
            assertThat(result.winner()).as("fight %d", seed).isNotNull();
            disengaged += (int) log.of(CombatEvent.AbilityUse.class).stream().filter(use -> use.ability().equals("Disengage")).count();
            steppedAway += walksAfterAnAttack(log.events());
        }
        assertThat(steppedAway).as("walks after an attack").isGreaterThan(FIGHTS / 2);
        assertThat(disengaged).as("Disengages").isGreaterThan(20);
    }

    /** Walks of somebody that has attacked or cast on the same turn. */
    private static int walksAfterAnAttack(List<CombatEvent> events) {
        int walks = 0;
        String acted = null;
        for (CombatEvent event : events) {
            switch (event) {
                case CombatEvent.Turn turn -> acted = null;
                case CombatEvent.Attack attack -> acted = attack.attacker();
                case CombatEvent.SpellCast cast -> acted = cast.caster();
                case CombatEvent.Move move -> walks += move.id().equals(acted) ? 1 : 0;
                default -> { /* no other event says who attacked or walked */ }
            }
        }
        return walks;
    }

    /** Every hero of the spread in every scenario of both libraries, once. */
    @ParameterizedTest
    @ValueSource(ints = {3, 5, 11, 17})
    void noFightOfTheLibrariesStandsAtTheRoundCap(int level) {
        try (SqliteContentSource source = SqliteContentSource.open()) {
            Spread spread = new Spread(source);
            List<Spread.Played> played = new ArrayList<>(spread.solo(level, 1));
            played.addAll(spread.party(level, 1));

            assertThat(played).hasSizeGreaterThan(300).allSatisfy(fight -> assertThat(fight.rounds()).isLessThan(ROUND_CAP));
        }
    }
}
