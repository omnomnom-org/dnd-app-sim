package org.omnomnom.dnd.sim.domain.opt;

import java.io.IOException;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.omnomnom.dnd.sim.domain.content.ContentSource;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterCatalog;
import org.omnomnom.dnd.sim.domain.opt.campaign.Campaign;
import org.omnomnom.dnd.sim.domain.opt.evaluation.Anchor;
import org.omnomnom.dnd.sim.domain.opt.evaluation.EvalResult;
import org.omnomnom.dnd.sim.domain.opt.evaluation.EvaluatorGoldens;
import org.omnomnom.dnd.sim.domain.opt.evaluation.SoloEvaluator;
import org.omnomnom.dnd.sim.domain.opt.genome.Genome;
import org.omnomnom.dnd.sim.domain.opt.genome.Genomes;
import org.omnomnom.dnd.sim.domain.opt.genome.MartialCatalog;
import org.omnomnom.dnd.sim.domain.opt.report.Reports;
import org.omnomnom.dnd.sim.domain.opt.report.RolePresets;
import org.omnomnom.dnd.sim.domain.opt.search.Nsga2;
import org.omnomnom.dnd.sim.domain.rng.LabeledRandom;
import org.omnomnom.dnd.sim.testsupport.TestJson;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * What the golden file {@code golden/opt.json} records of the optimizer, on the inputs of
 * {@code reference/opt-expected.json}: every class at every checkpoint level through {@code Genomes.build} and the solo
 * evaluator, full NSGA-II runs with their reports, rescoring and campaign annotation, the adventuring day and the
 * anchor. The golden test and the recorder both build the document here.
 */
public final class OptimizerGoldens {

    public static final String FILE = "opt.json";

    static final String BUILDS = "builds";
    static final String RUNS = "runs";
    static final String CAMPAIGN_CASES = "campaignCases";
    static final String ANCHORS = "anchors";

    private static final String LEVEL = "level";
    private static final String GENOME = "genome";
    private static final String RESULT = "result";
    private static final String KEY = "key";
    private static final String RANK = "rank";
    private static final String OBJECTIVES = "objectives";
    private static final String DAY_WIN_RATE = "dayWinRate";
    /** How an infinite number is written, as JSON has none. */
    private static final String INFINITE = "inf";

    private final ContentSource source;
    private final MonsterCatalog monsters;
    private final JsonNode input;
    private final Map<Integer, MartialCatalog> catalogs = new HashMap<>();

    public OptimizerGoldens(ContentSource source) throws IOException {
        this.source = source;
        this.monsters = MonsterCatalog.loadLegacy(source);
        this.input = TestJson.load("/reference/opt-expected.json");
    }

    private MartialCatalog catalog(int level) {
        return catalogs.computeIfAbsent(level, l -> MartialCatalog.load(source, monsters, l));
    }

    private static ObjectNode object() {
        return TestJson.MAPPER.createObjectNode();
    }

    // ---- the four parts ------------------------------------------------------------------------

    /** Every build of the input through the solo evaluator: its level, its key and the result. */
    ArrayNode builds() {
        ArrayNode out = TestJson.MAPPER.createArrayNode();
        for (JsonNode b : input.get(BUILDS)) {
            MartialCatalog cat = catalog(b.get(LEVEL).asInt());
            Genome g = OptimizerParityTest.genome(b.get(GENOME));
            EvalResult r = SoloEvaluator.evaluate(id -> Genomes.build(g, cat, id), cat.scenarios(), 2);
            ObjectNode entry = out.addObject();
            entry.put(LEVEL, b.get(LEVEL).asInt());
            entry.put(KEY, Genomes.key(g));
            entry.set(RESULT, EvaluatorGoldens.json(r));
        }
        return out;
    }

