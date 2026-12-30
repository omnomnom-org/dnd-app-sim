package org.omnomnom.dnd.sim.domain.opt.campaign;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.omnomnom.dnd.sim.adapter.out.content.SqliteContentSource;
import org.omnomnom.dnd.sim.domain.ai.TacticalPolicy;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.Encounter;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterCatalog;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.opt.genome.Genome;
import org.omnomnom.dnd.sim.domain.opt.genome.Genomes;
import org.omnomnom.dnd.sim.domain.opt.genome.MartialCatalog;
import org.omnomnom.dnd.sim.domain.rng.LabeledRandom;
import org.omnomnom.dnd.sim.domain.rng.Seeds;
import org.omnomnom.dnd.sim.domain.scenario.Scenario;
import org.omnomnom.dnd.sim.testsupport.ReferenceBuilds;

/** A day as {@link Campaign} plays it, beside the same day played here step by step as docs/scenarios.md tells it. */
class PlayedDayTest {

    private static final int DAYS = 48;

    /** The size of the dice is written out here: a class's own (12, 10, 8 or 6), and as many as the hero's level. */
    @ParameterizedTest
    @CsvSource({"barbarian, 5, 12", "paladin, 5, 10", "monk, 5, 8", "sorcerer, 5, 6", "wizard, 11, 6", "druid, 11, 8"})
    void aDayIsItsFightsInOrderWithTheHeroRestingBetweenThem(String build, int level, int hitDieSides) {
        Genome genome = ReferenceBuilds.ALL.stream().filter(b -> b.name().equals(build)).findFirst().orElseThrow().genome();
        try (SqliteContentSource source = SqliteContentSource.open()) {
            MartialCatalog catalog = MartialCatalog.load(source, MonsterCatalog.load(source), level);

            List<Integer> withoutASeed = IntStream.range(0, DAYS)
                    .map(day -> cleared(Genomes.build(genome, catalog, "hero"), catalog, hitDieSides, "day", day)).boxed().toList();
            List<Integer> seeded = IntStream.range(0, DAYS)
                    .map(day -> cleared(Genomes.build(genome, catalog, "hero"), catalog, hitDieSides, "day", 9L, day)).boxed().toList();

            // Of the two lists together: a hero may be strong enough to win every day of one of them.
            assertThat(Stream.concat(withoutASeed.stream(), seeded.stream())).as("days that end early and days that do not")
                    .contains(4).anyMatch(n -> n < 4);
            assertPlayed(Campaign.evaluateAdventuringDay(genome, catalog, DAYS), withoutASeed);
            assertPlayed(Campaign.evaluateAdventuringDay(genome, catalog, DAYS, 9L), seeded);
        }
    }

    private static void assertPlayed(Campaign.Result result, List<Integer> cleared) {
        assertThat(result.avgEncountersCleared()).isEqualTo(cleared.stream().mapToInt(n -> n).average().orElseThrow());
        assertThat(result.dayWinRate()).isEqualTo((double) cleared.stream().filter(n -> n == 4).count() / DAYS);
    }

    /** @param day what the day is seeded from; a fight of it from that and its number */
    private static int cleared(Combatant hero, MartialCatalog catalog, int hitDieSides, Object... day) {
        HitDice dice = new HitDice(hero.level(), hitDieSides, new LabeledRandom(Seeds.seedFrom(day)).stream("hero:hit-dice"));
        List<Scenario> fights = catalog.dayScenarios();
        for (int i = 0; i < fights.size(); i++) {
            if (i > 0) {
                hero.leaveTheFight();
                hero.clearForm();
                hero.shortRest(i == 3); // before the fourth fight, the last
                dice.spendOn(hero);
            }
            List<Object> seed = new ArrayList<>(List.of(day));
            seed.add(i);
            if (!wins(hero, fights.get(i), Seeds.seedFrom(seed.toArray()))) {
                return i;
            }
        }
        return fights.size();
    }

    private static boolean wins(Combatant hero, Scenario fight, long seed) {
        hero.setPosition(fight.heroStart());
        List<Combatant> all = new ArrayList<>(List.of(hero));
        all.addAll(fight.spawnEnemies());
        return Encounter.builder(fight.grid(), all, new LabeledRandom(seed)).policyFor(c -> TacticalPolicy.DEFAULT).build().run(50).winner() == Side.PARTY
                && hero.isInTheFight();
    }
}
