package org.omnomnom.dnd.sim.domain.opt;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.omnomnom.dnd.sim.adapter.out.content.SqliteContentSource;
import org.omnomnom.dnd.sim.testsupport.GoldenFile;
import org.omnomnom.dnd.sim.testsupport.GoldenStamp;
import tools.jackson.databind.JsonNode;

/**
 * Compares the optimizer with the golden file {@code golden/opt.json}: chains of genome operators draw for draw,
 * every class at every checkpoint level through {@code Genomes.build} and the solo evaluator, the NSGA-II sort and
 * crowding cores on tied synthetic points, full NSGA-II runs (every individual's genome, objectives, rank, crowding
 * and fitness) with their reports, rescoring and campaign annotation, the adventuring day and the anchor. Random
 * streams, selection order, sort stability and every fight behind an evaluation have to stay as they were for the
 * populations to match.
 */
class OptimizerGoldenTest {

    static SqliteContentSource source;
    static OptimizerGoldens goldens;
    static JsonNode recorded;

    @BeforeAll
    static void open() throws Exception {
        source = SqliteContentSource.open();
        goldens = new OptimizerGoldens(source);
        recorded = GoldenFile.load(OptimizerGoldens.FILE);
    }

    @AfterAll
    static void close() {
        source.close();
    }

    private static void assertRecorded(String part, JsonNode actual) {
        GoldenFile.assertMatches(OptimizerGoldens.FILE, part, recorded.get(part), actual);
    }

    @Test
    void theGoldenFileHoldsItsStampTheSixPartsAndNothingElse() {
        assertThat(recorded.propertyNames()).containsExactly(
                GoldenStamp.MEMBER, OptimizerGoldens.OPERATORS, OptimizerGoldens.BUILDS, OptimizerGoldens.SORT_CASES, OptimizerGoldens.RUNS,
                OptimizerGoldens.CAMPAIGN_CASES, OptimizerGoldens.ANCHORS);
    }

    /**
     * A run that ends with one build, or days nobody clears, hold the optimizer to very little. Which inputs give
     * varied outcomes depends on the scenario library, so this is checked on what is recorded.
     */
    @Test
    void theRecordedRunsAndDaysHaveEnoughInThemToHoldTheOptimizer() {
        String chooseAgain = "choose the run specs and the day cases of reference/opt-input.json again (see docs/porting.md)";
        long variedRuns = recorded.get(OptimizerGoldens.RUNS).valueStream()
                .filter(run -> distinct(run.get("population"), "key") >= 4 && distinct(run.get("population"), "rank") >= 2
                        && distinct(run.get("front"), "key") >= 2)
                .count();
        assertThat(variedRuns).as("runs that end with several builds on more than one rank: " + chooseAgain).isGreaterThanOrEqualTo(2);

        List<Double> dayWinRates = recorded.get(OptimizerGoldens.CAMPAIGN_CASES).valueStream()
                .map(c -> c.get("result").get("dayWinRate").asDouble())
                .toList();
        assertThat(dayWinRates.stream().filter(rate -> rate == 0).count())
                .as("builds that never clear the day: " + chooseAgain).isGreaterThanOrEqualTo(5);
        assertThat(dayWinRates.stream().filter(rate -> rate > 0).count())
                .as("builds that clear the day at least once: " + chooseAgain).isGreaterThanOrEqualTo(5);
    }

    private static long distinct(JsonNode individuals, String property) {
        return individuals.valueStream().map(individual -> individual.get(property)).distinct().count();
    }

    @Test
    void genomeOperatorsDrawForDraw() {
        JsonNode chains = goldens.operators();
        assertThat(chains.size()).isEqualTo(90);
        assertRecorded(OptimizerGoldens.OPERATORS, chains);
    }

    @Test
    void sortAndCrowdingCoresMatchOnTiedPoints() {
        JsonNode cases = goldens.sortCases();
        assertThat(cases.size()).isEqualTo(6);
        assertRecorded(OptimizerGoldens.SORT_CASES, cases);
    }

    @Test
    void everyClassAtEveryCheckpointMatchesThroughTheSoloEvaluator() {
        JsonNode builds = goldens.builds();
        assertThat(builds.size()).isEqualTo(4 * 12 * 4);
        assertRecorded(OptimizerGoldens.BUILDS, builds);
    }

    @Test
    void nsga2RunsReportsRescoringAndCampaignAnnotationMatch() {
        JsonNode runs = goldens.runs();
        assertThat(runs.size()).isEqualTo(5);
        assertRecorded(OptimizerGoldens.RUNS, runs);
    }

    @Test
    void adventuringDayMatches() {
        JsonNode cases = goldens.campaignCases();
        assertThat(cases.size()).isEqualTo(16 + 48);
        assertRecorded(OptimizerGoldens.CAMPAIGN_CASES, cases);
    }

    @Test
    void anchorAndNormalizationMatch() {
        JsonNode anchors = goldens.anchors();
        assertThat(anchors.size()).isEqualTo(2);
        assertRecorded(OptimizerGoldens.ANCHORS, anchors);
    }
}
