package org.omnomnom.dnd.sim.domain.opt.report;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.omnomnom.dnd.sim.adapter.out.content.SqliteContentSource;
import org.omnomnom.dnd.sim.domain.content.build.FightingStyle;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterCatalog;
import org.omnomnom.dnd.sim.domain.core.RulesVersion;
import org.omnomnom.dnd.sim.domain.opt.campaign.Campaign;
import org.omnomnom.dnd.sim.domain.opt.evaluation.Anchor;
import org.omnomnom.dnd.sim.domain.opt.evaluation.EvalResult;
import org.omnomnom.dnd.sim.domain.opt.evaluation.Objectives;
import org.omnomnom.dnd.sim.domain.opt.evaluation.SoloEvaluator;
import org.omnomnom.dnd.sim.domain.opt.genome.BuildClass;
import org.omnomnom.dnd.sim.domain.opt.genome.Genome;
import org.omnomnom.dnd.sim.domain.opt.genome.Genomes;
import org.omnomnom.dnd.sim.domain.opt.genome.MartialCatalog;
import org.omnomnom.dnd.sim.domain.opt.search.Nsga2;
import org.omnomnom.dnd.sim.domain.opt.search.TestPopulations;
import org.omnomnom.dnd.sim.domain.rng.LabeledRandom;
import org.omnomnom.dnd.sim.domain.scenario.LibraryVersion;
import org.omnomnom.dnd.sim.testsupport.ReferenceBuilds;

/** Ports of {@code reports.spec.ts}, {@code roles.spec.ts} and {@code campaign.spec.ts}. */
class ReportsTest {

    static MartialCatalog catalog3;
    static MartialCatalog catalog5;

    @BeforeAll
    static void open() {
        try (SqliteContentSource source = SqliteContentSource.open()) {
            MonsterCatalog monsters = MonsterCatalog.load(source);
            catalog3 = MartialCatalog.load(source, monsters, 3);
            catalog5 = MartialCatalog.load(source, monsters, 5);
        }
    }

    // ---- a population made by hand: who dominates whom is chosen here, so no fight decides what these tests see ----

    private static Genome build(BuildClass buildClass, String weapon) {
        return new Genome(buildClass, List.of(0, 1, 2, 3, 4, 5), weapon, null, false, false, null);
    }

    private static final Genome FIGHTER = build(BuildClass.FIGHTER, "Longsword");
    private static final Genome BRUISER = build(BuildClass.BARBARIAN, "Greataxe");
    private static final Genome ROGUE = build(BuildClass.ROGUE, "Rapier");
    private static final Genome RANGER = build(BuildClass.RANGER, "Longbow");
    private static final Genome PALADIN = build(BuildClass.PALADIN, "Longsword");
    private static final Genome MONK = build(BuildClass.MONK, "Shortsword");

    /**
     * Seven individuals, six builds. The fighter, the bruiser and the rogue are each best at something, so none
     * dominates another (rank 0). The fighter dominates the ranger (rank 1), the ranger the paladin (rank 2), the
     * paladin the monk (rank 3). The fighter is in the population twice, as an elite that survived a generation is.
     */
    static final Nsga2.Result RESULT = TestPopulations.of(
            new TestPopulations.Member(FIGHTER, 0.9, 40, 0.6, -5, 0),
            new TestPopulations.Member(BRUISER, 0.8, 60, 0.3, -4, 0),
            new TestPopulations.Member(ROGUE, 0.7, 30, 0.8, -6, 0),
            new TestPopulations.Member(RANGER, 0.6, 35, 0.5, -6, 0),
            new TestPopulations.Member(PALADIN, 0.5, 20, 0.4, -8, 0),
            new TestPopulations.Member(MONK, 0.2, 10, 0.1, -9, 0),
            new TestPopulations.Member(FIGHTER, 0.9, 40, 0.6, -5, 0));

    private static Map<String, Integer> rankByBuild(List<Reports.Entry> entries) {
        Map<String, Integer> ranks = new LinkedHashMap<>();
        entries.forEach(e -> ranks.put(e.genome().classSlug().code(), e.rank()));
        return ranks;
    }

