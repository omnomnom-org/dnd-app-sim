package org.omnomnom.dnd.sim.domain.opt.evaluation;

import java.io.IOException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.content.ContentSource;
import org.omnomnom.dnd.sim.domain.content.build.Fillers;
import org.omnomnom.dnd.sim.domain.content.build.Role;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterCatalog;
import org.omnomnom.dnd.sim.domain.opt.genome.Genome;
import org.omnomnom.dnd.sim.domain.opt.genome.Genomes;
import org.omnomnom.dnd.sim.domain.opt.genome.MartialCatalog;
import org.omnomnom.dnd.sim.domain.scenario.PartyTemplate;
import org.omnomnom.dnd.sim.domain.scenario.Scenario;
import org.omnomnom.dnd.sim.domain.scenario.ScenarioLibrary;
import org.omnomnom.dnd.sim.testsupport.GenomeJson;
import org.omnomnom.dnd.sim.testsupport.RecipeFactory;
import org.omnomnom.dnd.sim.testsupport.TestJson;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * What the golden file {@code golden/eval.json} records: the solo and party evaluators' results for the 48 heroes of
 * {@code reference/eval-input.json} (one build of each of the 12 classes at levels 3, 5, 11 and 17) over the real
 * scenario libraries and reference parties. A hero is a genome, built as the optimizer and the service build one. The
 * golden test and the recorder both build the document here.
 */
public final class EvaluatorGoldens {

    public static final String FILE = "eval.json";

    private static final String LEVEL = "level";
    private static final String WIN_RATE = "winRate";

    private final ContentSource source;
    private final MonsterCatalog monsters;
    private final RecipeFactory recipes;
    private final JsonNode input;
    private final Map<Integer, List<Scenario>> scenarios = new HashMap<>();
    private final Map<Integer, PartyEvaluator.Harness> harnesses = new HashMap<>();

    public EvaluatorGoldens(ContentSource source) throws IOException {
        this.source = source;
        this.monsters = MonsterCatalog.load(source);
        this.recipes = new RecipeFactory(source);
        this.input = TestJson.load("/reference/eval-input.json");
    }

    /** The heroes of the input, in its order. */
    JsonNode heroes() {
        return input.get("heroes");
    }

    /** The hero's genome, as the input writes it. */
    static Genome genome(JsonNode h) {
        return GenomeJson.read(h.get("genome"));
    }

    /** The catalog the heroes of a level are built from. */
    MartialCatalog catalog(int level) {
        return recipes.catalog(level);
    }

    /** The hero as the optimizer and the service build it: a legal character of its class at its level. */
    private Function<String, Combatant> heroFactory(JsonNode h) {
        Genome genome = genome(h);
        MartialCatalog catalog = catalog(h.get(LEVEL).asInt());
        return id -> Genomes.build(genome, catalog, id);
    }

    /** One hero's entry: its name and what the solo and the party evaluator make of it. */
    ObjectNode hero(JsonNode h) {
        int level = h.get(LEVEL).asInt();
        Function<String, Combatant> hero = heroFactory(h);
        List<Scenario> library = scenarios.computeIfAbsent(level, l -> ScenarioLibrary.load(monsters, source.xpByChallengeRating(), l));
        EvalResult solo = SoloEvaluator.evaluate(hero, library, input.get("soloRuns").asInt());
        PartyEvaluator.Harness harness = harnesses.computeIfAbsent(level,
                l -> PartyEvaluator.Harness.load(Fillers.load(source, l), monsters, source.xpByChallengeRating(), l));
        PartyEvalResult party = PartyEvaluator.evaluate(
                hero, harness, Role.fromCode(h.get("role").asString()), PartyTemplate.ALL, input.get("partyRuns").asInt());

        ObjectNode entry = TestJson.MAPPER.createObjectNode();
        entry.put("name", h.get("name").asString());
        entry.set("solo", json(solo));
        entry.set("party", json(party));
        return entry;
    }

    /** The document of {@value #FILE}. */
    public ObjectNode document() {
        ObjectNode doc = TestJson.MAPPER.createObjectNode();
        ArrayNode results = doc.putArray("results");
        heroes().forEach(h -> results.add(hero(h)));
        return doc;
    }

    // ---- the results as JSON -------------------------------------------------------------------

    /** Every component of a solo result. */
    public static ObjectNode json(EvalResult r) {
        ObjectNode n = TestJson.MAPPER.createObjectNode();
        n.put("fitness", r.fitness());
        n.put(WIN_RATE, r.winRate());
        n.put("avgHpFracOnWin", r.avgHpFracOnWin());
        n.put("avgHpFracRetained", r.avgHpFracRetained());
        n.put("avgDamageDealt", r.avgDamageDealt());
        n.put("avgRounds", r.avgRounds());
        n.put("avgRoundsEffective", r.avgRoundsEffective());
        n.put("avgActionsDenied", r.avgActionsDenied());
        n.put("runs", r.runs());
        ObjectNode ci = n.putObject("ci");
        ci.set(WIN_RATE, json(r.ci().winRate()));
        ci.set("damage", json(r.ci().damage()));
        ci.set("hpRetained", json(r.ci().hpRetained()));
        return n;
    }

    /** Every component of a party result. */
    public static ObjectNode json(PartyEvalResult r) {
        ObjectNode n = TestJson.MAPPER.createObjectNode();
        n.put(WIN_RATE, r.winRate());
        n.put("avgHeroDamage", r.avgHeroDamage());
        n.put("avgHeroHealing", r.avgHeroHealing());
        n.put("avgHeroBuffAssists", r.avgHeroBuffAssists());
        n.put("avgHeroBoosted", r.avgHeroBoosted());
        n.put("avgHeroSupport", r.avgHeroSupport());
        n.put("avgHeroActionsDenied", r.avgHeroActionsDenied());
        n.put("avgHeroHpFracRetained", r.avgHeroHpFracRetained());
        n.put("avgRounds", r.avgRounds());
        n.put("avgRoundsEffective", r.avgRoundsEffective());
        n.put("avgAlliesAliveFrac", r.avgAlliesAliveFrac());
        n.put("avgAlliesStandingFrac", r.avgAlliesStandingFrac());
        n.put("runs", r.runs());
        n.putObject("ci").set(WIN_RATE, json(r.winRateCi()));
        return n;
    }

    public static ObjectNode json(Interval i) {
        ObjectNode n = TestJson.MAPPER.createObjectNode();
        n.put("point", i.point());
        n.put("lo", i.lo());
        n.put("hi", i.hi());
        n.put("halfWidth", i.halfWidth());
        return n;
    }
}
