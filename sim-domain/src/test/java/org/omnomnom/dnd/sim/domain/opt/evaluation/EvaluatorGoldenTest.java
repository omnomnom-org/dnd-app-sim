package org.omnomnom.dnd.sim.domain.opt.evaluation;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.omnomnom.dnd.sim.adapter.out.content.SqliteContentSource;
import org.omnomnom.dnd.sim.domain.opt.genome.Genome;
import org.omnomnom.dnd.sim.domain.opt.genome.Genomes;
import org.omnomnom.dnd.sim.testsupport.GoldenFile;
import tools.jackson.databind.JsonNode;

/**
 * Compares the solo and party evaluators with the golden file {@code golden/eval.json} for 24 caster heroes (6 classes
 * at levels 3, 5, 11 and 17) over the real scenario library and reference parties. Every metric, confidence interval
 * and run count must be what was recorded, so any change to a scenario, a party template, the common-random-number
 * seeding, the metric extraction or the fights themselves shows up.
 */
class EvaluatorGoldenTest {

    static SqliteContentSource source;
    static EvaluatorGoldens goldens;

    @BeforeAll
    static void open() throws Exception {
        source = SqliteContentSource.open();
        goldens = new EvaluatorGoldens(source);
    }

    @AfterAll
    static void close() {
        source.close();
    }

    /** The heroes used to be caster recipes compiled as written; each is now a genome that is its own repair. */
    @Test
    void everyHeroOfTheInputIsALegalCharacterAsWritten() {
        assertThat(goldens.heroes()).hasSize(48).allSatisfy(hero -> {
            Genome genome = EvaluatorGoldens.genome(hero);
            assertThat(Genomes.repair(genome, goldens.catalog(hero.get("level").asInt()))).as(hero.get("name").asString()).isEqualTo(genome);
            assertThat(hero.get("name").asString()).isEqualTo(genome.classSlug().code() + "-" + hero.get("level").asInt());
        });
    }

    @Test
    void soloAndPartyEvaluatorsMatchTheGoldenFile() {
        JsonNode recorded = GoldenFile.load(EvaluatorGoldens.FILE).get("results");
        JsonNode heroes = goldens.heroes();
        assertThat(recorded.size()).isEqualTo(heroes.size()).isEqualTo(4 * 12);

        for (int i = 0; i < heroes.size(); i++) {
            JsonNode hero = heroes.get(i);
            GoldenFile.assertMatches(EvaluatorGoldens.FILE, hero.get("name").asString(), recorded.get(i), goldens.hero(hero));
        }
    }
}
