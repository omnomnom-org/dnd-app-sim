package org.omnomnom.dnd.sim.adapter.in.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.RequestBuilder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** Chosen spells over HTTP: how they are taken and refused, what the answer says of them, and the catalog of choices. */
@SpringBootTest
@AutoConfigureMockMvc
class HeroSpellsApiTest {

    private static final String ENCOUNTER = "/api/v1/simulate/encounter";

    @Autowired
    MockMvc mvc;

    @Autowired
    ObjectMapper mapper;

    private JsonNode call(RequestBuilder request, int status) throws Exception {
        var res = mvc.perform(request).andReturn().getResponse();
        assertThat(res.getStatus()).as(res.getContentAsString()).isEqualTo(status);
        return mapper.readTree(res.getContentAsString());
    }

    private JsonNode encounter(String members, int status) throws Exception {
        return call(post(ENCOUNTER).contentType(MediaType.APPLICATION_JSON)
                .content("{\"party\":[" + members + "],\"enemies\":[{\"monsterSlug\":\"troll\",\"count\":1}],\"runs\":2,\"seed\":7}"), status);
    }

    private static String hero(String genomeClass, String spells) {
        return "{\"type\":\"build\",\"level\":5,\"genome\":{\"classSlug\":\"" + genomeClass + "\"}"
                + (spells == null ? "" : ",\"spells\":" + spells) + "}";
    }

    private static List<String> named(JsonNode problem) {
        List<String> named = new ArrayList<>();
        problem.get("errors").forEach(error -> named.add(error.get("code").asString() + " " + error.get("field").asString()));
        return named;
    }

    private static List<String> texts(JsonNode array) {
        List<String> out = new ArrayList<>();
        array.forEach(item -> out.add(item.asString()));
        return out;
    }

    @Test
    void theAnswerSaysWhatWasChosenAndWhatOfItIsPlayed() throws Exception {
        JsonNode member = encounter(
                hero("wizard", "[{\"class\":\"wizard\",\"cantrips\":[\"fire-bolt\"],\"prepared\":[\"shield\",\"magic-missile\"]}]"), 200)
                .get("members").get(0);
        JsonNode spells = member.get("hero").get("spells").get(0);

        assertThat(texts(spells.get("cantrips"))).containsExactly("fire-bolt");
        assertThat(texts(spells.get("prepared"))).containsExactly("shield", "magic-missile");
        assertThat(spells.get("allowed")).isEqualTo(mapper.readTree("{\"cantrips\":4,\"prepared\":9}"));
        assertThat(spells.get("from")).isEqualTo(mapper.readTree("{\"cantrips\":\"user\",\"prepared\":\"user\"}"));
        assertThat(spells.has("magicalDiscoveries")).isFalse();
        assertThat(member.get("hero").get("from").get("spells").asString()).isEqualTo("user");
        List<String> entries = new ArrayList<>();
        member.get("hero").get("fidelity").get("entries")
                .forEach(e -> entries.add(e.get("name").asString() + " " + e.get("grade").asString()));
        assertThat(entries).containsExactly(
                "Potent Cantrip not-played", "spells partial", "fire-bolt full", "shield partial", "magic-missile not-played");
    }

    @Test
    void aHeroWhoseSpellsWereNotSentIsAnsweredWithoutTheNewFields() throws Exception {
        JsonNode plain = encounter(hero("wizard", null), 200);
        JsonNode empty = encounter(hero("wizard", "[]"), 200);

        JsonNode spells = plain.get("members").get(0).get("hero").get("spells").get(0);
        assertThat(spells.has("allowed") || spells.has("from") || spells.has("magicalDiscoveries")).isFalse();
        assertThat(empty.get("members").get(0).get("hero")).isEqualTo(plain.get("members").get(0).get("hero"));
    }

