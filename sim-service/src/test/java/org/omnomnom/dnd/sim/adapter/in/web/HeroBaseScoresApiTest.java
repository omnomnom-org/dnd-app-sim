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

/** Rolled ability scores over HTTP: how they are taken and refused and what the answer says of them. */
@SpringBootTest
@AutoConfigureMockMvc
class HeroBaseScoresApiTest {

    private static final String ENCOUNTER = "/api/v1/simulate/encounter";
    private static final String ROLLED = ",\"baseScores\":{\"str\":9,\"dex\":16,\"con\":14,\"int\":11,\"wis\":12,\"cha\":7}";
    /** The standard array from the back, as numbers and as the assignment that gives them. */
    private static final String ARRAY = ",\"baseScores\":{\"str\":8,\"dex\":10,\"con\":12,\"int\":13,\"wis\":14,\"cha\":15}";
    private static final String ASSIGNMENT = "\"genome\":{\"classSlug\":\"fighter\",\"abilityAssignment\":[5,4,3,2,1,0]}";
    private static final String CHOSEN = ",\"background\":{\"slug\":\"criminal\",\"raise\":[\"dex\",\"dex\",\"con\"]},"
            + "\"feats\":[{\"feat\":\"savage-attacker\",\"from\":\"other\"}]";

    @Autowired
    MockMvc mvc;

    @Autowired
    ObjectMapper mapper;

    // ---- helpers ----------------------------------------------------------------------------------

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

    // ---- the answer -------------------------------------------------------------------------------

