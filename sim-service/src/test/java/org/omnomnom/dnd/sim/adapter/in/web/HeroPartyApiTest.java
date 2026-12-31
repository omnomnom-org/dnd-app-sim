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
import org.omnomnom.dnd.sim.application.execution.SimLimits;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** A party that people put together, through the whole stack: what is accepted, what is refused and what is answered. */
@SpringBootTest
@AutoConfigureMockMvc
class HeroPartyApiTest {

    private static final String ENCOUNTER = "/api/v1/simulate/encounter";
    private static final String TROLL = "\"enemies\":[{\"monsterSlug\":\"troll\",\"count\":1}]";

    @Autowired
    MockMvc mvc;

    @Autowired
    ObjectMapper mapper;

    // ---- helpers ----------------------------------------------------------------------------------

    private JsonNode send(String path, String body, int status) throws Exception {
        var res = mvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(body)).andReturn().getResponse();
        assertThat(res.getStatus()).as(res.getContentAsString()).isEqualTo(status);
        return mapper.readTree(res.getContentAsString());
    }

    /** An encounter of these members against one troll, at no request level. */
    private JsonNode encounter(String members, int status) throws Exception {
        return send(ENCOUNTER, "{\"party\":[" + members + "]," + TROLL + ",\"seed\":7}", status);
    }

    private static String hero(String more) {
        return "{\"type\":\"build\",\"level\":5,\"genome\":{\"classSlug\":\"fighter\"}" + more + "}";
    }

    private static void assertRefusal(JsonNode problem, String code, String... fields) {
        assertThat(problem.get("code").asString()).isEqualTo(code);
        List<String> named = new ArrayList<>();
        problem.get("errors").forEach(error -> named.add(error.get("field").asString()));
        assertThat(named).containsExactly(fields);
    }

    // ---- the answer -------------------------------------------------------------------------------

    private static final String EXAMPLE = """
            {"party":[
              {"type":"build","level":5,"name":"Brakka","role":"tank",
               "genome":{"classSlug":"fighter","weaponName":"Longsword","shield":true}},
              {"type":"build","level":4,"name":"Pip","genome":{"classSlug":"rogue"}%s},
              {"type":"build","level":5,"abilityScores":{"str":10,"dex":14,"con":13,"int":12,"wis":11,"cha":8},
               "genome":{"classSlug":"fighter"}},
              {"type":"filler","level":6,"role":"healer"}],
             "enemies":[{"monsterSlug":"troll","count":2}],"runs":200,"seed":7}""";

    @Test
    void theContractsExampleAnswersWhatWasPlayed() throws Exception {
        JsonNode answer = send(ENCOUNTER, EXAMPLE.formatted(""), 200);

        JsonNode sheet = answer.get("members").get(2);
        assertThat(sheet.has("genome")).isFalse();
        assertThat(List.of(sheet.get("id").asString(), sheet.get("name").asString(), sheet.get("level").asString()))
                .containsExactly("hero-3", "fighter hero", "5");
        assertThat(sheet.get("hero").get("fidelity").get("tier").asString()).isEqualTo("minimal");
        assertThat(((tools.jackson.databind.node.ObjectNode) sheet.get("hero")).without("fidelity")).isEqualTo(mapper.readTree("""
                {"classSlug":"fighter","subclass":"champion","classes":[{"class":"fighter","level":5,"subclass":"champion"}],
                 "abilityScores":{"str":10,"dex":14,"con":13,"int":12,"wis":11,"cha":8},
                 "weaponName":"Greatsword","armorName":"Scale Mail","shield":false,"twoHanded":true,
                 "fightingStyle":"great-weapon","maxHp":39,"ac":16,"speedFt":30,"spells":[],
                 "from":{"abilityScores":"user","weaponName":"standard","armorName":"standard","shield":"standard",
                         "twoHanded":"standard","fightingStyle":"standard"},
                 "notes":[]}"""));
    }

    @Test
    void anAnswerToARequestWithoutALevelNamesNoneAndKeepsItsNullLog() throws Exception {
        JsonNode answer = send(ENCOUNTER, EXAMPLE.formatted(""), 200);

        assertThat(answer.has("level")).isFalse();
        assertThat(answer.get("log").isNull()).isTrue();
        JsonNode filler = answer.get("members").get(3);
        assertThat(List.of(filler.get("level").asInt(), filler.has("hero"), filler.has("genome")))
                .containsExactly(6, false, false);
        JsonNode troll = answer.get("members").get(4);
        assertThat(List.of(troll.has("level"), troll.has("hero"))).containsExactly(false, false);
        assertThat(answer.get("members").get(0).get("name").asString()).isEqualTo("Brakka");
    }

    @Test
    void nullsInAHeroArePrinted() throws Exception {
        JsonNode monk = encounter("{\"type\":\"build\",\"level\":1,\"genome\":{\"classSlug\":\"monk\"}}", 200)
                .get("members").get(0).get("hero");

        assertThat(monk.get("subclass").isNull()).isTrue();
        assertThat(monk.get("armorName").isNull()).isTrue();
        assertThat(monk.get("fightingStyle").isNull()).isTrue();
    }

    @Test
    void theSpellsOfACasterCarryItsClass() throws Exception {
        JsonNode wizard = encounter("{\"type\":\"build\",\"level\":5,\"genome\":{\"classSlug\":\"wizard\"}}", 200)
                .get("members").get(0).get("hero");

        assertThat(wizard.get("spells").get(0).get("class").asString()).isEqualTo("wizard");
        assertThat(wizard.get("from").get("spells").asString()).isEqualTo("standard");
    }

    /**
     * What a build without a level and with nothing but its class was answered with before heroes with a level existed:
     * the draws of the seed and their repair, which this answer must go on making.
     */
    @Test
    void buildsWithoutALevelAreDrawnAsBefore() throws Exception {
        assertDrawn(List.of("fighter", "barbarian", "rogue", "ranger", "paladin", "monk"), """
                [{"classSlug":"fighter","abilityAssignment":[5,4,0,1,2,3],"weaponName":"Longsword","armorName":"Scale Mail",
                  "shield":false,"twoHanded":false,"fightingStyle":"defense"},
                 {"classSlug":"barbarian","abilityAssignment":[4,3,5,0,1,2],"weaponName":"Rapier","armorName":null,
                  "shield":false,"twoHanded":false},
                 {"classSlug":"rogue","abilityAssignment":[0,5,1,3,2,4],"weaponName":"Rapier",
                  "armorName":"Studded Leather Armor","shield":false,"twoHanded":false},
                 {"classSlug":"ranger","abilityAssignment":[1,0,2,5,3,4],"weaponName":"Longsword",
                  "armorName":"Studded Leather Armor","shield":false,"twoHanded":false,"fightingStyle":"defense"},
                 {"classSlug":"paladin","abilityAssignment":[0,3,4,1,5,2],"weaponName":"Greataxe","armorName":"Splint Armor",
                  "shield":false,"twoHanded":true,"fightingStyle":"great-weapon"},
                 {"classSlug":"monk","abilityAssignment":[3,4,0,5,1,2],"weaponName":"Shortsword","armorName":null,
                  "shield":false,"twoHanded":false}]""");
        assertDrawn(List.of("wizard", "cleric", "bard", "sorcerer", "warlock", "druid"), """
                [{"classSlug":"wizard","abilityAssignment":[5,4,3,0,1,2],"weaponName":"Greataxe","armorName":null,
                  "shield":false,"twoHanded":true},
                 {"classSlug":"cleric","abilityAssignment":[0,4,3,5,2,1],"weaponName":"Longsword","armorName":null,
                  "shield":false,"twoHanded":false},
                 {"classSlug":"bard","abilityAssignment":[0,1,2,3,4,5],"weaponName":"Shortsword","armorName":null,
                  "shield":false,"twoHanded":false},
                 {"classSlug":"sorcerer","abilityAssignment":[5,0,4,1,2,3],"weaponName":"Greataxe","armorName":null,
                  "shield":false,"twoHanded":true},
                 {"classSlug":"warlock","abilityAssignment":[1,5,0,3,4,2],"weaponName":"Shortsword","armorName":null,
                  "shield":false,"twoHanded":false},
                 {"classSlug":"druid","abilityAssignment":[4,5,1,3,0,2],"weaponName":"Greataxe","armorName":null,
                  "shield":false,"twoHanded":true}]""");
    }

    private void assertDrawn(List<String> classes, String genomes) throws Exception {
        String party = String.join(",", classes.stream()
                .map(c -> "{\"type\":\"build\",\"genome\":{\"classSlug\":\"" + c + "\"}}")
                .toList());
        JsonNode members = send(ENCOUNTER, "{\"level\":5,\"party\":[" + party + "]," + TROLL + ",\"seed\":7}", 200).get("members");
        List<JsonNode> drawn = new ArrayList<>();
        for (int i = 0; i < classes.size(); i++) {
            drawn.add(members.get(i).get("genome"));
        }
        List<JsonNode> expected = new ArrayList<>();
        mapper.readTree(genomes).forEach(expected::add);
        assertThat(drawn).containsExactlyElementsOf(expected);
    }

    @Autowired
    SimLimits limits;

    @Test
    void anEncounterMayPlayTwoMinutesAsTheServiceIsShipped() {
        assertThat(limits.encounterSeconds()).isEqualTo(120);
    }

    // ---- reserved and unknown fields --------------------------------------------------------------

    @Test
    void theContractsExampleWithASpeciesIsRefused() throws Exception {
        JsonNode problem = send(ENCOUNTER, EXAMPLE.formatted(",\"species\":\"elf\""), 422);

        assertThat(problem).isEqualTo(mapper.readTree("""
                {"type":"urn:dnd-app-sim:problem:not-built-yet","title":"Unprocessable request","status":422,
                 "code":"not-built-yet","detail":"species is not played yet; leave the field out",
                 "errors":[{"field":"party[1].species","message":"species is not played yet; leave the field out",
                            "code":"not-built-yet"}]}"""));
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "species", "classes", "subclass", "effects", "equipment", "notPlayed"})
    void eachReservedNameIsRefusedOnAMemberAndInItsGenome(String name) throws Exception {
        assertRefusal(encounter(hero(",\"" + name + "\":\"x\""), 422), "not-built-yet", "party[0]." + name);
        assertRefusal(encounter("{\"type\":\"filler\",\"level\":5,\"role\":\"tank\",\"" + name + "\":[1]}", 422),
                "not-built-yet", "party[0]." + name);
        assertRefusal(
                encounter("{\"type\":\"build\",\"level\":5,\"genome\":{\"classSlug\":\"fighter\",\"" + name + "\":{}}}", 422),
                "not-built-yet", "party[0].genome." + name);
        encounter(hero(",\"" + name + "\":null"), 200);
        encounter(hero(",\"" + name + "\":[]"), 200);
    }

    /** Spells are read on a member now: what is no list of entries is refused as of the wrong type, and a genome's as before. */
    @Test
    void spellsAreReadOnAMemberAndStayRefusedInAGenomeAndOnAFiller() throws Exception {
        assertThat(encounter(hero(",\"spells\":\"x\""), 400).get("code").asString()).isEqualTo("malformed-json");
        assertRefusal(encounter("{\"type\":\"filler\",\"level\":5,\"role\":\"tank\",\"spells\":[{}]}", 422),
                "not-built-yet", "party[0].spells");
        assertRefusal(encounter("{\"type\":\"build\",\"level\":5,\"genome\":{\"classSlug\":\"fighter\",\"spells\":{}}}", 422),
                "not-built-yet", "party[0].genome.spells");
        encounter(hero(",\"spells\":null"), 200);
        encounter(hero(",\"spells\":[]"), 200);
    }

    /** A background and feats are read on a member; a genome and a filler hold neither. */
    @Test
    void aBackgroundAndFeatsStayRefusedInAGenomeAndOnAFiller() throws Exception {
        for (String name : new String[] {"background", "feats"}) {
            assertRefusal(encounter("{\"type\":\"build\",\"level\":5,\"genome\":{\"classSlug\":\"fighter\",\"" + name + "\":{}}}",
                    422), "not-built-yet", "party[0].genome." + name);
        }
        assertRefusal(encounter("{\"type\":\"filler\",\"level\":5,\"role\":\"tank\",\"feats\":[{\"feat\":\"alert\"}]}", 422),
                "not-built-yet", "party[0].feats");
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "eval|{\"level\":3,\"genome\":{\"classSlug\":\"fighter\"},\"runs\":1%s}",
        "campaign|{\"level\":3,\"genome\":{\"classSlug\":\"fighter\"},\"days\":1%s}",
        "optimize|{\"level\":3,\"classes\":[\"fighter\"],\"ga\":{\"populationSize\":2,\"generations\":0,\"evalRuns\":1}%s}",
    })
    void theOtherEndpointsRefuseTheReservedNamesAndIgnoreTheRestAsEver(String endpoint, String body) throws Exception {
        int accepted = "optimize".equals(endpoint) ? 202 : 200;

        assertRefusal(send("/api/v1/simulate/" + endpoint, body.formatted(",\"feats\":[\"alert\"]"), 422),
                "not-built-yet", "feats");
        assertRefusal(send("/api/v1/simulate/" + endpoint, body.formatted(",\"items\":[{}]"), 422),
                "not-built-yet", "items");
        send("/api/v1/simulate/" + endpoint, body.formatted(",\"nonsense\":1,\"items\":[],\"species\":null"), accepted);
    }

    @Test
    void reservedNamesInTheGenomeOfTheOtherEndpointsAreRefused() throws Exception {
        assertRefusal(send("/api/v1/simulate/eval", "{\"level\":3,\"genome\":{\"classSlug\":\"fighter\",\"subclass\":\"x\"}}", 422),
                "not-built-yet", "genome.subclass");
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "encounter|{\"party\":[{\"type\":\"build\",\"level\":99,\"name\":\"<b>\",\"effects\":[1]}],\"runs\":0}|party[0].effects",
        "encounter|{\"party\":[null,{\"type\":\"build\",\"classes\":[1],\"genome\":{}}]}|party[1].classes",
        "eval|{\"level\":4,\"feats\":[1]}|feats",
        "campaign|{\"genome\":{\"subclass\":\"x\"},\"days\":0}|genome.subclass",
        "optimize|{\"preset\":\"slow\",\"items\":[1]}|items",
    })
    void aReservedFieldIsNotHiddenByWhatElseIsWrong(String endpoint, String body, String field) throws Exception {
        assertRefusal(send("/api/v1/simulate/" + endpoint, body, 422), "not-built-yet", field);
    }

    @Test
    void anUnknownFieldIsNotHiddenByWhatElseIsWrong() throws Exception {
        assertRefusal(encounter(hero(",\"feets\":1,\"name\":\"<b>\""), 422), "unknown-field", "party[0].feets");
    }

    @ParameterizedTest
    @ValueSource(strings = {"null", "{}", "{\"party\":null}", "{\"party\":[null]}"})
    void aBodyWithNothingToReadIsStillOnlyInvalid(String body) throws Exception {
        send(ENCOUNTER, body, 400);
        send("/api/v1/simulate/eval", body, 400);
    }

    @Test
    void aFieldNobodyReadsIsRefusedWhereverAMemberHoldsIt() throws Exception {
        assertRefusal(encounter(hero(",\"feets\":1"), 422), "unknown-field", "party[0].feets");
        assertRefusal(encounter(hero(",\"unknown\":1"), 422), "unknown-field", "party[0].unknown");
        assertRefusal(encounter(hero(",\"unread\":{\"a\":1}"), 422), "unknown-field", "party[0].unread");
        assertRefusal(encounter("{\"type\":\"build\",\"genome\":{\"classSlug\":\"fighter\",\"wepon\":\"x\"},\"level\":5}", 422),
                "unknown-field", "party[0].genome.wepon");
        assertRefusal(
                encounter(hero(",\"abilityScores\":{\"str\":10,\"dex\":10,\"con\":10,\"int\":10,\"wis\":10,\"cha\":10,\"luck\":1}"), 422),
                "unknown-field", "party[0].abilityScores.luck");
        assertRefusal(encounter("{\"type\":\"filler\",\"level\":5,\"role\":\"tank\",\"genome\":{\"classSlug\":\"fighter\"}}", 422),
                "unknown-field", "party[0].genome");
    }

    @Test
    void aBuildWithoutALevelTakesNoUnknownFieldEitherButTheRequestItselfDoes() throws Exception {
        String build = "{\"type\":\"build\",\"genome\":{\"classSlug\":\"fighter\"}";

        assertRefusal(send(ENCOUNTER, "{\"level\":3,\"party\":[" + build + ",\"feets\":1}]," + TROLL + "}", 422),
                "unknown-field", "party[0].feets");
        send(ENCOUNTER, "{\"level\":3,\"party\":[" + build + "}]," + TROLL + ",\"feets\":1,\"feats\":[1]}", 200);
    }

    @Test
    void atMostTenUnknownFieldsAreNamedAndEachByAtMostSixtyFourCharacters() throws Exception {
        StringBuilder many = new StringBuilder();
        for (int i = 10; i < 30; i++) {
            many.append(",\"f").append(i).append("\":1");
        }
        JsonNode problem = encounter(hero(many.toString()), 422);
        assertThat(problem.get("errors").size()).isEqualTo(10);

        JsonNode longName = encounter(hero(",\"" + "a".repeat(500) + "\":1"), 422);
        assertThat(longName.get("errors").get(0).get("field").asString()).isEqualTo("party[0]." + "a".repeat(64));
        assertThat(longName.get("detail").asString()).hasSizeLessThan(120);
    }

    @Test
    void aGenomeWithoutALevelIsSearchedForWhatNobodyReads() throws Exception {
        String request = "{\"level\":3,\"party\":[{\"type\":\"build\",\"genome\":{\"classSlug\":\"fighter\",%s}}]," + TROLL + "}";

        assertRefusal(send(ENCOUNTER, request.formatted("\"wepon\":1"), 422), "unknown-field", "party[0].genome.wepon");
        assertRefusal(send(ENCOUNTER, request.formatted("\"feats\":[1]"), 422), "not-built-yet", "party[0].genome.feats");
    }

    @Test
    void aReservedFieldIsRefusedBeforeAnUnknownOne() throws Exception {
        assertRefusal(encounter(hero(",\"feets\":1,\"species\":[1]"), 422), "not-built-yet", "party[0].species");
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "\"type\":null,", "\"type\":\"robot\",", "\"type\":\"Build\",", "\"type\":\"\",",
        "\"tpye\":\"build\",", "\"junk\":1,", "\"effects\":[1],"})
    void aTypeThatIsMissingOrUnknownIsWhatTheAnswerNames(String type) throws Exception {
        String member = "{" + type + "\"genome\":{\"classSlug\":\"fighter\"}}";

        assertRefusal(send(ENCOUNTER, "{\"level\":5,\"party\":[" + member + "]," + TROLL + "}", 400),
                "invalid-request", "party[0].type");
        assertRefusal(send(ENCOUNTER, "{\"level\":5,\"party\":[{" + type + "\"role\":\"tank\",\"abilityScores\":{}}]," + TROLL
                + "}", 400), "invalid-request", "party[0].type");
    }

    // ---- whole numbers ----------------------------------------------------------------------------

    private static final String SCORES = "\"abilityScores\":{\"str\":%s,\"dex\":14,\"con\":14,\"int\":10,\"wis\":10,\"cha\":10}";

    @ParameterizedTest
    @ValueSource(strings = {"5.5", "5.9", "\"5\"", "true", "[5]", "{}"})
    void aLevelThatIsNoWholeNumberIsRefused(String level) throws Exception {
        assertRefusal(encounter("{\"type\":\"build\",\"genome\":{\"classSlug\":\"fighter\"},\"level\":" + level + "}", 400),
                "invalid-request", "party[0].level");
        assertRefusal(encounter("{\"type\":\"filler\",\"role\":\"tank\",\"level\":" + level + "}", 400),
                "invalid-request", "party[0].level");
    }

    @ParameterizedTest
    @ValueSource(strings = {"str", "dex", "con", "int", "wis", "cha"})
    void aScoreThatIsNoWholeNumberIsRefused(String ability) throws Exception {
        for (String score : List.of("12.7", "\"12\"")) {
            String scores = SCORES.formatted(14).replaceFirst("\"" + ability + "\":\\d\\d", "\"" + ability + "\":" + score);

            assertRefusal(encounter(hero("," + scores), 400), "invalid-request", "party[0].abilityScores." + ability);
        }
    }

    @Test
    void whatIsNoWholeNumberIsNamedBesideTheOtherErrorsOfTheRequest() throws Exception {
        JsonNode problem = encounter("{\"type\":\"build\",\"genome\":{\"classSlug\":\"fighter\"},\"level\":5.5,\"name\":\"<b>\","
                + SCORES.formatted("12.7") + "}", 400);

        assertThat(problem.get("errors")).extracting(e -> e.get("field").asString())
                .containsExactlyInAnyOrder("party[0].level", "party[0].name", "party[0].abilityScores.str");
    }

    @Test
    void aWholeNumberMayBeWrittenWithAPoint() throws Exception {
        JsonNode played = encounter("{\"type\":\"build\",\"genome\":{\"classSlug\":\"fighter\"},\"level\":5.0,"
                + SCORES.formatted("15.0") + "}", 200).get("members").get(0);

        assertThat(played.get("level").asInt()).isEqualTo(5);
        assertThat(played.get("hero").get("abilityScores").get("str").asInt()).isEqualTo(15);
    }

    @ParameterizedTest
    @ValueSource(strings = {"1e400", "4294967306", "-4294967286", "18446744073709551626"})
    void aNumberPastTheIntsDoesNotWrapIntoTheRange(String number) throws Exception {
        assertRefusal(encounter("{\"type\":\"build\",\"genome\":{\"classSlug\":\"fighter\"},\"level\":" + number + "}", 400),
                "invalid-request", "party[0].level");
        assertRefusal(encounter(hero("," + SCORES.formatted(number)), 400), "invalid-request", "party[0].abilityScores.str");
    }

    // ---- what a level is needed for ---------------------------------------------------------------

    @ParameterizedTest
    @ValueSource(strings = {
        "{\"type\":\"build\",\"genome\":{\"classSlug\":\"fighter\"},\"name\":\"A\"}",
        "{\"type\":\"build\",\"genome\":{\"classSlug\":\"fighter\"},\"role\":\"tank\"}",
        "{\"type\":\"build\",\"genome\":{\"classSlug\":\"fighter\"},"
                + "\"abilityScores\":{\"str\":1,\"dex\":1,\"con\":1,\"int\":1,\"wis\":1,\"cha\":1}}",
        "{\"type\":\"filler\",\"role\":\"tank\",\"name\":\"A\"}",
    })
    void whatOnlyAHeroHasNeedsItsLevel(String member) throws Exception {
        assertRefusal(send(ENCOUNTER, "{\"level\":3,\"party\":[" + member + "]," + TROLL + "}", 422),
                "level-required", "party[0].level");
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "|" + TROLL,
        "|\"scenarioId\":\"solo-l3-pack-low\"",
        "\"level\":4,|\"scenarioId\":\"solo-l3-pack-low\"",
    })
    void theRequestsLevelIsNeededForAMemberWithoutOneAndForAScenario(String level, String enemies) throws Exception {
        String member = enemies.startsWith("\"scenarioId") ? hero("") : "{\"type\":\"filler\",\"role\":\"tank\"}";

        JsonNode problem = send(ENCOUNTER, "{" + (level == null ? "" : level) + "\"party\":[" + member + "]," + enemies + "}", 400);

        assertRefusal(problem, "invalid-request", "level");
    }

    @Test
    void aMemberMayHaveAnyLevelBesideAScenarioOfOneOfTheFour() throws Exception {
        JsonNode answer = send(ENCOUNTER, "{\"level\":3,\"party\":[" + hero("") + "],\"scenarioId\":\"solo-l3-pack-low\"}", 200);

        assertThat(answer.get("level").asInt()).isEqualTo(3);
        assertThat(answer.get("members").get(0).get("level").asInt()).isEqualTo(5);
    }

    // ---- values out of bounds ---------------------------------------------------------------------

    @ParameterizedTest
    @ValueSource(strings = {
        "<b>", " Ann", "Ann\\nLee", "a2345678901234567890123456789012345678901", ""})
    void aNameThatCouldBeTakenForMarkupOrIsTooLongIsRefused(String name) throws Exception {
        assertRefusal(encounter(hero(",\"name\":\"" + name + "\""), 400), "invalid-request", "party[0].name");
    }

    @Test
    void aNameInAnyScriptOfFortyCharactersIsShown() throws Exception {
        String name = "Zoë O'Brien-Дарья, the 2nd. 012345678901";

        assertThat(name).hasSize(40);
        assertThat(encounter(hero(",\"name\":\"" + name + "\""), 200).get("members").get(0).get("name").asString())
                .isEqualTo(name);
    }

    @Test
    void aRefusedNameIsToldTheRuleInWords() throws Exception {
        JsonNode problem = encounter(hero(",\"name\":\"Bob (tank)\""), 400);

        assertThat(problem.get("errors").get(0).get("message").asString())
                .isEqualTo("must be 1 to 40 letters, digits, spaces and . , ' ’ -, and start with a letter or a digit");
    }

    @ParameterizedTest
    @CsvSource({"0", "21"})
    void aLevelOutsideOneToTwentyIsRefused(int level) throws Exception {
        assertRefusal(encounter("{\"type\":\"build\",\"genome\":{\"classSlug\":\"fighter\"},\"level\":" + level + "}", 400),
                "invalid-request", "party[0].level");
        assertRefusal(send(ENCOUNTER, "{\"level\":" + level + ",\"party\":[" + hero("") + "]," + TROLL + "}", 400),
                "invalid-request", "level");
    }

    @Test
    void everyScoreIsGivenAndFromOneToThirty() throws Exception {
        JsonNode problem = encounter(hero(",\"abilityScores\":{\"str\":0,\"dex\":31,\"con\":10,\"int\":31,\"wis\":10}"), 400);

        assertThat(problem.get("errors")).extracting(e -> e.get("field").asString(), e -> e.get("message").asString())
                .containsExactly(
                        tuple("party[0].abilityScores.str", "must be between 1 and 30"),
                        tuple("party[0].abilityScores.dex", "must be between 1 and 30"),
                        tuple("party[0].abilityScores.int", "must be between 1 and 30"),
                        tuple("party[0].abilityScores.cha", "is required"));
    }

    @Test
    void whatTheHeroCannotBeIsRefusedWithItsField() throws Exception {
        assertRefusal(encounter("{\"type\":\"build\",\"level\":5,\"genome\":{\"classSlug\":\"rogue\",\"shield\":true}}", 422),
                "gear-does-not-fit", "party[0].genome.shield");
        assertRefusal(encounter("{\"type\":\"build\",\"level\":5,\"genome\":{\"classSlug\":\"wizard\",\"weaponName\":\"Rapier\"}}", 422),
                "gear-not-used", "party[0].genome.weaponName");
        assertRefusal(encounter("{\"type\":\"build\",\"level\":5,\"role\":\"healer\",\"genome\":{\"classSlug\":\"rogue\"}}", 422),
                "role-not-offered", "party[0].role");
    }
}
