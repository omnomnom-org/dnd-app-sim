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

/** Magic items over HTTP: how they are taken and refused and what the answer says of them. */
@SpringBootTest
@AutoConfigureMockMvc
class HeroItemsApiTest {

    private static final String ENCOUNTER = "/api/v1/simulate/encounter";
    private static final String CHOSEN = """
            ,"items":[
              {"item":"weapon-2","choices":{"on":"main"}},
              {"item":"cloak-of-protection"},
              {"item":"elven-chain","choices":{"base":"Chain Shirt"}},
              {"item":"belt-of-giant-strength-hill"}]""";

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

    private static String member(String classSlug, int level, String more) {
        return "{\"type\":\"build\",\"level\":" + level + ",\"genome\":{\"classSlug\":\"" + classSlug + "\"}" + more + "}";
    }

    private static String fighter(String more) {
        return member("fighter", 5, more);
    }

    private static List<String> named(JsonNode problem) {
        List<String> named = new ArrayList<>();
        problem.get("errors").forEach(error -> named.add(error.get("code").asString() + " " + error.get("field").asString()));
        return named;
    }

    @Test
    void theContractsExampleAnswersTheItemsAndTheAttacks() throws Exception {
        JsonNode hero = encounter(member("ranger", 11, CHOSEN), 200).get("members").get(0).get("hero");

        assertThat(hero.get("items")).isEqualTo(mapper.readTree("""
                [{"item":"weapon-2","name":"Weapon, +2","attuned":false,"on":"main"},
                 {"item":"cloak-of-protection","name":"Cloak of Protection","attuned":true},
                 {"item":"elven-chain","name":"Elven Chain","attuned":false},
                 {"item":"belt-of-giant-strength-hill","name":"Belt of Giant Strength (Hill Giant)","attuned":true}]"""));
        assertThat(hero.get("attacks").valueStream().map(attack -> attack.get("weapon").asString() + " "
                        + attack.get("damage").asString()))
                .containsExactly("Longbow 1d8+7", "Shortsword 1d6+5");
        assertThat(hero.get("attacks").get(0).propertyNames()).containsExactly("weapon", "toHit", "damage");
        List<String> graded = new ArrayList<>();
        hero.get("fidelity").get("entries").forEach(entry -> {
            if ("item".equals(entry.get("of").asString())) {
                graded.add(entry.get("name").asString() + " " + entry.get("from").asString() + " "
                        + entry.get("grade").asString());
            }
        });
        assertThat(graded).containsExactly("weapon-2 user full", "cloak-of-protection user full", "elven-chain user full",
                "belt-of-giant-strength-hill user full");
    }

    /** What is accepted today as naming nothing still gets today's answer, to the byte. */
    @ParameterizedTest
    @ValueSource(strings = {",\"items\":[]", ",\"items\":null"})
    void namingNothingGivesTheAnswerWithoutIt(String nothing) throws Exception {
        String without = raw(ENCOUNTER, party(fighter("")), 200);

        assertThat(raw(ENCOUNTER, party(fighter(nothing)), 200)).isEqualTo(without);
        assertThat(mapper.readTree(without).get("members").get(0).get("hero").propertyNames())
                .isNotEmpty()
                .doesNotContain("items", "attacks");
    }

    /**
     * The background, the levels and the manual start from the person's own scores, the belt comes after them, and a feat
     * asks for what the hero has without it.
     */
    @Test
    void ownScoresAManualAndABeltGoTogether() throws Exception {
        String own = ",\"baseScores\":{\"str\":%d,\"dex\":8,\"con\":14,\"int\":16,\"wis\":12,\"cha\":8}";
        String more = ",\"items\":[{\"item\":\"manual-of-bodily-health\"},{\"item\":\"belt-of-giant-strength-hill\"}]"
                + ",\"feats\":[{\"feat\":\"grappler\",\"from\":\"class\",\"level\":4,\"choices\":{\"raise\":[\"str\"]}}]";

        JsonNode hero = encounter(member("wizard", 5, own.formatted(13) + more), 200).get("members").get(0).get("hero");

        // Background +2 Intelligence and +1 Constitution, Grappler +1 Strength, the manual +2 Constitution, the belt last.
        assertThat(hero.get("abilityScores")).isEqualTo(mapper.readTree(
                "{\"str\":21,\"dex\":8,\"con\":17,\"int\":18,\"wis\":12,\"cha\":8}"));
        assertThat(named(encounter(member("wizard", 5, own.formatted(12) + more), 422)))
                .containsExactly("feat-prerequisite party[0].feats[0].feat");
    }

