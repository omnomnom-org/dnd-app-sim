package org.omnomnom.dnd.sim.adapter.in.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.omnomnom.dnd.sim.application.encounter.ToldFight;
import org.omnomnom.dnd.sim.testsupport.OpenApiSchema;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

/** {@code storyFights} of {@code POST /api/v1/simulate/encounter}: what is asked for, what is refused and what comes back. */
@SpringBootTest
@AutoConfigureMockMvc
class StoryFightsApiTest {

    private static final String PATH = "/api/v1/simulate/encounter";

    /** A request with room for its runs and for {@code storyFights}, or for nothing. */
    private static final String REQUEST = """
            {"level":3,"party":[{"type":"build","genome":{"classSlug":"fighter"}},{"type":"filler","role":"healer"}],
             "enemies":[{"monsterSlug":"goblin-warrior","count":3}],"runs":%d,"seed":7%s}""";

    @Autowired
    MockMvc mvc;

    @Autowired
    ObjectMapper mapper;

    private ResultActions send(int runs, String more) throws Exception {
        return mvc.perform(MockMvcRequestBuilders.post(PATH).contentType(MediaType.APPLICATION_JSON)
                .content(REQUEST.formatted(runs, more)));
    }

    private JsonNode answer(int runs, String more) throws Exception {
        return mapper.readTree(send(runs, more).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
    }

    private static String asking(String picks) {
        return ",\"storyFights\":[" + picks + "]";
    }

    @Test
    void theAnswerHasTheFightsInTheOrderAskedAndNothingElseChanges() throws Exception {
        ObjectNode told = (ObjectNode) answer(20, asking("{\"seed\":8,\"run\":3},{\"seed\":7,\"run\":0}"));
        JsonNode fights = told.remove("storyFights");

        assertThat(told).isEqualTo(answer(20, ""));
        assertThat(fights.size()).isEqualTo(2);
        assertThat(fights.get(0).get("seed").asInt()).isEqualTo(8);
        assertThat(fights.get(0).get("run").asInt()).isEqualTo(3);
        assertThat(fights.get(1).get("seed").asInt()).isEqualTo(7);

        JsonNode fight = fights.get(0);
        OpenApiSchema.assertConforms(fight, "StoryFight");
        assertThat(fight.propertyNames()).containsExactly(
                "seed", "run", "winner", "roundCount", "ending", "order", "creatures", "maxHp", "rounds");
        assertThat(fight.get("winner").asString()).isIn("party", "enemy");
        assertThat(fight.get("creatures").get("hero").propertyNames()).containsExactly("name", "node", "side");
        assertThat(fight.get("creatures").get("enemy-0").get("node").asString()).isEqualTo("goblin-warrior");
        assertThat(fight.get("rounds").get(0).propertyNames()).containsExactly("round", "turns", "hpAtEnd", "stateAtEnd");
        assertThat(fight.get("rounds").get(0).get("hpAtEnd").propertyNames()).containsExactlyElementsOf(fight.get("maxHp").propertyNames());
    }

    /** What does not apply is left out: a turn nobody took has no lostTo, a hit that struck neither missed nor saved. */
    @Test
    void aTurnAndAHitCarryOnlyWhatAppliesToThem() throws Exception {
        String three = asking("{\"seed\":7,\"run\":0},{\"seed\":7,\"run\":1},{\"seed\":7,\"run\":2}");
        JsonNode fights = answer(1, three).get("storyFights");

        assertThat(fights.findValues("turns").stream().flatMap(turns -> turns.valueStream()))
                .isNotEmpty()
                .noneMatch(turn -> turn.has("lostTo"));
        assertThat(fights.findValues("hits").stream().flatMap(hits -> hits.valueStream()))
                .isNotEmpty()
                .anySatisfy(hit -> assertThat(hit.propertyNames()).containsExactly("on", "taken", "toZero", "kill"))
                .anySatisfy(hit -> assertThat(hit.propertyNames()).containsExactly("on", "taken", "toZero", "kill", "missed"))
                .noneMatch(hit -> hit.has("missed") && !hit.get("missed").asBoolean())
                .noneMatch(hit -> hit.has("saved") && !hit.get("saved").asBoolean());
    }

    @Test
    void aHoldThatTheLogNamesNoCauseForSaysOnlyByWhom() {
        JsonNode lostTo = mapper.valueToTree(new ToldFight.LostTo("enemy-0", null));

        assertThat(lostTo.propertyNames()).containsExactly("by");
    }

    @Test
    void aDeathByOnesOwnRollAndWhatAHitCostTheFallenAreSaidOnlyWhereTheyAre() {
        JsonNode lived = mapper.valueToTree(new ToldFight.Turn("hero", ToldFight.TurnKind.DOWN, null, List.of()));
        JsonNode died = mapper.valueToTree(new ToldFight.Turn("hero", ToldFight.TurnKind.DOWN, null, true, List.of()));
        JsonNode cost = mapper.valueToTree(new ToldFight.Hit("hero", 0, false, false, false, false, 2));

        assertThat(lived.propertyNames()).containsExactly("id", "kind", "deeds");
        assertThat(died.propertyNames()).containsExactly("id", "kind", "died", "deeds");
        assertThat(cost.get("failedSaves").asInt()).isEqualTo(2);
        OpenApiSchema.assertConforms(died, "StoryFightTurn");
    }

    @ParameterizedTest
    @ValueSource(strings = {"", ",\"storyFights\":null"})
    void noFightIsToldUnlessAsked(String more) throws Exception {
        assertThat(answer(5, more).has("storyFights")).isFalse();
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            ",\"storyFights\":[]                                                     | storyFights",
            ",\"storyFights\":[{\"run\":0}]                                          | storyFights[0].seed",
            ",\"storyFights\":[{\"seed\":7}]                                         | storyFights[0].run",
            ",\"storyFights\":[{\"seed\":7,\"run\":-1}]                              | storyFights[0].run",
            ",\"storyFights\":[{\"seed\":7,\"run\":2000}]                            | storyFights[0].run",
            ",\"storyFights\":[{\"seed\":-1,\"run\":0}]                              | storyFights[0].seed",
            ",\"storyFights\":[{\"seed\":9007199254740992,\"run\":0}]                | storyFights[0].seed",
            ",\"storyFights\":[{\"seed\":7,\"run\":0},null]                          | storyFights[1]"})
    void aPickThatCannotBeIsRefusedWhereItStands(String more, String field) throws Exception {
        send(5, more)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("invalid-request"))
                .andExpect(jsonPath("$.errors[0].field").value(field));
    }

    @Test
    void aFieldThatAPickDoesNotHaveIsRefused() throws Exception {
        send(5, asking("{\"seed\":7,\"run\":0},{\"seed\":7,\"run\":1,\"x\":1}"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("unknown-field"))
                .andExpect(jsonPath("$.errors[0].field").value("storyFights[1].x"));
    }

    @Test
    void moreThanThreeFightsAreRefused() throws Exception {
        String four = IntStream.range(0, 4).mapToObj("{\"seed\":7,\"run\":%d}"::formatted).collect(Collectors.joining(","));
        send(5, asking(four))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("storyFights"));
    }

    @Test
    void theSameFightTwiceIsRefused() throws Exception {
        send(5, asking("{\"seed\":7,\"run\":1},{\"seed\":8,\"run\":1},{\"seed\":7,\"run\":1}"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("duplicate-story-fight"))
                .andExpect(jsonPath("$.errors[0].field").value("storyFights[2]"));
    }

    /** The highest run is that of the largest request, and the runs and the story fights count together. */
    @ParameterizedTest
    @CsvSource({"1997, 200", "1998, 422"})
    void theStoryFightsCountTowardsTheRunsOfARequest(int runs, int expected) throws Exception {
        String three = asking("{\"seed\":7,\"run\":1999},{\"seed\":7,\"run\":1},{\"seed\":7,\"run\":2}");
        send(runs, three).andExpect(status().is(expected));
    }

    private static final String NAMED = """
            {"party":[{"type":"filler","role":"tank","level":3,"id":"%s","name":"Brom"}],
             "level":3,"enemies":[{"monsterSlug":"goblin-warrior","count":1}],"runs":1,"seed":7,
             "storyFights":[{"seed":7,"run":0}]}""";

    private ResultActions sendNamed(String id) throws Exception {
        return mvc.perform(MockMvcRequestBuilders.post(PATH).contentType(MediaType.APPLICATION_JSON)
                .content(NAMED.formatted(id)));
    }

    @Test
    void aPartyMemberGoesByTheNameItWasGiven() throws Exception {
        sendNamed("brom")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.storyFights[0].creatures.brom.name").value("Brom"))
                .andExpect(jsonPath("$.storyFights[0].creatures.enemy-0.name").value("Goblin Warrior"));
    }

    /** A hero and a kind of monster of one name could not be told apart, as in a story. */
    @Test
    void aPartyMemberWithTheNameOfAMonsterInTheFightIsRefused() throws Exception {
        sendNamed("goblin-warrior")
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("duplicate-id"));
    }
}
