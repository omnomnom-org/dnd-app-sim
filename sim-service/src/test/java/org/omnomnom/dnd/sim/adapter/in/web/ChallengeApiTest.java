package org.omnomnom.dnd.sim.adapter.in.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.omnomnom.dnd.sim.testsupport.OpenApiSchema;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

/** A fight asked for by its size, through the whole stack, with the requests the party page sends. */
@SpringBootTest
@AutoConfigureMockMvc
class ChallengeApiTest {

    private static final String ENCOUNTER = "/api/v1/simulate/encounter";

    /** What the page's {@code buildRequest} writes around a challenge: heroes without ids, no level of the request's own. */
    private static final String PAGE = """
            {"party":[
              {"type":"build","level":5,"name":"Brakka","role":"tank","genome":{"classSlug":"fighter"}},
              {"type":"build","level":5,"name":"Pip","role":"burst","genome":{"classSlug":"rogue"}},
              {"type":"build","level":5,"name":"Mora","role":"healer","genome":{"classSlug":"cleric"}},
              {"type":"build","level":5,"name":"Ezra","role":"controller","genome":{"classSlug":"wizard"}}],
             "runs":20,"seed":7,%s}""";

    @Autowired
    MockMvc mvc;

    @Autowired
    ObjectMapper mapper;

    // ---- helpers ----------------------------------------------------------------------------------

    private JsonNode send(String body, int status) throws Exception {
        var res = mvc.perform(post(ENCOUNTER).contentType(MediaType.APPLICATION_JSON).content(body)).andReturn().getResponse();
        assertThat(res.getStatus()).as(res.getContentAsString()).isEqualTo(status);
        return mapper.readTree(res.getContentAsString());
    }

    private JsonNode page(String challenge, int status) throws Exception {
        return send(PAGE.formatted("\"challenge\":" + challenge), status);
    }

    private static void assertRefusal(JsonNode problem, String code, String... fields) {
        assertThat(problem.get("code").asString()).isEqualTo(code);
        List<String> named = new ArrayList<>();
        problem.get("errors").forEach(error -> named.add(error.get("field").asString()));
        assertThat(named).containsExactly(fields);
    }

    // ---- the page's requests ----------------------------------------------------------------------

    @Test
    void thePagesRequestIsAnsweredWithWhatItReads() throws Exception {
        JsonNode answer = page("{\"difficulty\":\"moderate\",\"percent\":0,\"shape\":\"mixed\"}", 200);

        OpenApiSchema.assertConforms(answer, "EncounterResponse");
        JsonNode difficulty = answer.get("difficulty");
        assertThat(difficulty.get("budget")).isEqualTo(mapper.readTree("{\"low\":2000,\"moderate\":3000,\"high\":4400}"));
        assertThat(difficulty.get("warnings").isArray()).isTrue();
        JsonNode challenge = answer.get("challenge");
        assertThat(challenge.get("enemies")).isNotEmpty().allSatisfy(enemy -> assertThat(enemy.propertyNames())
                .containsExactlyInAnyOrder("monsterSlug", "name", "cr", "count"));
        assertThat(List.of(challenge.get("budget").asInt(), challenge.get("percent").asInt()))
                .containsExactly(3000, 0);
        assertThat(challenge.get("xp").asInt()).isEqualTo(difficulty.get("xp").asInt()).isPositive().isLessThanOrEqualTo(3000);
        assertThat(challenge.get("reachedPercent").isIntegralNumber()).isTrue();
        assertThat(challenge.get("sameAsUnchanged").asBoolean()).isTrue();
        assertThat(challenge.get("shape").asString()).isEqualTo("mixed");
    }

    @ParameterizedTest
    @CsvSource({"single,1800,0", "pack,1800,0", "swarm,1800,0", "mixed,1700,-6"})
    void thePagesRequestByRatingSaysHowFarItIsFromOneMonsterOfThatRating(String shape, int xp, int reached) throws Exception {
        JsonNode answer = page("{\"cr\":5,\"shape\":\"" + shape + "\"}", 200);

        OpenApiSchema.assertConforms(answer, "EncounterResponse");
        JsonNode challenge = answer.get("challenge");
        assertThat(List.of(challenge.get("shape").asString(), challenge.get("budget").asInt(), challenge.get("xp").asInt(),
                challenge.get("reachedPercent").asInt())).containsExactly(shape, 1800, xp, reached);
    }

    @Test
    void thePagesLaterStepsSendTheMonstersBackAndPlayTheSameFight() throws Exception {
        JsonNode picked = page("{\"difficulty\":\"high\",\"percent\":25,\"shape\":\"mixed\"}", 200);
        List<String> enemies = new ArrayList<>();
        picked.get("challenge").get("enemies").forEach(e -> enemies.add("{\"monsterSlug\":\"" + e.get("monsterSlug").asString()
                + "\",\"count\":" + e.get("count").asInt() + "}"));

        JsonNode named = send(PAGE.formatted("\"enemies\":[" + String.join(",", enemies) + "]"), 200);

        assertThat(named.has("challenge")).isFalse();
        ((ObjectNode) picked).remove("challenge");
        assertThat(named).isEqualTo(picked);
    }

