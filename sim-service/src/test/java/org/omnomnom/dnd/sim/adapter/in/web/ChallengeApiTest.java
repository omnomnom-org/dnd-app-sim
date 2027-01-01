package org.omnomnom.dnd.sim.adapter.in.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.util.ArrayList;
import java.util.Collections;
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
            "{\"difficulty\":\"above-high\"}        | challenge.difficulty",
            "{\"difficulty\":\"above_high\"}        | challenge.difficulty",
            "{\"shape\":\"horde\"}                  | challenge.shape",
            "{\"xp\":10}                            | challenge.xp",
            "{\"percent\":-76}                      | challenge.percent",
            "{\"percent\":201}                      | challenge.percent",
            "{\"variant\":100}                      | challenge.variant",
            "{\"variant\":-1}                       | challenge.variant",
            "{\"percent\":10.5}                     | challenge.percent",
            "{\"percent\":\"25\"}                     | challenge.percent",
            "{\"percent\":\"\"}                       | challenge.percent",
            "{\"percent\":-75.5}                    | challenge.percent",
            "{\"percent\":200.5}                    | challenge.percent",
            "{\"xp\":1000.7}                        | challenge.xp",
            "{\"xp\":\"1000\"}                        | challenge.xp",
            "{\"xp\":\"\"}                            | challenge.xp",
            "{\"xp\":10.5}                          | challenge.xp",
            "{\"xp\":2147483647.5}                  | challenge.xp",
            "{\"xp\":2147483648}                    | challenge.xp",
            "{\"variant\":1.5}                      | challenge.variant",
            "{\"variant\":\"1\"}                      | challenge.variant",
            "{\"variant\":\"\"}                       | challenge.variant",
            "{\"variant\":-0.5}                     | challenge.variant",
            "{\"variant\":99.5}                     | challenge.variant",
            "{\"cr\":\"\"}                            | challenge.cr",
            "{\"cr\":\"0.25\"}                        | challenge.cr",
            "{\"cr\":true}                          | challenge.cr",
            "{\"cr\":0.1}                           | challenge.cr",
            "{\"cr\":30.5}                          | challenge.cr",
    })
    void whatDoesNotGoTogetherOrIsOutOfRangeIsRefused(String challenge, String field) throws Exception {
        assertRefusal(page(challenge, 400), "invalid-request", field);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "{\"difficulty\":\"deadly\"}  | must be low, moderate or high",
            "{\"shape\":\"horde\"}        | must be single, pack, swarm or mixed",
            "{\"percent\":201}            | must be between -75 and 200",
            "{\"xp\":10}                  | must be between 11 and 2147483647",
            "{\"variant\":100}            | must be between 0 and 99",
            "{\"variant\":1.5}            | must be a whole number",
            "{\"cr\":\"0.25\"}              | must be a number",
    })
    void whatIsWrongIsSaidInASentence(String challenge, String message) throws Exception {
        assertThat(page(challenge, 400).get("errors").get(0).get("message").asString()).isEqualTo(message);
    }

    @Test
    void severalWrongNumbersAreNamedTogether() throws Exception {
        JsonNode problem = page("{\"percent\":1.5,\"xp\":\"many\",\"variant\":-0.5}", 400);

        assertThat(problem.get("errors")).extracting(e -> e.get("field").asString(), e -> e.get("message").asString())
                .containsExactlyInAnyOrder(tuple("challenge.percent", "must be a whole number"),
                        tuple("challenge.xp", "must be a whole number"), tuple("challenge.variant", "must be a whole number"));
    }

    @Test
    void aNumberWrittenWithAPointThatIsWholeIsTaken() throws Exception {
        JsonNode plain = page("{\"xp\":1800,\"percent\":25,\"shape\":\"single\",\"variant\":1}", 200);

        assertThat(page("{\"xp\":1800.0,\"percent\":25.0,\"shape\":\"single\",\"variant\":1.0}", 200)).isEqualTo(plain);
    }

    @Test
    void aVariantTakesAnotherMonsterAndLeftOutItIsTheFirst() throws Exception {
        JsonNode unnamed = page("{\"xp\":1800,\"shape\":\"single\"}", 200).get("challenge");
        JsonNode first = page("{\"xp\":1800,\"shape\":\"single\",\"variant\":0}", 200).get("challenge");
        JsonNode second = page("{\"xp\":1800,\"shape\":\"single\",\"variant\":1}", 200).get("challenge");

        assertThat(unnamed).isEqualTo(first);
        assertThat(second.get("enemies")).isNotEqualTo(first.get("enemies"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"1e999", "-1e999", "1e300"})
    void aNumberFarFromEveryRatingIsNotWrittenBackWrong(String cr) throws Exception {
        JsonNode problem = page("{\"cr\":" + cr + "}", 400);

        assertRefusal(problem, "invalid-request", "challenge.cr");
        assertThat(problem.get("errors").get(0).get("message").asString())
                .startsWith("no monster to pick has that Challenge Rating; there are monsters of Challenge Rating 1/8, ");
    }

    @Test
    void moreMonstersThanTheMapHoldsAreLaidAtTheChallenge() throws Exception {
        String six = String.join(",", Collections.nCopies(6,
                "{\"type\":\"build\",\"level\":11,\"genome\":{\"classSlug\":\"fighter\"}}"));

        JsonNode problem = send("{\"party\":[" + six
                + "],\"map\":\"open-field\",\"seed\":1,\"challenge\":{\"shape\":\"swarm\"}}", 422);

        assertRefusal(problem, "over-capacity", "challenge");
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
