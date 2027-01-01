package org.omnomnom.dnd.sim.adapter.in.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** Weapon masteries over HTTP: how they are taken and refused and what the answer says of them. */
@SpringBootTest
@AutoConfigureMockMvc
class HeroMasteriesApiTest {

    private static final String ENCOUNTER = "/api/v1/simulate/encounter";
    private static final String GEAR = ",\"weaponName\":\"Longsword\",\"shield\":true,\"twoHanded\":false";

    @Autowired
    MockMvc mvc;

    @Autowired
    ObjectMapper mapper;

    private String raw(String path, String body, int status) throws Exception {
        var res = mvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(body)).andReturn().getResponse();
        assertThat(res.getStatus()).as(res.getContentAsString()).isEqualTo(status);
        return res.getContentAsString();
    }

    private static String party(String members) {
        return "{\"party\":[" + members + "],\"enemies\":[{\"monsterSlug\":\"troll\",\"count\":1}],\"runs\":20,\"seed\":7}";
    }

    private JsonNode encounter(String members, int status) throws Exception {
        return mapper.readTree(raw(ENCOUNTER, party(members), status));
    }

    private static String fighter(String more) {
        return "{\"type\":\"build\",\"level\":5,\"genome\":{\"classSlug\":\"fighter\"" + GEAR + "}" + more + "}";
    }

    private static List<String> named(JsonNode problem) {
        List<String> named = new ArrayList<>();
        problem.get("errors").forEach(error -> named.add(error.get("code").asString() + " " + error.get("field").asString()));
        return named;
    }

    /** The example of the documentation, as the service gives it. */
    @Test
    void theAnswerSaysWhatWasTaken() throws Exception {
        JsonNode hero = encounter(fighter(",\"masteries\":[\"Longsword\",\"Javelin\",\"Warhammer\"]"), 200)
                .get("members").get(0).get("hero");

        assertThat(hero.get("masteries")).isEqualTo(mapper.readTree("""
                [{"weapon":"Longsword","property":"sap","played":true},
                 {"weapon":"Javelin","property":"slow","played":true},
                 {"weapon":"Warhammer","property":"push","played":false}]"""));
        assertThat(hero.get("from").get("masteries").asString()).isEqualTo("user");
        assertThat(hero.get("notes")).isEqualTo(mapper.readTree("""
                [{"field":"masteries","code":"unusual",
                  "text":"the hero carries no Warhammer, so that property is never played"}]"""));
    }

    /** What names nothing gets today's answer, to the byte, and that answer has neither field. */
    @ParameterizedTest
    @ValueSource(strings = {",\"masteries\":[]", ",\"masteries\":null"})
    void namingNothingGivesTheAnswerWithoutIt(String nothing) throws Exception {
        String without = raw(ENCOUNTER, party(fighter("")), 200);

        assertThat(raw(ENCOUNTER, party(fighter(nothing)), 200)).isEqualTo(without);
        JsonNode hero = mapper.readTree(without).get("members").get(0).get("hero");
        assertThat(hero.propertyNames()).isNotEmpty().doesNotContain("masteries");
        assertThat(hero.get("from").propertyNames()).isNotEmpty().doesNotContain("masteries");
    }

    /** Nor does an empty list ask a member that names no level for one. */
    @Test
    void anEmptyListNeedsNoLevel() throws Exception {
        String member = "{\"type\":\"build\",\"genome\":{\"classSlug\":\"fighter\"}%s}";
        String body = "{\"level\":5,\"party\":[%s],\"enemies\":[{\"monsterSlug\":\"troll\",\"count\":1}],\"runs\":20,\"seed\":7}";

        assertThat(raw(ENCOUNTER, body.formatted(member.formatted(",\"masteries\":[]")), 200))
                .isEqualTo(raw(ENCOUNTER, body.formatted(member.formatted("")), 200));
    }

    @Test
    void refusedNamesNameTheirPlace() throws Exception {
        JsonNode problem = encounter(fighter(",\"masteries\":[\"Club\",\"Whip?\",\"Club\"]"), 422);

        assertThat(named(problem)).containsExactly(
                "unknown-weapon party[0].masteries[1]", "duplicate-mastery party[0].masteries[2]");
    }

    @Test
    void wrongTypesAndSizesAreRefusedAsSuch() throws Exception {
        String seven = ",\"masteries\":[" + "\"Club\",".repeat(6) + "\"Club\"]";
        String tooLong = ",\"masteries\":[\"" + "a".repeat(41) + "\"]";
        String longest = ",\"masteries\":[\"" + "a".repeat(40) + "\"]";

        for (String wrong : new String[] {seven, tooLong, ",\"masteries\":[null]"}) {
            assertThat(encounter(fighter(wrong), 400).get("code").asString()).as(wrong).isEqualTo("invalid-request");
        }
        assertThat(encounter(fighter(",\"masteries\":\"Club\""), 400).get("code").asString()).isEqualTo("malformed-json");
        assertThat(named(encounter(fighter(longest), 422))).containsExactly("unknown-weapon party[0].masteries[0]");
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "{\"type\":\"build\",\"genome\":{\"classSlug\":\"fighter\"},\"masteries\":[\"Club\"]}|level-required party[0].level",
        "{\"type\":\"filler\",\"level\":5,\"role\":\"tank\",\"masteries\":[\"Club\"]}|not-built-yet party[0].masteries",
        "{\"type\":\"build\",\"level\":5,\"genome\":{\"classSlug\":\"fighter\",\"masteries\":[1]}}|not-built-yet party[0].genome.masteries",
    })
    void onlyAHeroWithALevelHasMasteries(String member, String refusal) throws Exception {
        String body = "{\"level\":5,\"party\":[" + member + "],\"enemies\":[{\"monsterSlug\":\"troll\",\"count\":1}]}";

        assertThat(named(mapper.readTree(raw(ENCOUNTER, body, 422)))).containsExactly(refusal);
    }

    @Test
    void theRefusalOfAMissingLevelNamesMasteriesToWhoNamedThem() throws Exception {
        String body = "{\"level\":5,\"party\":[{\"type\":\"build\",\"genome\":{\"classSlug\":\"fighter\"},"
                + "\"masteries\":[\"Club\"]}],\"enemies\":[{\"monsterSlug\":\"troll\",\"count\":1}]}";

        JsonNode problem = mapper.readTree(raw(ENCOUNTER, body, 422));

        assertThat(problem.get("detail").asString())
                .isEqualTo("a member with a name, role, abilityScores, spells or masteries needs its level");
        assertThat(problem.get("errors").get(0).get("message").asString())
                .isEqualTo("is required: name, role, abilityScores, spells and masteries are for a member with a level");
    }

    @ParameterizedTest
    @ValueSource(strings = {"eval|\"runs\":1", "campaign|\"days\":1", "optimize|\"classes\":[\"fighter\"]"})
    void theOtherEndpointsRefuseMasteries(String endpoint) throws Exception {
        String[] parts = endpoint.split("\\|", 2);
        String body = "{\"level\":3,\"genome\":{\"classSlug\":\"fighter\"}," + parts[1] + ",\"masteries\":[\"Club\"]}";

        JsonNode problem = mapper.readTree(raw("/api/v1/simulate/" + parts[0], body, 422));

        assertThat(named(problem)).containsExactly("not-built-yet masteries");
        assertThat(problem.get("errors").get(0).get("message").asString())
                .isEqualTo("masteries are not played yet; leave the field out");
    }
}
