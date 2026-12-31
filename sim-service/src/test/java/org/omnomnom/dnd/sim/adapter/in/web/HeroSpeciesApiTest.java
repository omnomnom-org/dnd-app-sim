package org.omnomnom.dnd.sim.adapter.in.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.omnomnom.dnd.sim.domain.content.species.Species;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** Species over HTTP: how one is named and refused, what the answer says of it, and the list of them. */
@SpringBootTest
@AutoConfigureMockMvc
class HeroSpeciesApiTest {

    private static final String ENCOUNTER = "/api/v1/simulate/encounter";
    private static final String LIST = "/api/v1/content/species?";
    private static final String GOLIATH =
            ",\"species\":{\"species\":\"goliath\",\"option\":\"giant-ancestry-fires-burn\"}";

    @Autowired
    MockMvc mvc;

    @Autowired
    ObjectMapper mapper;

    private String raw(String path, String body, int status) throws Exception {
        var res = mvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(body)).andReturn().getResponse();
        assertThat(res.getStatus()).as(res.getContentAsString()).isEqualTo(status);
        return res.getContentAsString();
    }

    private JsonNode fetch(String path, int status) throws Exception {
        var res = mvc.perform(get(path)).andReturn().getResponse();
        assertThat(res.getStatus()).as(res.getContentAsString()).isEqualTo(status);
        return mapper.readTree(res.getContentAsString());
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

    /** Every species as a request names it, one of them for each option of a species that has some. */
    private static Stream<String> everySpeciesAndOption() {
        return Arrays.stream(Species.values()).flatMap(species -> species.options().isEmpty()
                ? Stream.of("{\"species\":\"" + species.code() + "\"}")
                : species.options().stream()
                        .map(option -> "{\"species\":\"" + species.code() + "\",\"option\":\"" + option.code() + "\"}"));
    }

    /** An item makes the hero be asked whether it casts a spell, which the item's own rule wants to know. */
    @ParameterizedTest
    @MethodSource("everySpeciesAndOption")
    void aHeroOfEverySpeciesAndOptionMayHoldAnItem(String species) throws Exception {
        String members = IntStream.of(1, 3, 5, 11, 17)
                .mapToObj(level -> "{\"type\":\"build\",\"level\":" + level + ",\"genome\":{\"classSlug\":\"fighter\"},"
                        + "\"species\":" + species + ",\"items\":[{\"item\":\"cloak-of-protection\"}]}")
                .collect(Collectors.joining(","));

        JsonNode answered = encounter(members, 200).get("members");

        assertThat(answered.valueStream()
                        .filter(member -> member.has("hero"))
                        .map(member -> member.get("hero").get("items").get(0).get("item").asString()))
                .containsExactly("cloak-of-protection", "cloak-of-protection", "cloak-of-protection", "cloak-of-protection",
                        "cloak-of-protection");
    }

    @Test
    void theContractsExampleAnswersTheSpecies() throws Exception {
        JsonNode hero = encounter(fighter(GOLIATH), 200).get("members").get(0).get("hero");

        assertThat(hero.get("species")).isEqualTo(mapper.readTree("""
                {"species":"goliath","name":"Goliath","option":"giant-ancestry-fires-burn","optionName":"Fire's Burn"}"""));
        assertThat(hero.get("from").get("species").asString()).isEqualTo("user");
        assertThat(hero.get("speedFt").asInt()).isEqualTo(35);
        assertThat(hero.get("fidelity").get("entries").valueStream()
                        .filter(entry -> "trait".equals(entry.get("of").asString()))
                        .map(entry -> entry.get("name").asString() + " " + entry.get("from").asString() + " "
                                + entry.get("grade").asString()))
                .containsExactly("Giant Ancestry: Fire's Burn user full", "Large Form user not-played",
                        "Powerful Build user full");
    }

    @Test
    void aSpeciesWithNothingToChooseIsAnsweredWithoutAnOption() throws Exception {
        JsonNode hero = encounter(fighter(",\"species\":{\"species\":\"orc\"}"), 200).get("members").get(0).get("hero");

        assertThat(hero.get("species").propertyNames()).containsExactly("species", "name");
    }

    /** What is accepted today as naming nothing still gets today's answer, to the byte. */
    @Test
    void aSpeciesOfNullGivesTheAnswerWithoutIt() throws Exception {
        String without = raw(ENCOUNTER, party(fighter("")), 200);

        assertThat(raw(ENCOUNTER, party(fighter(",\"species\":null")), 200)).isEqualTo(without);
        assertThat(mapper.readTree(without).get("members").get(0).get("hero").propertyNames())
                .isNotEmpty()
                .doesNotContain("species");
        assertThat(mapper.readTree(without).get("members").get(0).get("hero").get("from").propertyNames())
                .isNotEmpty()
                .doesNotContain("species");
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "{\"species\":\"elv\"}|unknown-species party[0].species.species",
        "{\"species\":\"elf\"}|species-option-missing party[0].species.option",
        "{\"species\":\"orc\",\"option\":\"red\"}|species-option-unknown party[0].species.option",
    })
    void aSpeciesThatCannotBeReadIsRefused(String species, String refusal) throws Exception {
        assertThat(named(encounter(fighter(",\"species\":" + species), 422))).containsExactly(refusal);
    }

    private static String highElf(String more) {
        return ",\"species\":{\"species\":\"elf\",\"option\":\"elven-lineage-high-elf\"" + more + "}";
    }

    @Test
    void theCantripOfAHighElfIsReadFromTheRequest() throws Exception {
        String without = raw(ENCOUNTER, party(fighter(highElf(""))), 200);

        assertThat(raw(ENCOUNTER, party(fighter(highElf(",\"cantrip\":null"))), 200)).isEqualTo(without);
        assertThat(raw(ENCOUNTER, party(fighter(highElf(",\"cantrip\":\"fire-bolt\""))), 200)).isNotEqualTo(without);
        assertThat(named(encounter(fighter(highElf(",\"cantrip\":\"sacred-flame\"")), 422)))
                .containsExactly("species-cantrip party[0].species.cantrip");
    }

    @Test
    void theListNamesCantripsForTheHighElfAlone() throws Exception {
        JsonNode list = fetch(LIST + "class=wizard&level=1", 200);

        List<String> with = list.get("species").valueStream()
                .flatMap(species -> species.path("options").valueStream())
                .filter(option -> option.has("cantrips"))
                .map(option -> option.get("slug").asString())
                .toList();

        assertThat(with).containsExactly("elven-lineage-high-elf");
    }

    @Test
    void theFeatOfAHumanIsReadFromTheRequest() throws Exception {
        String alert = ",\"feats\":[{\"feat\":\"alert\",\"from\":\"species\"}]";
        JsonNode hero = encounter(fighter(",\"species\":{\"species\":\"human\"}" + alert), 200)
                .get("members").get(0).get("hero");

        assertThat(hero.get("feats").get(0).get("from").asString()).isEqualTo("species");
        assertThat(named(encounter(fighter(alert), 422))).containsExactly("feat-not-for-slot party[0].feats[0].feat");
    }

    @Test
    void unknownFieldsOfASpeciesAreRefused() throws Exception {
        String more = ",\"species\":{\"species\":\"elf\",\"option\":\"elven-lineage-drow\",\"ability\":\"int\","
                + "\"size\":\"medium\",\"spell\":\"mending\"}";

        assertThat(named(encounter(fighter(more), 422))).containsExactlyInAnyOrder(
                "unknown-field party[0].species.ability", "unknown-field party[0].species.size",
                "unknown-field party[0].species.spell");
    }

    @Test
    void wrongTypesAndSizesAreRefusedAsSuch() throws Exception {
        String tooLong = "\"" + "a".repeat(41) + "\"";

        for (String wrong : new String[] {"{}", "{\"option\":\"x\"}", "{\"species\":" + tooLong + "}",
            "{\"species\":\"elf\",\"option\":" + tooLong + "}"}) {
            assertThat(encounter(fighter(",\"species\":" + wrong), 400).get("code").asString())
                    .as(wrong)
                    .isEqualTo("invalid-request");
        }
        for (String wrong : new String[] {"\"elf\"", "[1]", "{\"species\":[1]}"}) {
            assertThat(encounter(fighter(",\"species\":" + wrong), 400).get("code").asString())
                    .as(wrong)
                    .isEqualTo("malformed-json");
        }
    }

    @Test
    void onlyAHeroWithALevelHasASpecies() throws Exception {
        String bare = "{\"type\":\"build\",\"genome\":{\"classSlug\":\"fighter\"}" + GOLIATH + "}";
        String filler = "{\"type\":\"filler\",\"level\":5,\"role\":\"tank\"" + GOLIATH + "}";
        String body = "{\"level\":5,\"party\":[%s],\"enemies\":[{\"monsterSlug\":\"troll\",\"count\":1}]}";

        JsonNode problem = mapper.readTree(raw(ENCOUNTER, body.formatted(bare), 422));

        assertThat(named(problem)).containsExactly("level-required party[0].level");
        assertThat(problem.get("detail").asString())
                .isEqualTo("a member with a name, role, abilityScores, spells or species needs its level");
        assertThat(problem.get("errors").get(0).get("message").asString())
                .isEqualTo("is required: name, role, abilityScores, spells and species are for a member with a level");
        assertThat(named(mapper.readTree(raw(ENCOUNTER, body.formatted(filler), 422))))
                .containsExactly("not-built-yet party[0].species");
    }

    @ParameterizedTest
    @ValueSource(strings = {"eval|\"runs\":1", "campaign|\"days\":1", "optimize|\"classes\":[\"fighter\"]"})
    void theOtherEndpointsStillRefuseASpecies(String endpoint) throws Exception {
        String[] parts = endpoint.split("\\|", 2);
        String body = "{\"level\":3,\"genome\":{\"classSlug\":\"fighter\"}," + parts[1] + GOLIATH + "}";

        assertThat(named(mapper.readTree(raw("/api/v1/simulate/" + parts[0], body, 422))))
                .containsExactly("not-built-yet species");
    }

    @Test
    void theListNamesTheNineSpeciesWithWhatTheyDo() throws Exception {
        JsonNode list = fetch(LIST + "class=fighter&level=5", 200);

        assertThat(list.propertyNames()).containsExactly("class", "level", "species");
        assertThat(list.get("class").asString()).isEqualTo("fighter");
        assertThat(list.get("species").valueStream().map(species -> species.get("slug").asString()))
                .containsExactly("dragonborn", "dwarf", "elf", "gnome", "goliath", "halfling", "human", "orc", "tiefling");
        JsonNode dwarf = list.get("species").get(1);
        assertThat(dwarf.propertyNames()).containsExactly("slug", "name", "speedFt", "options", "traits");
        assertThat(dwarf.get("options")).isEmpty();
        JsonNode goliath = list.get("species").get(4);
        assertThat(goliath.propertyNames()).containsExactly("slug", "name", "speedFt", "optionName", "options", "traits");
        assertThat(goliath.get("options").get(1).propertyNames()).containsExactly("slug", "name", "traits");
        assertThat(goliath.get("traits").get(0).propertyNames()).containsExactly("name", "fromLevel", "grade", "text");
        assertThat(goliath.get("traits").get(1).propertyNames()).containsExactly("name", "grade", "text");
    }

    @ParameterizedTest
    @ValueSource(strings = {"level=3", "class=wizard", "class=artificer&level=3", "class=wizard&level=21"})
    void theListNeedsAKnownClassAndALevelOfAHero(String query) throws Exception {
        assertThat(fetch(LIST + query, 400).get("code").asString()).isEqualTo("invalid-request");
    }
}
