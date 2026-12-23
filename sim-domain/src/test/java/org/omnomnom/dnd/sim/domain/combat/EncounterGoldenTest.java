package org.omnomnom.dnd.sim.domain.combat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.fail;

import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.omnomnom.dnd.sim.testsupport.GoldenFile;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Runs the hand-written scenarios ({@code reference/scenarios.json}) through the engine and compares the full event
 * log and the final combatant states with the golden file {@code golden/encounters.json}, event for event. Every
 * random draw is addressed by a label, so any change to a rule, a label or a decision of the tactical AI shows up as a
 * diverging event.
 */
class EncounterGoldenTest {

    private static final String FILE = FightGoldens.ENCOUNTERS;

    static JsonNode scenarios;
    static JsonNode recorded;

    @BeforeAll
    static void load() throws Exception {
        scenarios = FightGoldens.handWritten();
        recorded = GoldenFile.load(FILE).get("results");
    }

    static Stream<String> scenarioNames() throws Exception {
        return FightGoldens.handWritten().get("scenarios").valueStream().map(s -> s.get("name").asString());
    }

    @Test
    void theGoldenFileRecordsExactlyTheScenarios() throws Exception {
        assertThat(recorded.valueStream().map(r -> r.get("name").asString()))
                .as(GoldenFile.mismatch(FILE, "the scenarios recorded are not the scenarios of reference/scenarios.json"))
                .containsExactlyElementsOf(scenarioNames().toList());
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("scenarioNames")
    void matchesTheGoldenFileEventForEvent(String name) {
        JsonNode scenario = find(scenarios.get("scenarios"), name);
        JsonNode want = find(recorded, name);
        ScenarioRunner.Outcome got = new ScenarioRunner(scenarios.get("spells")).run(scenario);

        JsonNode wantEvents = want.get("events");
        List<ObjectNode> gotEvents = got.events();
        int n = Math.min(wantEvents.size(), gotEvents.size());
        for (int i = 0; i < n; i++) {
            if (!wantEvents.get(i).equals(gotEvents.get(i))) {
                fail(GoldenFile.mismatch(FILE, String.format(
                        "%s: first divergence at event %d%n  previous: %s%n  recorded: %s%n  now:      %s",
                        name, i, i > 0 ? wantEvents.get(i - 1) : "-", wantEvents.get(i), gotEvents.get(i))));
            }
        }
        assertThat(gotEvents).as(GoldenFile.mismatch(FILE, name + " event count")).hasSize(wantEvents.size());
        GoldenFile.assertMatches(FILE, name, want, FightGoldens.fullLog(got));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("scenarioNames")
    void runsAreReproducible(String name) {
        JsonNode scenario = find(scenarios.get("scenarios"), name);
        var a = new ScenarioRunner(scenarios.get("spells")).run(scenario);
        var b = new ScenarioRunner(scenarios.get("spells")).run(scenario);
        assertThat(a).isEqualTo(b);
    }

    private static JsonNode find(JsonNode list, String name) {
        for (JsonNode n : list) {
            if (n.get("name").asString().equals(name)) {
                return n;
            }
        }
        throw new IllegalArgumentException(name);
    }
}