    @Test
    void everyFaultIsNamedAtOnceWithItsCodeAndPath() throws Exception {
        JsonNode problem = encounter(hero("fighter", null) + "," + hero("wizard",
                "[{\"class\":\"wizard\",\"cantrips\":[\"cure-wounds\"],\"prepared\":[\"shield\",\"shield\",\"nonsense\"],"
                        + "\"magicalDiscoveries\":[\"fireball\"]}]"), 422);

        assertThat(problem.get("code").asString()).isEqualTo("spell-not-on-list");
        assertThat(named(problem)).containsExactly(
                "spell-not-on-list party[1].spells[0].cantrips[0]",
                "duplicate-spell party[1].spells[0].prepared[1]",
                "unknown-spell party[1].spells[0].prepared[2]",
                "discoveries-not-available party[1].spells[0].magicalDiscoveries");
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "[{\"prepared\":[],\"spellbook\":[]}]|unknown-field party[0].spells[0].spellbook",
        "[{},{\"feets\":1}]|unknown-field party[0].spells[1].feets",
    })
    void aFieldNobodyReadsInAnEntryIsRefused(String spells, String expected) throws Exception {
        assertThat(named(encounter(hero("wizard", spells), 422))).containsExactly(expected);
    }

    @Test
    void spellsNeedTheMembersLevel() throws Exception {
        JsonNode problem = call(post(ENCOUNTER).contentType(MediaType.APPLICATION_JSON).content("""
                {"level":5,"party":[{"type":"build","genome":{"classSlug":"wizard"},"spells":[{"prepared":["shield"]}]}],
                 "enemies":[{"monsterSlug":"troll","count":1}]}"""), 422);

        assertThat(named(problem)).containsExactly("level-required party[0].level");
    }

    @Test
    void listsLongerThanAllowedAreRefusedAsInvalid() throws Exception {
        String thirteen = "[" + "{},".repeat(12) + "{}]";
        String fortyOne = "[{\"prepared\":[" + "\"shield\",".repeat(40) + "\"shield\"]}]";

        for (String spells : new String[] {thirteen, fortyOne, "[{\"magicalDiscoveries\":[\"a\",\"b\",\"c\"]}]", "[null]"}) {
            assertThat(encounter(hero("wizard", spells), 400).get("code").asString()).as(spells).isEqualTo("invalid-request");
        }
        assertThat(encounter(hero("wizard", "[{\"prepared\":\"shield\"}]"), 400).get("code").asString()).isEqualTo("malformed-json");
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "eval|{\"level\":3,\"genome\":{\"classSlug\":\"wizard\"},\"spells\":[{}]}|spells",
        "eval|{\"level\":3,\"genome\":{\"classSlug\":\"wizard\",\"spells\":[{}]}}|genome.spells",
        "campaign|{\"level\":3,\"genome\":{\"classSlug\":\"wizard\"},\"spells\":[{}]}|spells",
        "optimize|{\"level\":3,\"spells\":[{}]}|spells",
    })
    void theOtherEndpointsStillRefuseSpells(String endpoint, String body, String field) throws Exception {
        JsonNode problem = call(post("/api/v1/simulate/" + endpoint).contentType(MediaType.APPLICATION_JSON).content(body), 422);

        assertThat(named(problem)).containsExactly("not-built-yet " + field);
    }

    @Test
    void theCatalogSaysWhatABardOfLevelTenMayName() throws Exception {
        JsonNode answer = call(get("/api/v1/content/spells?class=bard&level=10"), 200);

        assertThat(answer.get("highestSlot").asInt()).isEqualTo(5);
        assertThat(answer.get("allowed"))
                .isEqualTo(mapper.readTree("{\"cantrips\":4,\"prepared\":15,\"magicalDiscoveries\":2,\"fromOtherLists\":2}"));
        assertThat(texts(answer.get("standard").get("magicalDiscoveries"))).containsExactly("bless", "haste");
        List<JsonNode> fireball = new ArrayList<>();
        answer.get("spells").forEach(spell -> {
            if ("fireball".equals(spell.get("slug").asString())) {
                fireball.add(spell);
            }
        });
        assertThat(fireball).hasSize(1);
        assertThat(texts(fireball.get(0).get("for"))).containsExactly("prepared", "magicalDiscoveries");
        assertThat(texts(fireball.get(0).get("lists"))).contains("sorcerer", "wizard");
        assertThat(fireball.get(0).get("grade").asString()).isEqualTo("full");
    }

    @Test
    void aWarlocksArcanumGoesInAndComesOutAsAListOfItsOwn() throws Exception {
        String warlock = "{\"type\":\"build\",\"level\":13,\"genome\":{\"classSlug\":\"warlock\"},"
                + "\"spells\":[{\"mysticArcanum\":[\"finger-of-death\",\"circle-of-death\"]}]}";

        JsonNode spells = encounter(warlock, 200).get("members").get(0).get("hero").get("spells").get(0);

        assertThat(texts(spells.get("mysticArcanum"))).containsExactly("circle-of-death", "finger-of-death");
        assertThat(texts(spells.get("prepared"))).isNotEmpty().doesNotContain("finger-of-death");
        assertThat(spells.get("from").get("mysticArcanum").asString()).isEqualTo("user");
        assertThat(spells.get("allowed")).isEqualTo(mapper.readTree("{\"cantrips\":4,\"prepared\":12}"));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "warlock|10|\"eyebite\"|arcanum-not-available party[0].spells[0].mysticArcanum",
        "warlock|11|\"finger-of-death\"|spell-level-too-high party[0].spells[0].mysticArcanum[0]",
        "warlock|11|\"eyebite\",\"circle-of-death\"|too-many-spells party[0].spells[0].mysticArcanum",
    })
    void anArcanumThatCannotBeHadIsRefused(String genomeClass, int level, String named, String expected) throws Exception {
        String member = "{\"type\":\"build\",\"level\":" + level + ",\"genome\":{\"classSlug\":\"" + genomeClass + "\"},"
                + "\"spells\":[{\"mysticArcanum\":[" + named + "]}]}";

        assertThat(named(encounter(member, 422))).containsExactly(expected);
    }

    /** The page of today reads the list of choices; only a warlock from level 11 gets something new in it. */
    @Test
    void theCatalogSaysOfTheArcanumOnlyWhereThereIsOne() throws Exception {
        JsonNode eleven = call(get("/api/v1/content/spells?class=warlock&level=11"), 200);
        JsonNode ten = call(get("/api/v1/content/spells?class=warlock&level=10"), 200);

        assertThat(texts(eleven.get("allowed").get("mysticArcanum"))).containsExactly("6");
        assertThat(texts(eleven.get("standard").get("mysticArcanum"))).containsExactly("circle-of-death");
        assertThat(ten.get("allowed").has("mysticArcanum") || ten.get("standard").has("mysticArcanum")).isFalse();
        List<String> arcanum = new ArrayList<>();
        eleven.get("spells").forEach(spell -> {
            if (texts(spell.get("for")).contains("mysticArcanum")) {
                arcanum.add(spell.get("slug").asString() + " " + spell.get("level").asInt());
            }
        });
        assertThat(arcanum).isNotEmpty().allMatch(spell -> spell.endsWith(" 6")).contains("eyebite 6");
    }

    @Test
    void theCatalogOfAClassWithoutSpellsIsEmpty() throws Exception {
        JsonNode answer = call(get("/api/v1/content/spells?class=fighter&level=20"), 200);

        assertThat(answer.get("spells").size()).isZero();
        assertThat(answer.get("highestSlot").asInt()).isZero();
        assertThat(answer.get("allowed"))
                .isEqualTo(mapper.readTree("{\"cantrips\":0,\"prepared\":0,\"magicalDiscoveries\":0,\"fromOtherLists\":0}"));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "level=3|class",
        "class=wizard|level",
        "class=artificer&level=3|class",
        "class=wizard&level=0|level",
        "class=wizard&level=21|level",
    })
    void theCatalogNeedsAKnownClassAndALevelOfAHero(String query, String field) throws Exception {
        JsonNode problem = call(get("/api/v1/content/spells?" + query), 400);

        assertThat(problem.get("errors").get(0).get("field").asString()).isEqualTo(field);
    }
}