    /** Every NSGA-II run of the input: its front and population, its report, the report rescored and annotated. */
    ArrayNode runs() {
        ArrayNode out = TestJson.MAPPER.createArrayNode();
        for (JsonNode run : input.get(RUNS)) {
            JsonNode spec = run.get("spec");
            int level = spec.get(LEVEL).asInt();
            MartialCatalog cat = catalog(level);
            Nsga2.Options opts = Nsga2.Options.defaults()
                    .withPopulation(spec.get("populationSize").asInt())
                    .withGenerations(spec.get("generations").asInt())
                    .withEvalRuns(spec.get("evalRuns").asInt())
                    .withClasses(OptimizerParityTest.classes(spec.get("classes")));
            Nsga2.Result result = Nsga2.run(cat, new LabeledRandom(spec.get("seed").asLong()), opts);

            Map<String, Object> config = new LinkedHashMap<>();
            run.get("config").properties().forEach(e -> config.put(e.getKey(), e.getValue().asInt()));
            Reports.Report report = Reports.build(result, config, level);

            ObjectNode entry = out.addObject();
            entry.put(LEVEL, level);
            entry.put("seed", spec.get("seed").asLong());
            entry.set("front", individuals(result.front()));
            entry.set("population", individuals(result.population()));
            entry.set("report", json(report));
            ObjectNode rescored = entry.putObject("rescored");
            rescored.set("tank", json(Reports.rescore(report, RolePresets.weights("tank"))));
            rescored.set("healer", json(Reports.rescore(report, RolePresets.weights("healer"))));
            entry.set("annotated", json(Campaign.annotate(report, cat, 3, Campaign.DEFAULT_SHORT_REST_HEAL_FRACTION)));
        }
        return out;
    }

    /** The adventuring day of every build of the input: its level, its class and the result. */
    ArrayNode campaignCases() {
        ArrayNode out = TestJson.MAPPER.createArrayNode();
        for (JsonNode c : input.get(CAMPAIGN_CASES)) {
            MartialCatalog cat = catalog(c.get(LEVEL).asInt());
            Genome g = OptimizerParityTest.genome(c.get(GENOME));
            Campaign.Result r = Campaign.evaluateAdventuringDay(g, cat, 4, Campaign.DEFAULT_SHORT_REST_HEAL_FRACTION);
            ObjectNode entry = out.addObject();
            entry.put(LEVEL, c.get(LEVEL).asInt());
            entry.put("class", g.classSlug().code());
            ObjectNode result = entry.putObject(RESULT);
            result.put(DAY_WIN_RATE, r.dayWinRate());
            result.put("avgEncountersCleared", r.avgEncountersCleared());
            result.put("encountersPerDay", r.encountersPerDay());
            result.put("days", r.days());
            result.putObject("ci").set(DAY_WIN_RATE, EvaluatorGoldens.json(r.dayWinRateCi()));
        }
        return out;
    }

    /** The anchor at each level of the input, and the input's vectors normalized against it. */
    ArrayNode anchors() {
        ArrayNode out = TestJson.MAPPER.createArrayNode();
        for (JsonNode a : input.get(ANCHORS)) {
            double[] anchor = Anchor.compute(catalog(a.get(LEVEL).asInt()), 2);
            ObjectNode entry = out.addObject();
            entry.put(LEVEL, a.get(LEVEL).asInt());
            entry.set("anchor", numbers(anchor));
            ArrayNode normalized = entry.putArray("normalized");
            for (JsonNode vector : a.get("vectors")) {
                normalized.add(numbers(Anchor.normalize(OptimizerParityTest.vec(vector), anchor)));
            }
        }
        return out;
    }

    /** The document of {@value #FILE}. */
    public ObjectNode document() {
        ObjectNode doc = object();
        doc.set(BUILDS, builds());
        doc.set(RUNS, runs());
        doc.set(CAMPAIGN_CASES, campaignCases());
        doc.set(ANCHORS, anchors());
        return doc;
    }

    // ---- the optimizer's values as JSON --------------------------------------------------------

    private static void add(ArrayNode array, double value) {
        if (value == Double.POSITIVE_INFINITY) {
            array.add(INFINITE);
        } else {
            array.add(value);
        }
    }

    private static ArrayNode numbers(double[] values) {
        ArrayNode out = TestJson.MAPPER.createArrayNode();
        for (double v : values) {
            add(out, v);
        }
        return out;
    }