    @Test
    void aRolledHeroIsAnsweredWithWhatItsScoresBecameAndTheAnswerConforms() throws Exception {
        String request = party(fighter(ROLLED));
        assertThat(OpenApiSchema.violations(mapper.readTree(request), "EncounterRequest")).isEmpty();

        JsonNode answer = mapper.readTree(raw(ENCOUNTER, request, 200));

        OpenApiSchema.assertConforms(answer, "EncounterResponse");
        JsonNode hero = answer.get("members").get(0).get("hero");
        assertThat(hero.get("from").get("abilityScores").asString()).isEqualTo("user");
        // Background (+2 Dexterity, +1 Constitution) and the increase at level 4 (+2 Dexterity, the highest below 20).
        assertThat(hero.get("abilityScores")).isEqualTo(mapper.readTree(
                "{\"str\":9,\"dex\":20,\"con\":15,\"int\":11,\"wis\":12,\"cha\":7}"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", CHOSEN})
    void theStandardArrayAsNumbersGivesTheSameAnswerToTheByte(String chosen) throws Exception {
        String numbers = raw(ENCOUNTER, party(fighter(ARRAY + chosen)), 200);
        String assigned = raw(ENCOUNTER,
                party("{\"type\":\"build\",\"level\":5," + ASSIGNMENT + chosen + "}"), 200);

        assertThat(numbers).isEqualTo(assigned);
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "{\"type\":\"build\",\"level\":5,\"genome\":{\"classSlug\":\"fighter\"}}",
        "{\"type\":\"build\",\"genome\":{\"classSlug\":\"fighter\"}}",
        "{\"type\":\"filler\",\"level\":5,\"role\":\"tank\"}"})
    void nullIsAsGoodAsLeftOut(String member) throws Exception {
        String level = "{\"level\":5,";
        String without = level + party(member).substring(1);
        String with = level + party(member.substring(0, member.length() - 1) + ",\"baseScores\":null}").substring(1);

        assertThat(raw(ENCOUNTER, with, 200)).isEqualTo(raw(ENCOUNTER, without, 200));
    }

    @Test
    void thePartyIsPlayedWithTheWorstAndTheBestRoll() throws Exception {
        String three = ",\"baseScores\":{\"str\":3,\"dex\":3,\"con\":3,\"int\":3,\"wis\":3,\"cha\":3}";
        String eighteen = three.replace(":3", ":18");

        JsonNode members = encounter(fighter(three) + "," + fighter(eighteen), 200).get("members");

        assertThat(members.get(0).get("hero").get("abilityScores").get("cha").asInt()).isEqualTo(3);
        assertThat(members.get(1).get("hero").get("abilityScores").get("cha").asInt()).isEqualTo(18);
    }

    // ---- refusals ---------------------------------------------------------------------------------

    @Test
    void everyScoreIsAskedForAndHeldToWhatThreeDiceCanGive() throws Exception {
        JsonNode problem = encounter(
                fighter(",\"baseScores\":{\"str\":2,\"dex\":19,\"con\":0,\"int\":-1,\"wis\":null}"), 400);

        assertThat(problem.get("code").asString()).isEqualTo("invalid-request");
        assertThat(problem.get("errors").valueStream().toList())
                .extracting(e -> e.get("field").asString(), e -> e.get("code").asString(), e -> e.get("message").asString())
                .containsExactlyInAnyOrder(
                        tuple("party[0].baseScores.str", "out-of-range", "must be between 3 and 18"),
                        tuple("party[0].baseScores.dex", "out-of-range", "must be between 3 and 18"),
                        tuple("party[0].baseScores.con", "out-of-range", "must be between 3 and 18"),
                        tuple("party[0].baseScores.int", "out-of-range", "must be between 3 and 18"),
                        tuple("party[0].baseScores.wis", "required", "is required"),
                        tuple("party[0].baseScores.cha", "required", "is required"));
    }

    @Test
    void anEmptyObjectLacksAllSix() throws Exception {
        assertThat(named(encounter(fighter(",\"baseScores\":{}"), 400))).containsExactlyInAnyOrder(
                "required party[0].baseScores.str", "required party[0].baseScores.dex", "required party[0].baseScores.con",
                "required party[0].baseScores.int", "required party[0].baseScores.wis", "required party[0].baseScores.cha");
    }

    @ParameterizedTest
    @ValueSource(strings = {"12.5", "\"12\"", "true"})
    void aScoreIsAWholeNumber(String score) throws Exception {
        JsonNode problem = encounter(fighter(ROLLED.replace("\"str\":9", "\"str\":" + score)), 400);

        assertThat(problem.get("code").asString()).isEqualTo("invalid-request");
        assertThat(problem.get("errors").valueStream().map(e -> e.get("field").asString()))
                .containsExactly("party[0].baseScores.str");
    }

    @ParameterizedTest
    @ValueSource(strings = {",\"baseScores\":\"rolled\"", ",\"baseScores\":[9,16,14,11,12,7]"})
    void anythingButAnObjectIsNoSetOfScores(String scores) throws Exception {
        assertThat(encounter(fighter(scores), 400).get("code").asString()).isEqualTo("malformed-json");
    }

    @Test
    void anUnknownFieldInsideIsRefused() throws Exception {
        JsonNode problem = encounter(fighter(ROLLED.replace("}", ",\"luck\":1}")), 422);

        assertThat(named(problem)).containsExactly("unknown-field party[0].baseScores.luck");
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        ",\"abilityScores\":{\"str\":10,\"dex\":10,\"con\":10,\"int\":10,\"wis\":10,\"cha\":10}"
                + "|\"genome\":{\"classSlug\":\"fighter\"}|give baseScores or abilityScores, not both",
        "''|\"genome\":{\"classSlug\":\"fighter\",\"abilityAssignment\":[5,4,3,2,1,0]}"
                + "|give baseScores or genome.abilityAssignment, not both",
    })
    void oneSetOfScoresIsTaken(String sheet, String genome, String sentence) throws Exception {
        JsonNode problem = encounter("{\"type\":\"build\",\"level\":5," + genome + sheet + ROLLED + "}", 422);

        assertThat(problem.get("code").asString()).isEqualTo("two-ability-scores");
        assertThat(problem.get("detail").asString()).isEqualTo(sentence);
        assertThat(named(problem)).containsExactly("two-ability-scores party[0].baseScores");
    }

    @Test
    void rolledScoresNeedALevel() throws Exception {
        String body = "{\"level\":5," + party("{\"type\":\"build\",\"genome\":{\"classSlug\":\"fighter\"}" + ROLLED + "}")
                .substring(1);

        JsonNode problem = mapper.readTree(raw(ENCOUNTER, body, 422));

        assertThat(named(problem)).containsExactly("level-required party[0].level");
        assertThat(problem.get("detail").asString())
                .isEqualTo("a member with a name, role, abilityScores, baseScores or spells needs its level");
        assertThat(problem.get("errors").get(0).get("message").asString())
                .isEqualTo("is required: name, role, abilityScores, baseScores and spells are for a member with a level");
    }

    @Test
    void aFillerHasNoScoresToGive() throws Exception {
        JsonNode problem = encounter("{\"type\":\"filler\",\"level\":5,\"role\":\"tank\"" + ROLLED + "}", 422);

        assertThat(named(problem)).containsExactly("unknown-field party[0].baseScores");
    }

    /** Those bodies hold one genome and no heroes: they ignore a sheet's scores there, and rolled ones the same way. */
    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "/api/v1/simulate/eval|{\"level\":3,\"genome\":{\"classSlug\":\"rogue\"},\"runs\":2,\"seed\":1%s}",
        "/api/v1/simulate/campaign|{\"level\":3,\"genome\":{\"classSlug\":\"monk\"},\"days\":2,\"seed\":1%s}"})
    void theEndpointsWithoutHeroesTreatThemAsTheyTreatTheScoresOfASheet(String path, String body) throws Exception {
        String plain = raw(path, body.formatted(""), 200);

        assertThat(raw(path, body.formatted(ROLLED), 200)).isEqualTo(plain);
        assertThat(raw(path, body.formatted(ROLLED.replace("baseScores", "abilityScores")), 200)).isEqualTo(plain);
    }

    @ParameterizedTest
    @ValueSource(strings = {"baseScores", "abilityScores"})
    void anOptimizationTakesNeither(String field) throws Exception {
        raw("/api/v1/simulate/optimize",
                JobsAndReportsApiTest.TINY.formatted(3, ROLLED.replace("baseScores", field)), 202);
    }
}