    @Test
    void twoSetsOfScoresAreSaidBeforeAnythingOfTheItems() throws Exception {
        String scores = ":{\"str\":13,\"dex\":8,\"con\":14,\"int\":16,\"wis\":12,\"cha\":8}";
        String cloaks = ",\"items\":[{\"item\":\"cloak-of-protection\"},{\"item\":\"cloak-of-protection\"}]";

        JsonNode problem = encounter(
                member("wizard", 5, ",\"baseScores\"" + scores + ",\"abilityScores\"" + scores + cloaks), 422);

        assertThat(named(problem)).containsExactly("two-ability-scores party[0].baseScores");
    }

    @Test
    void thereIsNoAttunedAndNoQuantity() throws Exception {
        JsonNode problem = encounter(fighter("""
                ,"items":[{"item":"cloak-of-protection","attuned":false,"quantity":2,"choices":{"onn":"main"}}]"""), 422);

        assertThat(named(problem)).containsExactlyInAnyOrder("unknown-field party[0].items[0].attuned",
                "unknown-field party[0].items[0].quantity", "unknown-field party[0].items[0].choices.onn");
    }

    @Test
    void refusedItemsNameTheirPlace() throws Exception {
        JsonNode problem = encounter(fighter(",\"items\":[{\"item\":\"wepon-1\"}]") + "," + fighter("""
                ,"items":[{"item":"cloak-of-protection"},{"item":"cloak-of-protection"}]"""), 422);

        assertThat(problem.get("code").asString()).isEqualTo("unknown-item");
        assertThat(named(problem)).containsExactly("unknown-item party[0].items[0].item", "item-twice party[1].items[1].item");
    }