    // ---- what every answer says -------------------------------------------------------------------

    @Test
    void anAnswerToARequestOfBeforeGainsItsDifficultyAndNothingElse() throws Exception {
        JsonNode answer = send(SimulateApiTest.SOLO.formatted(3, false), 200);

        assertThat(answer.has("challenge")).isFalse();
        // Two goblin warriors of 50 XP against one hero of level 3 (Low 150).
        assertThat(answer.get("difficulty")).isEqualTo(mapper.readTree("""
                {"xp":100,"budget":{"low":150,"moderate":225,"high":400},"rating":"low","crOfOneMonster":0.5,"warnings":[]}"""));
    }

    @Test
    void theWarningsAreSaidInWords() throws Exception {
        JsonNode answer = send("""
                {"level":1,"party":[{"type":"filler","role":"tank"}],"enemies":[{"monsterSlug":"troll","count":3}],"seed":1}""", 200);

        OpenApiSchema.assertConforms(answer, "EncounterResponse");
        assertThat(answer.get("difficulty").get("warnings").valueStream().map(w -> w.get("code").asString()))
                .containsExactly("many-creatures", "creature-above-party-level");
    }

    // ---- refusals ---------------------------------------------------------------------------------

    @ParameterizedTest
    @ValueSource(strings = {
            "\"challenge\":{},\"enemies\":[{\"monsterSlug\":\"troll\",\"count\":1}]",
            "\"challenge\":{},\"scenarioId\":\"party-l5-swarm-high\",\"level\":5",
            "\"challenge\":{},\"scenarioId\":\"party-l5-swarm-high\",\"level\":5,\"enemies\":[{\"monsterSlug\":\"troll\",\"count\":1}]",
    })
    void aChallengeBesideAnotherWayIsRefused(String more) throws Exception {
        assertRefusal(send(PAGE.formatted(more), 400), "invalid-request", "enemies");
    }

    @Test
    void noWayAtAllIsRefused() throws Exception {
        JsonNode problem = send(PAGE.formatted("\"challenge\":null"), 400);

        assertRefusal(problem, "invalid-request", "enemies");
        assertThat(problem.get("errors").get(0).get("message").asString()).isEqualTo("give exactly one of enemies or scenarioId");
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "{\"cr\":5,\"difficulty\":\"low\"}      | challenge",
            "{\"cr\":5,\"xp\":100}                  | challenge",
            "{\"difficulty\":\"low\",\"xp\":100}    | challenge",
            "{\"cr\":5,\"percent\":25}              | challenge.percent",
            "{\"cr\":5,\"percent\":0}               | challenge.percent",
            "{\"cr\":18}                            | challenge.cr",
            "{\"difficulty\":\"deadly\"}            | challenge.difficulty",
            "{\"difficulty\":\"easy\"}              | challenge.difficulty",
            "{\"shape\":\"horde\"}                  | challenge.shape",
            "{\"xp\":10}                            | challenge.xp",
            "{\"percent\":-76}                      | challenge.percent",
            "{\"percent\":201}                      | challenge.percent",
            "{\"variant\":100}                      | challenge.variant",
            "{\"variant\":-1}                       | challenge.variant",
    })
    void whatDoesNotGoTogetherOrIsOutOfRangeIsRefused(String challenge, String field) throws Exception {
        assertRefusal(page(challenge, 400), "invalid-request", field);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "{\"difficulty\":\"low\",\"level\":5}   | unknown-field | challenge.level",
            "{\"items\":[\"bag\"]}                  | not-built-yet | challenge.items",
    })
    void aFieldTheChallengeDoesNotHaveIsRefused(String challenge, String code, String field) throws Exception {
        assertRefusal(page(challenge, 422), code, field);
    }

    @Test
    void anEmptyChallengeIsAModerateFight() throws Exception {
        JsonNode challenge = page("{}", 200).get("challenge");

        assertThat(List.of(challenge.get("budget").asInt(), challenge.get("percent").asInt()))
                .containsExactly(3000, 0);
    }

    @Test
    void aShapeThatDoesNotFitIsRefusedByName() throws Exception {
        String alone = """
                {"party":[{"type":"build","level":1,"name":"Pip","role":"burst","genome":{"classSlug":"rogue"}}],"seed":1,
                 "challenge":{"difficulty":"low","percent":-75,"shape":"mixed"}}""";

        JsonNode problem = send(alone, 422);

        assertThat(List.of(problem.get("code").asString(), problem.get("detail").asString())).containsExactly("no-fitting-monsters",
                "No mixed group fits a budget of 12 XP for this party. Ask for a bigger fight or another kind of group.");
        assertThat(problem.get("errors")).extracting(e -> e.get("field").asString(), e -> e.get("code").asString())
                .containsExactly(tuple("challenge.shape", "no-fitting-monsters"));
    }
}