    private static Map<String, Double> w(Object... pairs) {
        Map<String, Double> m = new LinkedHashMap<>();
        for (int i = 0; i < pairs.length; i += 2) {
            m.put((String) pairs[i], ((Number) pairs[i + 1]).doubleValue());
        }
        return m;
    }

    // ---- weightedScore ---------------------------------------------------------------------------

    private static final Map<String, double[]> BOUNDS = new LinkedHashMap<>();

    static {
        BOUNDS.put("reliability", new double[] {0, 1});
        BOUNDS.put("offense", new double[] {0, 100});
        BOUNDS.put("survival", new double[] {0, 1});
        BOUNDS.put("efficiency", new double[] {-10, 0});
        BOUNDS.put("control", new double[] {0, 10});
        BOUNDS.put("support", new double[] {0, 10});
    }

    @Test
    void aDominantPointScoresOneAndTheWorstZero() {
        assertThat(Reports.weightedScore(new double[] {1, 100, 1, 0, 10, 10}, BOUNDS, Reports.equalWeights())).isCloseTo(1, within(1e-10));
        assertThat(Reports.weightedScore(new double[] {0, 0, 0, -10, 0, 0}, BOUNDS, Reports.equalWeights())).isCloseTo(0, within(1e-10));
    }

    @Test
    void weightsShiftTheRanking() {
        double[] a = {0.5, 100, 0, -5, 0, 0};
        double[] b = {0.5, 0, 1, -5, 0, 0};
        Map<String, Double> offense = w("reliability", 0, "offense", 1, "survival", 0, "efficiency", 0);
        Map<String, Double> survival = w("reliability", 0, "offense", 0, "survival", 1, "efficiency", 0);
        assertThat(Reports.weightedScore(a, BOUNDS, offense)).isGreaterThan(Reports.weightedScore(b, BOUNDS, offense));
        assertThat(Reports.weightedScore(b, BOUNDS, survival)).isGreaterThan(Reports.weightedScore(a, BOUNDS, survival));
    }

    @Test
    void anObjectiveWithoutBoundsOrWeightIsSkippedAndNoWeightScoresZero() {
        Map<String, double[]> partial = new LinkedHashMap<>(BOUNDS);
        partial.remove("offense");
        assertThat(Reports.weightedScore(new double[] {1, 100, 1, 0, 10, 10}, partial, w("offense", 1))).isZero();
        assertThat(Reports.weightedScore(new double[] {1, 100, 1, 0, 10, 10}, BOUNDS, Map.of())).isZero();
        // A degenerate range (min == max) scores the middle.
        assertThat(Reports.weightedScore(new double[] {7}, Map.of("reliability", new double[] {3, 3}), w("reliability", 1))).isEqualTo(0.5);
    }

    // ---- describe --------------------------------------------------------------------------------

    @Test
    void describeSummarizesClassGearAndTopAbilities() {
        // Strength 15 and Dexterity 14 from the array, +2 and +1 from the background; no feat before level 4.
        String text = Reports.describe(new Genome(BuildClass.BARBARIAN, List.of(0, 1, 2, 3, 4, 5), "Greatsword", null, false, true, null),
                catalog3);
        assertThat(text).isEqualTo("L3 barbarian — Greatsword (2H), unarmored — STR 17, DEX 15");
    }

    @Test
    void describeListsShieldArmorAndFightingStyle() {
        String text = Reports.describe(new Genome(BuildClass.FIGHTER, List.of(2, 1, 0, 3, 4, 5), "Longsword", "Chain Mail", true, false,
                FightingStyle.DEFENSE), catalog5);
        // Constitution 15 and Dexterity 14, the background's +2 and +1, and the fighter's feat at level 4 on Constitution.
        assertThat(text).isEqualTo("L5 fighter — Longsword, shield, Chain Mail, defense — CON 19, DEX 15");
    }

    // ---- buildReport -----------------------------------------------------------------------------

    @Test
    void producesAWellFormedReport() {
        Map<String, Object> config = new LinkedHashMap<>();
        config.put("level", 3);
        config.put("scenarioId", "l3-goblins");
        Reports.Report report = Reports.build(RESULT, config, catalog3);
        assertThat(report.version()).isEqualTo(Reports.VERSION);
        assertThat(report.runKey()).matches("[0-9a-f]{8}");
        assertThat(report.objectiveNames()).containsExactly("reliability", "offense", "survival", "efficiency", "control", "support");
        assertThat(report.paretoFront()).hasSize(4).allMatch(e -> e.rank() == 0);
        assertThat(report.leaderboard()).isNotEmpty().hasSizeLessThanOrEqualTo(20);
    }

