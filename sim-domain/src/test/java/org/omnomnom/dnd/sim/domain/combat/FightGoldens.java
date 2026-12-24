package org.omnomnom.dnd.sim.domain.combat;

import static org.assertj.core.api.Assertions.fail;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.stream.Stream;
import java.util.zip.GZIPInputStream;
import org.omnomnom.dnd.sim.domain.content.ContentSource;
import org.omnomnom.dnd.sim.testsupport.GoldenFile;
import org.omnomnom.dnd.sim.testsupport.RecipeFactory;
import org.omnomnom.dnd.sim.testsupport.TestJson;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * What the golden files record of the fights in {@code reference/}: the hand-written scenarios in full, event for
 * event, and each fight of the two generated sweeps as its number of events, its rounds, its winner and a SHA-256 of
 * the canonical JSON of its log and final states. The golden tests and the recorder build their documents here, so
 * what is recorded is what is compared.
 */
public final class FightGoldens {

    /** The hand-written scenarios: every event and every final state. */
    public static final String ENCOUNTERS = "encounters.json";
    /** The sweep of hand-built combatants, a hash a fight. */
    public static final String SWEEP = "sweep.json";
    /** The sweep of combatants built by the content layer, a hash a fight. */
    public static final String BUILD_SWEEP = "build-sweep.json";

    private static final String SCENARIOS = "scenarios";
    private static final String SPELLS = "spells";
    private static final String NAME = "name";
    private static final String ROUNDS = "rounds";
    private static final String WINNER = "winner";
    private static final String EVENTS = "events";
    private static final String FINAL = "final";
    private static final String SWEEP_ENTRIES = "sweep";

    /** Where a failing sweep test and the recorder's {@code --fight} leave the full log of a fight. */
    private static final Path LOG_DIRECTORY = Path.of("build", "golden");

    private FightGoldens() {}

    // ---- inputs --------------------------------------------------------------------------------

    static JsonNode handWritten() throws IOException {
        return ScenarioRunner.load("/reference/scenarios.json");
    }

    static JsonNode sweepFights() throws IOException {
        return gzipped("/reference/sweep.json.gz").get(SCENARIOS);
    }

    static JsonNode buildSweepFights() throws IOException {
        return gzipped("/reference/build-sweep.json.gz").get(SCENARIOS);
    }

    private static JsonNode gzipped(String resource) throws IOException {
        try (InputStream in = new GZIPInputStream(FightGoldens.class.getResourceAsStream(resource))) {
            return ScenarioRunner.MAPPER.readTree(in);
        }
    }

    // ---- one fight -----------------------------------------------------------------------------

    private static void putWinner(ObjectNode doc, ScenarioRunner.Outcome o) {
        if (o.winner() == null) {
            doc.putNull(WINNER);
        } else {
            doc.put(WINNER, o.winner());
        }
    }

    /** The log, the final states, the rounds and the winner of a fight: what a sweep hashes. */
    static ObjectNode fightDocument(ScenarioRunner.Outcome o) {
        ObjectNode doc = ScenarioRunner.MAPPER.createObjectNode();
        ArrayNode events = doc.putArray(EVENTS);
        o.events().forEach(events::add);
        ArrayNode fin = doc.putArray(FINAL);
        o.finalStates().forEach(fin::add);
        doc.put(ROUNDS, o.rounds());
        putWinner(doc, o);
        return doc;
    }

    /** A fight as {@value #ENCOUNTERS} records it: its name and everything that happened. */
    static ObjectNode fullLog(ScenarioRunner.Outcome o) {
        ObjectNode doc = ScenarioRunner.MAPPER.createObjectNode();
        doc.put(NAME, o.name());
        doc.put(ROUNDS, o.rounds());
        putWinner(doc, o);
        ArrayNode events = doc.putArray(EVENTS);
        o.events().forEach(events::add);
        ArrayNode fin = doc.putArray(FINAL);
        o.finalStates().forEach(fin::add);
        return doc;
    }

    /** A fight as a sweep file records it: its name, rounds, winner, number of events and the hash of everything. */
    static ObjectNode summary(ScenarioRunner.Outcome o) {
        ObjectNode doc = ScenarioRunner.MAPPER.createObjectNode();
        doc.put(NAME, o.name());
        doc.put(ROUNDS, o.rounds());
        putWinner(doc, o);
        doc.put(EVENTS, o.events().size());
        doc.put("sha256", TestJson.sha256(TestJson.canonical(fightDocument(o))));
        return doc;
    }

    // ---- the documents -------------------------------------------------------------------------

