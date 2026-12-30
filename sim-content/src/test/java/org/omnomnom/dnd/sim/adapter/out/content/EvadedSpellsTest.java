package org.omnomnom.dnd.sim.adapter.out.content;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.omnomnom.dnd.sim.domain.combat.AttackProfile;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.CombatantSpec;
import org.omnomnom.dnd.sim.domain.combat.Encounter;
import org.omnomnom.dnd.sim.domain.combat.FeatureFactory;
import org.omnomnom.dnd.sim.domain.combat.SaveAction;
import org.omnomnom.dnd.sim.domain.combat.TurnPolicy;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.event.EventLog;
import org.omnomnom.dnd.sim.domain.content.feature.EvasionFeature;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterCatalog;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterCompiler;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.grid.Grid;
import org.omnomnom.dnd.sim.domain.rng.LabeledRandom;

/**
 * The dragons' spells that ask for a Dexterity save, as the stat blocks have them, at a rogue of level 7 with Evasion. The same dice
 * fall for one without it, so what the one takes is measured by the other.
 */
class EvadedSpellsTest {

    private static final Cell LAIR = new Cell(20, 20);
    private static final String ROGUE = "rogue";

    static MonsterCatalog catalog;

    @BeforeAll
    static void load() {
        try (SqliteContentSource source = SqliteContentSource.open()) {
            catalog = MonsterCatalog.load(source);
        }
    }

    /** What the rogue takes when the spell is cast, and later at the end of its next turn. */
    private record Taken(int atOnce, int later) {}

    private static Taken taken(String slug, TurnPolicy casts, boolean evades, boolean succeeds) {
        CombatantSpec.Builder rogue = CombatantSpec.builder(ROGUE, ROGUE, Side.PARTY, 7, AbilityScores.of(10, 10, 10, 10, 10, 10), 5, 500)
                .saveBonuses(Map.of(Ability.DEX, succeeds ? 60 : -60)).position(new Cell(24, 20));
        if (evades) {
            rogue.features(List.of(FeatureFactory.shared(new EvasionFeature())));
        }
        Combatant spawned = MonsterCompiler.spawn(catalog.require(slug), new MonsterCompiler.Placement(slug, Side.ENEMY, LAIR));
        Combatant dragon = new Combatant(spawned.spec().toBuilder().legendaryActions(0).build());
        EventLog log = new EventLog();
        Encounter fight = Encounter.builder(Grid.open(40, 40), List.of(dragon, new Combatant(rogue.build())), new LabeledRandom(5))
                .policyFor(c -> c.id().equals(slug) ? casts : TurnPolicy.IDLE).sink(log).build();
        fight.runRound();
        fight.runRound();
        assertThat(log.of(CombatEvent.SpellCast.class)).as("one a day").hasSize(1);
        return new Taken(log.of(CombatEvent.SpellCast.class).getFirst().damage(),
                log.of(CombatEvent.AbilityUse.class).stream().mapToInt(CombatEvent.AbilityUse::damage).sum());
    }

    private static TurnPolicy uses(String slug, String spell) {
        SaveAction action = catalog.require(slug).saveActions().stream().filter(a -> a.name().equals(spell)).findFirst().orElseThrow();
        return api -> api.useSaveAction(action, new Cell(24, 20));
    }

    /**
     * Half of all that it does on a failed save, each kind of damage and what comes later rounded down by itself, and nothing on a
     * success. Only the Vitriolic Sphere does anything later.
     */
    @ParameterizedTest
    @CsvSource({"adult-red-dragon, Fireball, false", "adult-gold-dragon, Flame Strike, false", "adult-silver-dragon, Ice Storm, false",
            "adult-black-dragon, Vitriolic Sphere, true"})
    void aRogueEvadesTheSpellsOfTheDragons(String slug, String spell, boolean hurtsLater) {
        TurnPolicy casts = uses(slug, spell);
        Taken whole = taken(slug, casts, false, false);
        Taken evaded = taken(slug, casts, true, false);

        assertThat(whole.atOnce()).isGreaterThan(10);
        assertThat(whole.later() > 0).isEqualTo(hurtsLater);
        assertThat(evaded.atOnce()).isBetween((whole.atOnce() - 1) / 2, whole.atOnce() / 2);
        assertThat(evaded.later()).isEqualTo(whole.later() / 2);
        assertThat(taken(slug, casts, true, true)).isEqualTo(new Taken(0, 0));
        assertThat(taken(slug, casts, false, true).atOnce()).as("half for anybody else").isBetween((whole.atOnce() - 1) / 2, whole.atOnce() / 2);
    }

    /** The spell is at will: once is enough here. */
    private static TurnPolicy throwsOnce(AttackProfile knife) {
        AtomicBoolean thrown = new AtomicBoolean();
        return api -> {
            if (!thrown.get()) {
                thrown.set(api.attack(api.enemies().getFirst(), knife).isPresent());
            }
        };
    }

    /** An Ice Knife is no save for half: "must succeed on a Dexterity saving throw or take 2d6 Cold damage". */
    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void anIceKnifeIsNotForEvasion(boolean succeeds) {
        String slug = "adult-silver-dragon";
        AttackProfile knife = catalog.require(slug).routines().stream().flatMap(routine -> routine.slots().stream())
                .flatMap(slot -> slot.options().stream()).filter(attack -> attack.name().equals("Ice Knife")).findFirst().orElseThrow();
        Taken whole = taken(slug, throwsOnce(knife), false, succeeds);
        assertThat(whole.atOnce()).isPositive();
        assertThat(taken(slug, throwsOnce(knife), true, succeeds)).isEqualTo(whole);
    }
}