    @Test
    void anEntryCarriesTheRankOfItsIndividual() {
        Reports.Report report = Reports.build(RESULT, Map.of(), catalog3);
        assertThat(rankByBuild(report.leaderboard())).containsOnly(
                Map.entry("fighter", 0), Map.entry("barbarian", 0), Map.entry("rogue", 0),
                Map.entry("ranger", 1), Map.entry("paladin", 2), Map.entry("monk", 3));
        assertThat(rankByBuild(report.paretoFront())).containsOnlyKeys("fighter", "barbarian", "rogue");
    }

    @Test
    void theBoundsOfAnObjectiveSpanTheWholePopulationNotOnlyTheFront() {
        Reports.Report report = Reports.build(RESULT, Map.of(), catalog3);
        // The monk is the worst at everything and far from the front.
        assertThat(report.objectiveBounds().get("reliability")).containsExactly(0.2, 0.9);
        assertThat(report.objectiveBounds().get("offense")).containsExactly(10, 60);
        assertThat(report.objectiveBounds().get("survival")).containsExactly(0.1, 0.8);
        assertThat(report.objectiveBounds().get("efficiency")).containsExactly(-9, -4);
    }

    @Test
    void theLeaderboardIsSortedAndDeduplicated() {
        Reports.Report report = Reports.build(RESULT, Map.of(), catalog3);
        for (int i = 1; i < report.leaderboard().size(); i++) {
            assertThat(report.leaderboard().get(i - 1).weightedScore()).isGreaterThanOrEqualTo(report.leaderboard().get(i).weightedScore());
        }
        List<String> keys = report.leaderboard().stream().map(Reports.Entry::key).toList();
        // Seven individuals, one of them a repeat: six entries.
        assertThat(new HashSet<>(keys)).hasSameSizeAs(keys).hasSize(6);
    }

    @Test
    void theLeaderboardSizeIsHonored() {
        List<Reports.Entry> topThree = Reports.build(RESULT, Map.of(), catalog3, Reports.equalWeights(), 3).leaderboard();
        // The three kept are the three that score highest among all six.
        assertThat(topThree).hasSize(3)
                .containsExactlyElementsOf(Reports.build(RESULT, Map.of(), catalog3).leaderboard().subList(0, 3));
    }

    @Test
    void rescoreReweightsWithoutResimulatingAndKeepsTheBuilds() {
        Reports.Report report = Reports.build(RESULT, Map.of(), catalog3);
        Reports.Report survival = Reports.rescore(report, w("reliability", 0, "offense", 0, "survival", 3, "efficiency", 0));
        assertThat(survival.leaderboard()).hasSameSizeAs(report.leaderboard());
        // The rogue keeps the most Hit Points and leads under these weights; under equal weights the bruiser does.
        assertThat(survival.leaderboard().get(0).genome()).isEqualTo(ROGUE);
        assertThat(report.leaderboard().get(0).genome()).isEqualTo(BRUISER);
        double top = survival.leaderboard().get(0).objectives().get("survival");
        survival.leaderboard().forEach(e -> assertThat(top).isGreaterThanOrEqualTo(e.objectives().get("survival")));
        assertThat(survival.leaderboard().stream().map(Reports.Entry::key)).containsExactlyInAnyOrderElementsOf(
                report.leaderboard().stream().map(Reports.Entry::key).toList());
        assertThat(survival.runKey()).isEqualTo(report.runKey());
    }

