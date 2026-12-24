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

    /** What to do when the day of a level is cleared by every build of the input, or by none. */
    private static final String THE_DAY_TELLS_NOBODY_APART =
            "The day cases are all 192 builds of the input, so choosing the inputs again changes nothing: this is a finding about"
                    + " the adventuring day at that level, which no longer tells builds apart. If the change was not meant to move a"
                    + " fight, fix the code. If it was, run `./gradlew :sim-domain:scenarioCensus`, read which of the day's four fights"
                    + " stops everybody (or nobody) and take that to the owner of the project: see \"When the day tells nobody apart\""
                    + " in docs/scenarios.md. Do not change the builds, the days a case plays or this assertion to pass.";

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
     * varied outcomes depends on the scenario library and on the engine, so this is checked on what is recorded. The
     * generator of the inputs chooses four runs that end on three fronts (a random population sorted, and the first
     * selection of survivors: a run of several generations ends on one front whatever the library) and gives every
     * build of the input its days.
     *
     * <p>The two halves fail differently. A run that no longer holds enough is a matter of the seed, and the generator
     * chooses another. The days are those of all 192 builds of the input, so there is nothing to choose again: a level
     * at which every build clears the day, or none does, is a finding about the day at that level.
     */
    @Test
    void theRecordedRunsAndDaysHaveEnoughInThemToHoldTheOptimizer() {
        String chooseAgain = "choose the inputs again with ./gradlew :sim-domain:chooseGoldenInputs, then record (see docs/porting.md)";
        long runsOnThreeFronts = recorded.get(OptimizerGoldens.RUNS).valueStream()
                .filter(run -> distinct(run.get("population"), "key") >= 4 && distinct(run.get("population"), "rank") >= 3
                        && distinct(run.get("front"), "key") >= 2)
                .count();
        assertThat(runsOnThreeFronts).as("runs that end with four builds, two of them on the front, and three ranks: " + chooseAgain)
                .isGreaterThanOrEqualTo(4);
        long longRuns = recorded.get(OptimizerGoldens.RUNS).valueStream()
                .filter(run -> run.get("report").get("config").get("generations").asInt() >= 4 && distinct(run.get("population"), "key") >= 4)
                .count();
        assertThat(longRuns).as("runs of four generations or more that end with four builds: " + chooseAgain).isGreaterThanOrEqualTo(2);

        List<JsonNode> days = recorded.get(OptimizerGoldens.CAMPAIGN_CASES).valueStream().toList();
        assertThat(days.stream().filter(c -> dayWinRate(c) == 0).count())
                .as("builds that never clear the day. " + THE_DAY_TELLS_NOBODY_APART).isGreaterThanOrEqualTo(5);
        assertThat(days.stream().filter(c -> dayWinRate(c) > 0).count())
                .as("builds that clear the day at least once. " + THE_DAY_TELLS_NOBODY_APART).isGreaterThanOrEqualTo(5);
        for (int level : new int[] {3, 5, 11, 17}) {
            List<JsonNode> atLevel = days.stream().filter(c -> c.get("level").asInt() == level).toList();
            assertThat(atLevel).as("day cases at level %d", level).hasSize(48)
                    .as("at level %d a build that clears a day and one that never does. %s", level, THE_DAY_TELLS_NOBODY_APART)
                    .anyMatch(c -> dayWinRate(c) > 0).anyMatch(c -> dayWinRate(c) == 0);
        }
    }

    private static double dayWinRate(JsonNode dayCase) {
        return dayCase.get("result").get("dayWinRate").asDouble();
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
        assertThat(runs.size()).isEqualTo(6);
        assertRecorded(OptimizerGoldens.RUNS, runs);
    }

    @Test
    void adventuringDayMatches() {
        JsonNode cases = goldens.campaignCases();
        assertThat(cases.size()).isEqualTo(4 * 48);
        assertRecorded(OptimizerGoldens.CAMPAIGN_CASES, cases);
    }

    @Test
    void anchorAndNormalizationMatch() {
        JsonNode anchors = goldens.anchors();
        assertThat(anchors.size()).isEqualTo(2);
        assertRecorded(OptimizerGoldens.ANCHORS, anchors);
    }
}
