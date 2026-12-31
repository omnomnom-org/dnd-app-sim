package org.omnomnom.dnd.sim.adapter.out.content;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.omnomnom.dnd.sim.domain.ai.TacticalPolicy;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.CombatantSpec;
import org.omnomnom.dnd.sim.domain.combat.Encounter;
import org.omnomnom.dnd.sim.domain.combat.LegendaryOption;
import org.omnomnom.dnd.sim.domain.combat.SaveAction;
import org.omnomnom.dnd.sim.domain.combat.TurnPolicy;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.event.EventLog;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterCatalog;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterCompiler;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.grid.Grid;
import org.omnomnom.dnd.sim.domain.rng.LabeledRandom;

/** What a boss of the library takes between turns when those in front of it nearly always save, and when they nearly always fail. */
class BossSaveChoicesTest {

    private static final Cell LAIR = new Cell(20, 20);
    private static final int HIT_POINTS = 5000;

    private static MonsterCatalog catalog;

    @BeforeAll
    static void load() {
        try (SqliteContentSource source = SqliteContentSource.open()) {
            catalog = MonsterCatalog.load(source);
        }
    }

    /** The boss, which stays where it is. */
    private static Combatant boss(String slug) {
        Combatant spawned = MonsterCompiler.spawn(catalog.require(slug), new MonsterCompiler.Placement(slug, Side.ENEMY, LAIR));
        return new Combatant(spawned.spec().toBuilder().speedFt(0).build());
    }

    /** One that does nothing, and needs {@code needs} or more on the d20 against that save action of the boss. */
    private static Combatant hero(String id, Combatant boss, String action, int needs, Cell at) {
        SaveAction asked = Stream.concat(boss.spec().saveActions().stream(), boss.spec().legendaryOptions().stream().map(LegendaryOption::saveAction))
                .filter(a -> a != null && a.name().equals(action)).findFirst().orElseThrow();
        return new Combatant(CombatantSpec.builder(id, id, Side.PARTY, 17, AbilityScores.allTens(), 18, HIT_POINTS)
                .saveBonuses(Map.of(asked.save(), asked.dc() - needs)).position(at).build());
    }

    private static EventLog oneRound(Combatant boss, Combatant... heroes) {
        List<Combatant> all = new ArrayList<>(List.of(heroes));
        all.add(boss);
        EventLog log = new EventLog();
        Encounter.builder(Grid.open(60, 60), all, new LabeledRandom(5))
                .policyFor(c -> c == boss ? TacticalPolicy.DEFAULT : TurnPolicy.IDLE).sink(log).build().runRound();
        return log;
    }

    /** Its bolt goes past the one who saves on a 2 to the one behind who fails: its tentacles reach neither. */
    @Test
    void theKrakenTakesTheBoltAtTheOneWhoFails() {
        Combatant kraken = boss("kraken");
        Combatant near = hero("near", kraken, "Lightning Strike", 2, new Cell(32, 20));
        Combatant far = hero("far", kraken, "Lightning Strike", 30, new Cell(36, 20));

        EventLog log = oneRound(kraken, near, far);

        assertThat(log.of(CombatEvent.AbilityUse.class)).extracting(CombatEvent.AbilityUse::ability).hasSizeGreaterThan(1)
                .containsOnly("Lightning Strike");
        assertThat(near.hp()).isEqualTo(HIT_POINTS);
        assertThat(far.hp()).isLessThan(HIT_POINTS);
    }

    /** Two heroes beside it: the dragon claps at two who fail, and bites one of two who save on a 2. */
    @ParameterizedTest
    @CsvSource({"30, Thunderclap, 0", "2, , 2"})
    void theBronzeDragonClapsAtThoseWhoFailAndBitesThoseWhoSave(int needs, String clap, int bites) {
        Combatant dragon = boss("adult-bronze-dragon");
        Combatant one = hero("one", dragon, "Thunderclap", needs, new Cell(19, 20));
        Combatant other = hero("other", dragon, "Thunderclap", needs, new Cell(19, 21));

        EventLog log = oneRound(dragon, one, other);

        assertThat(log.of(CombatEvent.Legendary.class)).hasSize(bites);
        assertThat(log.of(CombatEvent.AbilityUse.class)).extracting(CombatEvent.AbilityUse::ability)
                .filteredOn("Thunderclap"::equals).hasSize(clap == null ? 0 : 2);
    }
}