    @Test
    void aReportNamesTheEngineThatMadeItAndRescoringKeepsIt() {
        Reports.Report made = Reports.build(RESULT, Map.of(), catalog3);
        assertThat(made.engine()).isEqualTo(Engine.current()).isEqualTo(new Engine("dnd-app-sim", RulesVersion.CURRENT, LibraryVersion.CURRENT));
        assertThat(Reports.rescore(made, RolePresets.weights("tank")).engine()).isEqualTo(made.engine());

        // Rescoring re-weights stored numbers, so a report of another engine, or of none, stays what it was.
        Engine earlier = new Engine("dnd-app-sim", RulesVersion.CURRENT + 3, LibraryVersion.CURRENT + 5);
        Reports.Report old = new Reports.Report(made.version(), made.runKey(), made.config(), made.objectiveNames(), made.objectiveBounds(),
                made.weights(), made.paretoFront(), made.leaderboard(), earlier);
        assertThat(Reports.rescore(old, RolePresets.weights("tank")).engine()).isEqualTo(earlier);
        Reports.Report unstamped = new Reports.Report(made.version(), made.runKey(), made.config(), made.objectiveNames(),
                made.objectiveBounds(), made.weights(), made.paretoFront(), made.leaderboard(), null);
        assertThat(Reports.rescore(unstamped, RolePresets.weights("tank")).engine()).isNull();
        // An annotation writes into the report it is given and keeps its engine: the caller checks it is the running one.
        assertThat(Campaign.annotate(old, catalog3, 1).engine()).isEqualTo(earlier);
    }

    @Test
    void runKeyIsStableForTheSameConfigAndDiffersOtherwise() {
        assertThat(Reports.runKey("{\"a\":1,\"b\":2}")).isEqualTo(Reports.runKey("{\"a\":1,\"b\":2}"));
        assertThat(Reports.runKey("{\"a\":1}")).isNotEqualTo(Reports.runKey("{\"a\":2}"));
        assertThat(Reports.runKey("{}")).hasSize(8);
    }

    // ---- roles -----------------------------------------------------------------------------------

    @Test
    void rolePresetsWeightTheirOwnAxisHighest() {
        assertThat(RolePresets.names()).contains("tank", "sustained-dps", "burst", "generalist", "controller", "healer", "buffer");
        assertThat(RolePresets.weights("tank").get("survival")).isGreaterThan(RolePresets.weights("tank").get("offense"));
        assertThat(RolePresets.weights("healer").get("support")).isGreaterThan(RolePresets.weights("healer").get("offense"));
        assertThat(RolePresets.weights("buffer").get("support")).isGreaterThan(RolePresets.weights("buffer").get("survival"));
        assertThat(RolePresets.weights("controller").get("control")).isGreaterThan(RolePresets.weights("controller").get("offense"));
        assertThat(RolePresets.PARTY_ONLY).containsExactly("healer", "buffer", "controller");
    }