    /** A genome with the property names of the reports; a build without a fighting style has no such property. */
    static ObjectNode json(Genome g) {
        ObjectNode n = object();
        n.put("classSlug", g.classSlug().code());
        ArrayNode assignment = n.putArray("abilityAssignment");
        g.abilityAssignment().forEach(assignment::add);
        n.put("weaponName", g.weaponName());
        n.put("armorName", g.armorName());
        n.put("shield", g.shield());
        n.put("twoHanded", g.twoHanded());
        if (g.fightingStyle() != null) {
            n.put("fightingStyle", g.fightingStyle().code());
        }
        return n;
    }

    private static ArrayNode individuals(List<Nsga2.Individual> individuals) {
        ArrayNode out = TestJson.MAPPER.createArrayNode();
        for (Nsga2.Individual ind : individuals) {
            ObjectNode n = out.addObject();
            n.put(KEY, Genomes.key(ind.genome()));
            n.set(GENOME, json(ind.genome()));
            n.set(OBJECTIVES, numbers(ind.objectives()));
            n.put(RANK, ind.rank());
            if (ind.crowding() == Double.POSITIVE_INFINITY) {
                n.put("crowding", INFINITE);
            } else {
                n.put("crowding", ind.crowding());
            }
            n.put("fitness", ind.result().fitness());
        }
        return out;
    }

    private static ArrayNode entries(List<Reports.Entry> entries, List<String> objectiveNames) {
        ArrayNode out = TestJson.MAPPER.createArrayNode();
        for (Reports.Entry e : entries) {
            ObjectNode n = out.addObject();
            n.put(KEY, e.key());
            n.put(RANK, e.rank());
            n.set(GENOME, json(e.genome()));
            n.put("description", e.description());
            ObjectNode metrics = n.putObject("metrics");
            metrics.put("winRate", e.metrics().winRate());
            metrics.put("avgDamageDealt", e.metrics().avgDamageDealt());
            metrics.put("avgHpFracRetained", e.metrics().avgHpFracRetained());
            metrics.put("avgRounds", e.metrics().avgRounds());
            metrics.put("runs", e.metrics().runs());
            n.set(OBJECTIVES, byObjective(e.objectives(), objectiveNames));
            n.put("weightedScore", e.weightedScore());
            if (e.campaignDayWinRate() != null) {
                n.put("campaignDayWinRate", e.campaignDayWinRate());
            }
        }
        return out;
    }

    /** A value for each objective, in the order of the objectives; an objective without a value is left out. */
    private static ObjectNode byObjective(Map<String, Double> values, List<String> objectiveNames) {
        if (!objectiveNames.containsAll(values.keySet())) {
            throw new IllegalStateException("a value for something that is not an objective: " + values.keySet());
        }
        ObjectNode n = object();
        for (String name : objectiveNames) {
            if (values.containsKey(name)) {
                n.put(name, values.get(name));
            }
        }
        return n;
    }

    static ObjectNode json(Reports.Report r) {
        ObjectNode n = object();
        n.put("version", r.version());
        n.put("runKey", r.runKey());
        ObjectNode config = n.putObject("config");
        r.config().forEach((name, value) -> config.put(name, (Integer) value));
        ArrayNode names = n.putArray("objectiveNames");
        r.objectiveNames().forEach(names::add);
        if (!r.objectiveNames().containsAll(r.objectiveBounds().keySet())) {
            throw new IllegalStateException("bounds for something that is not an objective: " + r.objectiveBounds().keySet());
        }
        ObjectNode bounds = n.putObject("objectiveBounds");
        for (String name : r.objectiveNames()) {
            if (r.objectiveBounds().containsKey(name)) {
                bounds.set(name, numbers(r.objectiveBounds().get(name)));
            }
        }
        n.set("weights", byObjective(r.weights(), r.objectiveNames()));
        n.set("paretoFront", entries(r.paretoFront(), r.objectiveNames()));
        n.set("leaderboard", entries(r.leaderboard(), r.objectiveNames()));
        return n;
    }
}
