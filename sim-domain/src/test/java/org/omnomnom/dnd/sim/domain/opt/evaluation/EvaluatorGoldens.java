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
import org.omnomnom.dnd.sim.domain.scenario.PartyTemplate;
import org.omnomnom.dnd.sim.domain.scenario.Scenario;
import org.omnomnom.dnd.sim.domain.scenario.ScenarioLibrary;
import org.omnomnom.dnd.sim.testsupport.RecipeFactory;
import org.omnomnom.dnd.sim.testsupport.TestJson;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * What the golden file {@code golden/eval.json} records: the solo and party evaluators' results for the 24 caster
 * heroes of {@code reference/eval-input.json} (6 classes at levels 3, 5, 11 and 17) over the real scenario library and
 * reference parties. The heroes are built from recipes through the content layer. The golden test and the recorder
 * both build the document here.
 */
public final class EvaluatorGoldens {

    public static final String FILE = "eval.json";

    private static final int[] STANDARD_ARRAY = {15, 14, 13, 12, 10, 8};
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

    /** The hero as a combatant recipe: the genome's standard-array permutation expanded to ability scores. */
    private Function<String, Combatant> heroFactory(JsonNode h) {
        ObjectNode caster = TestJson.MAPPER.createObjectNode();
        caster.put("class", h.get("class").asString());
        caster.put("subclass", h.get("subclass").asString());
        caster.put(LEVEL, h.get(LEVEL).asInt());
        ArrayNode abilities = caster.putArray("abilities");
        for (JsonNode idx : h.get("assignment")) {
            abilities.add(STANDARD_ARRAY[idx.asInt()]);
        }
        h.get("caster").properties().forEach(e -> caster.set(e.getKey(), e.getValue()));
        return id -> {
            ObjectNode c = TestJson.MAPPER.createObjectNode();
            c.put("id", id);
            c.put("side", "party");
            c.putArray("position").add(0).add(0);
            c.set("caster", caster);
            return recipes.make(c);
        };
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
