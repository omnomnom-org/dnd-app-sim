package org.omnomnom.dnd.sim.domain.combat;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.omnomnom.dnd.sim.adapter.out.content.SqliteContentSource;
import org.omnomnom.dnd.sim.domain.opt.genome.Genome;
import org.omnomnom.dnd.sim.domain.opt.genome.Genomes;
import org.omnomnom.dnd.sim.domain.opt.genome.MartialCatalog;
import org.omnomnom.dnd.sim.testsupport.RecipeFactory;
import tools.jackson.databind.JsonNode;

/**
 * 220 seeded fights whose combatants are built by the real content layer (seed data, build compilers, class features,
 * spell catalog, reference fillers and compiled SRD monsters) and driven by the tactical AI. Each fight is compared
 * with the golden file {@code golden/build-sweep.json} by its number of events, its rounds and a SHA-256 of its
 * canonical events and final states, so a changed feature, AC, hit-point or slot value anywhere in the content layer
 * shows up as a diverging fight. Debugging works as for {@link SweepGoldenTest}.
 */
class BuildSweepGoldenTest {

    static SqliteContentSource source;

    @BeforeAll
    static void open() {
        source = SqliteContentSource.open();
    }

    @AfterAll
    static void close() {
        source.close();
    }

    /**
     * The sweep used to hold recipes no table would allow (a rogue in chain mail, a level 3 bard with Bless). Every
     * hero is now a genome that is its own repair: a legal character as it is written, built as the service builds one.
     */
    @Test
    void everyHeroOfTheSweepIsALegalCharacterAsWritten() throws Exception {
        RecipeFactory recipes = new RecipeFactory(source);
        int heroes = 0;
        for (JsonNode fight : FightGoldens.buildSweepFights()) {
            for (JsonNode combatant : fight.get("combatants")) {
                assertThat(combatant.has("martial") || combatant.has("caster")).as("a recipe compiled as written in " + fight.get("name")).isFalse();
                if (combatant.has(RecipeFactory.HERO)) {
                    heroes++;
                    Genome genome = RecipeFactory.genome(combatant);
                    MartialCatalog catalog = recipes.catalog(combatant.get(RecipeFactory.HERO).get("level").asInt());
                    assertThat(Genomes.repair(genome, catalog)).as(fight.get("name") + " " + combatant.get("id")).isEqualTo(genome);
                }
            }
        }
        assertThat(heroes).isGreaterThan(200);
    }

    @Test
    void everyBuildFightMatchesTheGoldenFile() throws Exception {
        JsonNode fights = FightGoldens.buildSweepFights();
        assertThat(fights.size()).isGreaterThanOrEqualTo(200);

        int totalEvents = FightGoldens.assertSweepMatches(FightGoldens.BUILD_SWEEP, fights, new RecipeFactory(source));

        assertThat(totalEvents).as("sweep should exercise a large number of events").isGreaterThan(5000);
    }
}
