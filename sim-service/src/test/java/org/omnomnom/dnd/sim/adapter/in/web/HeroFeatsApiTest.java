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

/** A background and feats over HTTP: how they are taken and refused and what the answer says of them. */
@SpringBootTest
@AutoConfigureMockMvc
class HeroFeatsApiTest {

    private static final String ENCOUNTER = "/api/v1/simulate/encounter";
    private static final String CHOSEN = """
            ,"background":{"slug":"criminal","raise":["dex","dex","con"]},
             "feats":[{"feat":"ability-score-improvement","from":"class","level":4,"choices":{"raise":["str","con"]}},
                      {"feat":"alert","from":"background","choices":{"swap":"never"}},
                      {"feat":"savage-attacker","from":"other"}]""";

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
        return "{\"type\":\"build\",\"level\":5,\"genome\":{\"classSlug\":\"fighter\"}" + more + "}";
    }

    private static List<String> named(JsonNode problem) {
        List<String> named = new ArrayList<>();
        problem.get("errors").forEach(error -> named.add(error.get("code").asString() + " " + error.get("field").asString()));
        return named;
    }

    @Test
    void theContractsExampleAnswersTheBackgroundAndTheFeats() throws Exception {
        JsonNode hero = encounter(fighter(CHOSEN), 200).get("members").get(0).get("hero");

        assertThat(hero.get("background")).isEqualTo(mapper.readTree("""
                {"slug":"criminal","name":"Criminal","raised":["dex","dex","con"]}"""));
        assertThat(hero.get("feats")).isEqualTo(mapper.readTree("""
                [{"feat":"alert","name":"Alert","from":"background","swap":"never","chosenBy":"user"},
                 {"feat":"ability-score-improvement","name":"Ability Score Improvement","from":"class","class":"fighter",
                  "level":4,"raised":["str","con"],"chosenBy":"user"},
                 {"feat":"savage-attacker","name":"Savage Attacker","from":"other","chosenBy":"user"}]"""));
        List<String> graded = new ArrayList<>();
        hero.get("fidelity").get("entries").forEach(entry -> {
            if ("feat".equals(entry.get("of").asString())) {
                graded.add(entry.get("name").asString() + " " + entry.get("from").asString());
            }
        });
        assertThat(graded).containsExactly("alert background", "ability-score-improvement fighter", "savage-attacker other");
        assertThat(hero.get("notes").toString()).contains("feat-unexplained").doesNotContain("no-background");
    }

    /** What is accepted today as naming nothing still gets today's answer, to the byte. */
    @ParameterizedTest
    @ValueSource(strings = {
        ",\"background\":null", ",\"feats\":[]", ",\"feats\":null", ",\"background\":null,\"feats\":[]"})
    void namingNothingGivesTheAnswerWithoutIt(String nothing) throws Exception {
        String without = raw(ENCOUNTER, party(fighter("")), 200);

        assertThat(raw(ENCOUNTER, party(fighter(nothing)), 200)).isEqualTo(without);
        assertThat(mapper.readTree(without).get("members").get(0).get("hero").propertyNames())
                .isNotEmpty()
                .doesNotContain("background", "feats");
    }

    @Test
    void unknownFieldsAreRefusedWhereverTheySit() throws Exception {
        JsonNode problem = encounter(fighter("""
                ,"background":{"slug":"criminal","raise":["dex","dex","con"],"feat":"alert"},
                 "feats":[{"feat":"alert","from":"background","at":1,"choices":{"swapp":"never"}}]"""), 422);

        assertThat(named(problem)).containsExactlyInAnyOrder("unknown-field party[0].background.feat",
                "unknown-field party[0].feats[0].at", "unknown-field party[0].feats[0].choices.swapp");
    }

    @Test
    void refusedChoicesNameTheirPlace() throws Exception {
        JsonNode problem = encounter(fighter("""
                ,"background":{"slug":"noble"},"feats":[{"feat":"alrt","from":"other"}]"""), 422);

        assertThat(named(problem))
                .containsExactlyInAnyOrder("unknown-background party[0].background.slug", "unknown-feat party[0].feats[0].feat");
    }

    @Test
    void wrongTypesAndSizesAreRefusedAsSuch() throws Exception {
        String one = "{\"feat\":\"alert\",\"from\":\"other\"}";
        String tooMany = ",\"feats\":[" + (one + ",").repeat(20) + one + "]";
        String tooLong = ",\"feats\":[{\"feat\":\"" + "a".repeat(41) + "\"}]";

        for (String wrong : new String[] {tooMany, tooLong, ",\"feats\":[null]", ",\"feats\":[{\"from\":\"other\"}]",
            ",\"background\":{}", ",\"background\":{\"slug\":\"criminal\",\"raise\":[\"dex\",\"dex\",\"con\",\"int\"]}"}) {
            assertThat(encounter(fighter(wrong), 400).get("code").asString()).as(wrong).isEqualTo("invalid-request");
        }
        for (String wrong : new String[] {",\"feats\":\"alert\"", ",\"background\":\"criminal\""}) {
            assertThat(encounter(fighter(wrong), 400).get("code").asString()).as(wrong).isEqualTo("malformed-json");
        }
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "{\"type\":\"build\",\"genome\":{\"classSlug\":\"fighter\"},\"feats\":[{\"feat\":\"alert\"}]}|level-required party[0].level",
        "{\"type\":\"build\",\"genome\":{\"classSlug\":\"fighter\"},\"background\":{\"slug\":\"sage\"}}|level-required party[0].level",
        "{\"type\":\"filler\",\"level\":5,\"role\":\"tank\",\"feats\":[{\"feat\":\"alert\"}]}|not-built-yet party[0].feats",
        "{\"type\":\"filler\",\"level\":5,\"role\":\"tank\",\"background\":{\"slug\":\"sage\"}}|not-built-yet party[0].background",
        "{\"type\":\"build\",\"level\":5,\"genome\":{\"classSlug\":\"fighter\"},\"effects\":\"elf\"}|not-built-yet party[0].effects",
    })
    void onlyAHeroWithALevelHasABackgroundAndFeats(String member, String refusal) throws Exception {
        String body = "{\"level\":5,\"party\":[" + member + "],\"enemies\":[{\"monsterSlug\":\"troll\",\"count\":1}]}";

        assertThat(named(mapper.readTree(raw(ENCOUNTER, body, 422)))).containsExactly(refusal);
    }

    @Test
    void theRefusalOfAMissingLevelNamesBackgroundAndFeatsOnlyToWhoNamedThem() throws Exception {
        String feats = "{\"type\":\"build\",\"genome\":{\"classSlug\":\"fighter\"},\"feats\":[{\"feat\":\"alert\"}]}";
        String named = "{\"type\":\"build\",\"name\":\"Pip\",\"genome\":{\"classSlug\":\"rogue\"}}";

        JsonNode problem = mapper.readTree(raw(ENCOUNTER, "{\"level\":5,\"party\":[" + feats + "," + named
                + "],\"enemies\":[{\"monsterSlug\":\"troll\",\"count\":1}]}", 422));

        assertThat(problem.get("detail").asString())
                .isEqualTo("a member with a name, role, abilityScores, spells, background or feats needs its level");
        assertThat(problem.get("errors").valueStream().map(error -> error.get("message").asString()))
                .containsExactly(
                        "is required: name, role, abilityScores, spells, background and feats are for a member with a level",
                        "is required: name, role, abilityScores and spells are for a member with a level");
    }

    @ParameterizedTest
    @ValueSource(strings = {"eval|\"runs\":1", "campaign|\"days\":1", "optimize|\"classes\":[\"fighter\"]"})
    void theOtherEndpointsStillRefuseABackgroundAndFeats(String endpoint) throws Exception {
        String[] parts = endpoint.split("\\|", 2);
        for (String reserved : new String[] {"background", "feats"}) {
            String body = "{\"level\":3,\"genome\":{\"classSlug\":\"fighter\"}," + parts[1] + ",\"" + reserved + "\":[1]}";

            assertThat(named(mapper.readTree(raw("/api/v1/simulate/" + parts[0], body, 422))))
                    .containsExactly("not-built-yet " + reserved);
        }
    }
}