    @Test
    void wrongTypesAndSizesAreRefusedAsSuch() throws Exception {
        String one = "{\"item\":\"cloak-of-protection\"}";
        String tooMany = ",\"items\":[" + (one + ",").repeat(20) + one + "]";
        String tooLong = ",\"items\":[{\"item\":\"" + "a".repeat(61) + "\"}]";

        for (String wrong : new String[] {tooMany, tooLong, ",\"items\":[null]", ",\"items\":[{}]",
            ",\"items\":[{\"item\":\"weapon-1\",\"choices\":{\"on\":\"" + "a".repeat(61) + "\"}}]"}) {
            assertThat(encounter(fighter(wrong), 400).get("code").asString()).as(wrong).isEqualTo("invalid-request");
        }
        for (String wrong : new String[] {",\"items\":\"cloak-of-protection\"", ",\"items\":[\"cloak-of-protection\"]"}) {
            assertThat(encounter(fighter(wrong), 400).get("code").asString()).as(wrong).isEqualTo("malformed-json");
        }
        assertThat(named(encounter(fighter(",\"items\":[" + (one + ",").repeat(19) + one + "]"), 422))).isNotEmpty()
                .allSatisfy(fault -> assertThat(fault).startsWith("item-twice "));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "{\"type\":\"build\",\"genome\":{\"classSlug\":\"fighter\"},\"items\":[{\"item\":\"weapon-1\"}]}|level-required party[0].level",
        "{\"type\":\"filler\",\"level\":5,\"role\":\"tank\",\"items\":[{\"item\":\"weapon-1\"}]}|not-built-yet party[0].items",
        "{\"type\":\"build\",\"level\":5,\"genome\":{\"classSlug\":\"fighter\",\"items\":[1]}}|not-built-yet party[0].genome.items",
    })
    void onlyAHeroWithALevelHasItems(String member, String refusal) throws Exception {
        String body = "{\"level\":5,\"party\":[" + member + "],\"enemies\":[{\"monsterSlug\":\"troll\",\"count\":1}]}";

        assertThat(named(mapper.readTree(raw(ENCOUNTER, body, 422)))).containsExactly(refusal);
    }

    @Test
    void theRefusalOfAMissingLevelNamesItemsToWhoNamedThem() throws Exception {
        String body = "{\"level\":5,\"party\":[{\"type\":\"build\",\"genome\":{\"classSlug\":\"fighter\"},"
                + "\"items\":[{\"item\":\"weapon-1\"}]}],\"enemies\":[{\"monsterSlug\":\"troll\",\"count\":1}]}";

        JsonNode problem = mapper.readTree(raw(ENCOUNTER, body, 422));

        assertThat(problem.get("detail").asString())
                .isEqualTo("a member with a name, role, abilityScores, spells or items needs its level");
        assertThat(problem.get("errors").get(0).get("message").asString())
                .isEqualTo("is required: name, role, abilityScores, spells and items are for a member with a level");
    }

    @ParameterizedTest
    @ValueSource(strings = {"eval|\"runs\":1", "campaign|\"days\":1", "optimize|\"classes\":[\"fighter\"]"})
    void theOtherEndpointsStillRefuseItems(String endpoint) throws Exception {
        String[] parts = endpoint.split("\\|", 2);
        String body = "{\"level\":3,\"genome\":{\"classSlug\":\"fighter\"}," + parts[1] + ",\"items\":[{\"item\":\"weapon-1\"}]}";

        assertThat(named(mapper.readTree(raw("/api/v1/simulate/" + parts[0], body, 422))))
                .containsExactly("not-built-yet items");
    }

    @Test
    void aPartyWithItemsFeatsAndSpellsFromLevel1To20IsPlayed() throws Exception {
        String archer = "{\"type\":\"build\",\"level\":5,"
                + "\"genome\":{\"classSlug\":\"fighter\",\"weaponName\":\"Longbow\"},"
                + "\"background\":{\"slug\":\"soldier\",\"raise\":[\"str\",\"str\",\"con\"]},"
                + "\"items\":[{\"item\":\"weapon-1\"},{\"item\":\"gauntlets-of-ogre-power\"}]}";
        String party = String.join(",",
                member("rogue", 1, """
                        ,"items":[{"item":"bracers-of-archery"},{"item":"cloak-of-protection"}]"""),
                archer,
                member("wizard", 11, """
                        ,"spells":[{"prepared":["fireball"]}],
                         "items":[{"item":"elven-chain"},{"item":"wand-of-the-war-mage-2"}]"""),
                member("druid", 20, """
                        ,"feats":[{"feat":"alert","from":"other"}],
                         "items":[{"item":"shield-1"},{"item":"stone-of-good-luck"},{"item":"manual-of-bodily-health"}]"""));

        JsonNode members = encounter(party, 200).get("members");

        List<Integer> items = new ArrayList<>();
        members.forEach(member -> {
            if (member.has("hero")) {
                items.add(member.get("hero").get("items").size());
            }
        });
        assertThat(items).containsExactly(2, 2, 2, 3);
    }

    @Test
    void aWarlockWithItemsAndAllFourArcanumSpellsIsToldOfBoth() throws Exception {
        String arcanum = """
                ,"spells":[{"mysticArcanum":["weird","befuddlement","finger-of-death","circle-of-death"]}]""";
        String items = """
                ,"items":[{"item":"wand-of-the-war-mage-2"},{"item":"amulet-of-health"}]""";

        JsonNode hero = hero(member("warlock", 17, arcanum + items));
        List<String> without = graded(hero(member("warlock", 17, arcanum)));
        List<String> both = graded(hero);

        assertThat(hero.get("spells").get(0).get("mysticArcanum").valueStream().map(JsonNode::asString))
                .containsExactly("circle-of-death", "finger-of-death", "befuddlement", "weird");
        assertThat(hero.get("items").valueStream().map(item -> item.get("item").asString()))
                .containsExactly("wand-of-the-war-mage-2", "amulet-of-health");
        assertThat(both.stream().filter(entry -> !entry.startsWith("feature ")))
                .startsWith("item wand-of-the-war-mage-2 full", "item amulet-of-health no-effect", "spell spells partial",
                        "spell circle-of-death full", "spell finger-of-death partial", "spell befuddlement partial",
                        "spell weird full");
        assertThat(without).isNotEmpty().noneMatch(entry -> entry.startsWith("feature Mystic Arcanum"));
        assertThat(both.stream().filter(entry -> !entry.startsWith("item "))).containsExactlyElementsOf(without);
    }

    private JsonNode hero(String member) throws Exception {
        return encounter(member, 200).get("members").get(0).get("hero");
    }

    private static List<String> graded(JsonNode hero) {
        List<String> graded = new ArrayList<>();
        hero.get("fidelity").get("entries").forEach(entry -> graded.add(
                entry.get("of").asString() + " " + entry.get("name").asString() + " " + entry.get("grade").asString()));
        return graded;
    }
}