    @Test
    void rejectsAnUnknownRole() {
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> RolePresets.weights("paladin-smiter"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void roleReweightingShiftsTheRankingTowardTheRolesAxis() {
        Reports.Report base = Reports.build(RESULT, Map.of(), catalog3);
        Reports.Entry tankTop = Reports.rescore(base, RolePresets.weights("tank")).leaderboard().get(0);
        Reports.Entry dpsTop = Reports.rescore(base, RolePresets.weights("sustained-dps")).leaderboard().get(0);
        assertThat(tankTop.genome()).isEqualTo(FIGHTER);
        assertThat(dpsTop.genome()).isEqualTo(BRUISER);
        assertThat(tankTop.objectives().get("survival")).isGreaterThan(dpsTop.objectives().get("survival"));
        assertThat(dpsTop.objectives().get("offense")).isGreaterThan(tankTop.objectives().get("offense"));
    }

    // ---- anchor ----------------------------------------------------------------------------------

    @Test
    void theBenchmarkNormalizesToOneOnEveryAxis() {
        double[] anchor = Anchor.compute(catalog3, 12);
        double[] self = Objectives.of(SoloEvaluator.evaluate(id -> Genomes.build(Anchor.BENCHMARK, catalog3, id), catalog3.scenarios(), 12));
        for (double v : Anchor.normalize(self, anchor)) {
            assertThat(v).isCloseTo(1, within(1e-6));
        }
    }

    @Test
    void anAxisAtTheFloorScoresOneOrZero() {
        double[] anchor = {0, 0, 0, -50, 0, 0};
        assertThat(Anchor.normalize(new double[] {0, 1, 0, -50, -1, 0}, anchor)).containsExactly(1, 1, 1, 1, 0, 1);
    }

    @Test
    void floorsAreDefinedForEveryObjective() {
        assertThat(Anchor.OBJECTIVE_FLOORS.keySet()).containsExactlyInAnyOrderElementsOf(Objectives.NAMES);
        assertThat(Anchor.OBJECTIVE_FLOORS.get("efficiency")).isLessThan(0);
        assertThat(Anchor.OBJECTIVE_FLOORS.get("reliability")).isZero();
    }

    // ---- campaign --------------------------------------------------------------------------------

    private static final Genome BARBARIAN = new Genome(BuildClass.BARBARIAN, List.of(0, 2, 1, 3, 4, 5), "Greataxe", null, false, true, null);

    @Test
    void anAdventuringDayResultIsWellFormedAndDeterministic() {
        Campaign.Result r = Campaign.evaluateAdventuringDay(BARBARIAN, catalog5, 8);
        assertThat(r.days()).isEqualTo(8);
        assertThat(r.encountersPerDay()).isEqualTo(catalog5.dayScenarios().size()).isEqualTo(4);
        assertThat(r.dayWinRate()).isBetween(0.0, 1.0);
        assertThat(r.avgEncountersCleared()).isLessThanOrEqualTo(r.encountersPerDay());
        Campaign.Result again = Campaign.evaluateAdventuringDay(BARBARIAN, catalog5, 8);
        assertThat(again).isEqualTo(r);
    }

    /**
     * A rogue has nothing that runs out; a sorcerer wins no fewer single fights, with slots that a day has once. So a day leaves the
     * sorcerer a smaller part of what it wins in single fights: about half, and four fifths to the rogue. Which of the two wins more
     * days is close, and no matter of this test.
     */
    @Test
    void aNovaBuildLastsLessOfTheDayThanASustainedOne() {
        Genome sorcerer = reference("sorcerer");
        Genome rogue = reference("rogue");
        EvalResult novaOne = SoloEvaluator.evaluate(id -> Genomes.build(sorcerer, catalog5, id), catalog5.scenarios(), 16);
        EvalResult sustainedOne = SoloEvaluator.evaluate(id -> Genomes.build(rogue, catalog5, id), catalog5.scenarios(), 16);
        Campaign.Result novaDay = Campaign.evaluateAdventuringDay(sorcerer, catalog5, 48);
        Campaign.Result sustainedDay = Campaign.evaluateAdventuringDay(rogue, catalog5, 48);
        assertThat(sustainedOne.winRate()).isGreaterThan(0.4);
        assertThat(novaOne.winRate()).isGreaterThanOrEqualTo(sustainedOne.winRate());
        assertThat(novaDay.dayWinRate() / novaOne.winRate()).isLessThan(sustainedDay.dayWinRate() / sustainedOne.winRate());
    }

    private static Genome reference(String name) {
        return ReferenceBuilds.ALL.stream().filter(b -> b.name().equals(name)).findFirst().orElseThrow().genome();
    }

    @Test
    void annotationAddsCampaignViabilityAndLeavesTheOriginalAlone() {
        Nsga2.Result run = Nsga2.run(catalog5, new LabeledRandom(42),
                Nsga2.Options.defaults().withPopulation(12).withGenerations(4).withEvalRuns(6));
        Reports.Report report = Reports.build(run, Map.of("level", 5), catalog5);
        assertThat(report.leaderboard().get(0).campaignDayWinRate()).isNull();
        Reports.Report annotated = Campaign.annotate(report, catalog5, 6);
        for (Reports.Entry e : java.util.stream.Stream.concat(annotated.paretoFront().stream(), annotated.leaderboard().stream()).toList()) {
            assertThat(e.campaignDayWinRate()).isBetween(0.0, 1.0);
        }
        assertThat(report.leaderboard().get(0).campaignDayWinRate()).isNull();
        // A build in both lists is simulated once and gets the same rate in both.
        Map<String, Double> rates = new LinkedHashMap<>();
        annotated.paretoFront().forEach(e -> rates.put(e.key(), e.campaignDayWinRate()));
        annotated.leaderboard().stream().filter(e -> rates.containsKey(e.key()))
                .forEach(e -> assertThat(e.campaignDayWinRate()).isEqualTo(rates.get(e.key())));
    }
}
