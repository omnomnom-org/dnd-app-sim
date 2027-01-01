package org.omnomnom.dnd.sim.adapter.in.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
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

/** {@code story} of {@code POST /api/v1/simulate/encounter}: what is asked for, and what comes back. */
@SpringBootTest
@AutoConfigureMockMvc
class StoryApiTest {

    private static final String PATH = "/api/v1/simulate/encounter";

    /** A request with room for the value of {@code story}, or for nothing. */
    private static final String REQUEST = """
            {"level":3,"party":[{"type":"build","genome":{"classSlug":"fighter"}},{"type":"filler","role":"healer"}],
             "enemies":[{"monsterSlug":"goblin-warrior","count":3}],"runs":20,"seed":7%s}""";

    @Autowired
    MockMvc mvc;

    @Autowired
    ObjectMapper mapper;

    private ResultActions send(String story) throws Exception {
        return mvc.perform(MockMvcRequestBuilders.post(PATH).contentType(MediaType.APPLICATION_JSON)
                .content(REQUEST.formatted(story)));
    }

    private JsonNode answer(String story) throws Exception {
        return mapper.readTree(send(story).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
    }

    @Test
    void theAnswerHasTheStoryThatWasAskedForAndNothingElseChanges() throws Exception {
        ObjectNode told = (ObjectNode) answer(",\"story\":true");
        JsonNode story = told.remove("story");

        assertThat(story.get("ladder").size()).isEqualTo(6);
        assertThat(story.get("rounds").get("sum").asInt()).isPositive();
        assertThat(story.get("endedIn").get("won").size()).isPositive();
        assertThat(story.get("endedIn").get("lost").isObject()).isTrue();
        assertThat(story.get("endedIn").get("undecided").isObject()).isTrue();
        assertThat(story.get("nodes").propertyNames()).containsExactly("hero", "ally-healer-1", "goblin-warrior");
        assertThat(story.get("nodes").get("hero").get("firstTurn").size()).isEqualTo(6);
        assertThat(story.get("links").size()).isPositive();
        assertThat(story.get("links").get(0).propertyNames())
                .containsExactly("from", "to", "damage", "toZero", "kills", "healing", "raised", "turnsTaken");
        assertThat(story.get("deeds").get(0).propertyNames()).containsExactly("by", "name", "uses", "damage", "big");
        assertThat(story.get("hp").propertyNames()).containsExactly("hpMax", "won", "lost", "undecided");
        assertThat(story.get("hp").get("won").propertyNames()).containsExactly("fights", "party", "monsters");
        assertThat(story.get("facts").get(0).propertyNames()).containsExactly("kind", "a", "b", "n");
        assertThat(story.get("course").get(0).propertyNames()).containsExactly("what", "who", "deed", "round", "fights");
        assertThat(story.get("examples").get(0).propertyNames()).containsExactly("step", "seed", "run", "rounds");
        OpenApiSchema.assertConforms(story, "Story");

        assertThat(told).isEqualTo(answer(""));
        assertThat(told).isEqualTo(answer(",\"story\":false"));
    }

    /** False Life is cast with a slot before the fight, so before the first round. */
    @Test
    void whatCameBeforeTheFirstRoundIsInRoundZero() throws Exception {
        String request = """
                {"party":[{"type":"build","level":5,"genome":{"classSlug":"wizard"},
                           "species":{"species":"tiefling","option":"fiendish-legacy-chthonic"}}],
                 "level":5,"enemies":[{"monsterSlug":"ogre","count":1}],"runs":1,"seed":1,"story":true}""";
        JsonNode story = mapper.readTree(mvc
                .perform(MockMvcRequestBuilders.post(PATH).contentType(MediaType.APPLICATION_JSON).content(request))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString()).get("story");

        assertThat(story.get("course").get(0).get("round").asInt()).isZero();
        OpenApiSchema.assertConforms(story, "Story");
    }

    @Test
    void noStoryIsAskedForByDefault() throws Exception {
        assertThat(answer("").has("story")).isFalse();
        assertThat(answer(",\"story\":false").has("story")).isFalse();
        assertThat(answer(",\"story\":null").has("story")).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {"\"yes\"", "\"true\"", "1", "0", "{}", "[true]"})
    void aStoryThatIsNeitherTrueNorFalseIsRefused(String value) throws Exception {
        send(",\"story\":" + value)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("invalid-request"))
                .andExpect(jsonPath("$.errors[0].field").value("story"));
    }
}