    /** The document of {@value #ENCOUNTERS}. */
    public static ObjectNode encounters() throws IOException {
        JsonNode input = handWritten();
        ObjectNode doc = ScenarioRunner.MAPPER.createObjectNode();
        ArrayNode results = doc.putArray("results");
        for (JsonNode scenario : input.get(SCENARIOS)) {
            results.add(fullLog(new ScenarioRunner(input.get(SPELLS)).run(scenario)));
        }
        return doc;
    }

    /** The document of {@value #SWEEP}. */
    public static ObjectNode sweep() throws IOException {
        return summaries(sweepFights(), null);
    }

    /** The document of {@value #BUILD_SWEEP}. */
    public static ObjectNode buildSweep(ContentSource source) throws IOException {
        return summaries(buildSweepFights(), new RecipeFactory(source));
    }

    private static ObjectNode summaries(JsonNode fights, RecipeFactory recipes) throws IOException {
        JsonNode spells = handWritten().get(SPELLS);
        ObjectNode doc = ScenarioRunner.MAPPER.createObjectNode();
        ArrayNode sweep = doc.putArray(SWEEP_ENTRIES);
        for (JsonNode fight : fights) {
            sweep.add(summary(new ScenarioRunner(spells, recipes).run(fight)));
        }
        return doc;
    }

    /**
     * How many events of each kind a set of recipe fights logs when the engine plays them. The generator of the golden
     * inputs uses it to choose a build sweep that exercises every kind of event.
     */
    public static Map<String, Integer> eventKinds(JsonNode fights, ContentSource source) throws IOException {
        JsonNode spells = handWritten().get(SPELLS);
        RecipeFactory recipes = new RecipeFactory(source);
        Map<String, Integer> kinds = new TreeMap<>();
        for (JsonNode fight : fights) {
            for (ObjectNode event : new ScenarioRunner(spells, recipes).run(fight).events()) {
                kinds.merge(event.get("kind").asString(), 1, Integer::sum);
            }
        }
        return kinds;
    }

    // ---- comparing a sweep ---------------------------------------------------------------------

    /**
     * Run every fight of a sweep and compare its summary with the recorded one. The full log of each fight that
     * differs is left in {@code build/golden/}. Fails naming the fights that differ; returns the number of events of
     * all the fights together.
     */
    static int assertSweepMatches(String file, JsonNode fights, RecipeFactory recipes) throws IOException {
        JsonNode recorded = GoldenFile.load(file).get(SWEEP_ENTRIES);
        JsonNode spells = handWritten().get(SPELLS);
        List<String> differing = new ArrayList<>();
        int totalEvents = 0;
        for (int i = 0; i < fights.size(); i++) {
            ScenarioRunner.Outcome got = new ScenarioRunner(spells, recipes).run(fights.get(i));
            totalEvents += got.events().size();
            if (i >= recorded.size() || GoldenFile.firstDifference(recorded.get(i), summary(got)).isPresent()) {
                differing.add(got.name());
                writeLog(got);
            }
        }
        if (!differing.isEmpty() || recorded.size() != fights.size()) {
            fail(GoldenFile.mismatch(file, String.format(
                    "%d of %d fights differ (%d are recorded): %s%nThe log of each as the engine plays it now is in"
                            + " build/golden/<name>.json. For the log before a change, run"
                            + " `./gradlew :sim-domain:recordGoldenFiles --args='--fight <name>'` on the commit before it.",
                    differing.size(), fights.size(), recorded.size(), differing)));
        }
        return totalEvents;
    }

    // ---- the full log of one fight, to find out why its hash changed ---------------------------

    private static Path writeLog(ScenarioRunner.Outcome o) throws IOException {
        Path file = LOG_DIRECTORY.resolve(o.name() + ".json");
        Files.createDirectories(LOG_DIRECTORY);
        Files.writeString(file, GoldenFile.render(fightDocument(o)) + System.lineSeparator());
        return file;
    }

    /**
     * Play the fight of this name, from any of the three inputs, and leave its full log in {@code build/golden/}.
     *
     * @return the file written, or empty if no fight has this name
     */
    public static Optional<Path> writeLogOf(String name, ContentSource source) throws IOException {
        JsonNode spells = handWritten().get(SPELLS);
        List<JsonNode> all = Stream.of(handWritten().get(SCENARIOS), sweepFights(), buildSweepFights())
                .flatMap(JsonNode::valueStream)
                .toList();
        for (JsonNode fight : all) {
            if (fight.get(NAME).asString().equals(name)) {
                return Optional.of(writeLog(new ScenarioRunner(spells, new RecipeFactory(source)).run(fight)));
            }
        }
        return Optional.empty();
    }
}
