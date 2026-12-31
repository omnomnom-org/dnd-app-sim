package org.omnomnom.dnd.sim.adapter.in.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.omnomnom.dnd.sim.domain.core.RulesVersion;
import org.omnomnom.dnd.sim.domain.scenario.LibraryVersion;
import org.omnomnom.dnd.sim.testsupport.OpenApiSchema;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** The read-only content endpoints (the CLI {@code browse} mode and the lists a client needs to build requests). */
@SpringBootTest
@AutoConfigureMockMvc
class ContentApiTest {

    @Autowired
    MockMvc mvc;

    @Autowired
    ObjectMapper mapper;

    private JsonNode fetch(String url) throws Exception {
        return mapper.readTree(mvc.perform(get(url)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
    }

    @Test
    void theEngineNamesTheRulesAndTheLibrariesItPlays() throws Exception {
        JsonNode engine = fetch("/api/v1/content/engine");
        OpenApiSchema.assertConforms(engine, "Engine");
        assertThat(engine.propertyNames()).containsExactly("name", "rulesVersion", "libraryVersion");
        assertThat(engine.get("name").asString()).isEqualTo("dnd-app-sim");
        assertThat(engine.get("rulesVersion").asInt()).isEqualTo(RulesVersion.CURRENT);
        assertThat(engine.get("libraryVersion").asInt()).isEqualTo(LibraryVersion.CURRENT);
    }

    @Test
    void twelveClassesWithTheirSubclass() throws Exception {
        JsonNode classes = fetch("/api/v1/content/classes?level=3");
        assertThat(classes).hasSize(12);
        assertThat(classes.get(0).get("slug").asString()).isEqualTo("fighter");
        assertThat(classes.get(0).get("subclass").asString()).isEqualTo("champion");
        assertThat(classes.get(0).get("kind").asString()).isEqualTo("martial");
        assertThat(classes.get(11).get("slug").asString()).isEqualTo("druid");
        assertThat(classes.get(11).get("kind").asString()).isEqualTo("caster");
    }

    @Test
    void rolesIncludeEqualAndMarkPartyOnlyOnes() throws Exception {
        JsonNode roles = fetch("/api/v1/content/roles");
        assertThat(roles).hasSize(8);
        assertThat(roles.get(0).get("name").asString()).isEqualTo("equal");
        assertThat(roles.get(0).get("weights").get("support").asDouble()).isEqualTo(1.0);
        List<String> partyOnly = new ArrayList<>();
        for (JsonNode r : roles) {
            if (r.get("partyOnly").asBoolean()) {
                partyOnly.add(r.get("name").asString());
            }
        }
        assertThat(partyOnly).containsExactlyInAnyOrder("healer", "buffer", "controller");
        JsonNode tank = null;
        for (JsonNode r : roles) {
            if (r.get("name").asString().equals("tank")) {
                tank = r;
            }
        }
        assertThat(tank.get("weights").get("survival").asDouble()).isEqualTo(3.0);
    }

    @Test
    void scenariosListSoloAndPartyEncounters() throws Exception {
        JsonNode scenarios = fetch("/api/v1/content/scenarios?level=3");
        assertThat(scenarios).hasSize(13 + 6);
        scenarios.forEach(s -> OpenApiSchema.assertConforms(s, "ScenarioInfo"));
        JsonNode grimlock = scenarios.get(0);
        assertThat(grimlock.get("id").asString()).isEqualTo("solo-l3-single-easy");
        assertThat(grimlock.get("kind").asString()).isEqualTo("solo");
        assertThat(grimlock.get("difficulty").asString()).isEqualTo("easy");
        assertThat(grimlock.get("shape").asString()).isEqualTo("single");
        assertThat(grimlock.get("xp").asInt()).isEqualTo(50);
        assertThat(grimlock.get("budget").asInt()).isEqualTo(75);
        assertThat(grimlock.get("partySize").asInt()).isEqualTo(1);
        assertThat(grimlock.get("enemies")).hasSize(1);
        assertThat(grimlock.get("enemies").get(0).get("monsterSlug").asString()).isEqualTo("grimlock");
        assertThat(grimlock.get("enemies").get(0).get("count").asInt()).isEqualTo(1);
    }

    /** A party scenario is sized by the party's budget, so it is listed for one party size: four unless another is asked. */
    @Test
    void partyScenariosAreListedForThePartySizeAsked() throws Exception {
        JsonNode pack = fetch("/api/v1/content/scenarios?level=3").get(13);
        assertThat(pack.get("id").asString()).isEqualTo("party-l3-pack-moderate");
        assertThat(pack.get("kind").asString()).isEqualTo("party");
        assertThat(pack.get("mapId").asString()).isEqualTo("party-field");
        assertThat(pack.get("difficulty").asString()).isEqualTo("moderate");
        assertThat(pack.get("shape").asString()).isEqualTo("pack");
        assertThat(pack.get("partySize").asInt()).isEqualTo(4);
        assertThat(pack.get("budget").asInt()).isEqualTo(4 * 225);
        assertThat(pack.get("xp").asInt()).isEqualTo(800);
        assertThat(pack.get("enemies").get(0).get("monsterSlug").asString()).isEqualTo("brown-bear");
        assertThat(pack.get("enemies").get(0).get("count").asInt()).isEqualTo(4);
        assertThat(pack.get("enemies").get(0).has("perMember")).isFalse();

        JsonNode forSix = fetch("/api/v1/content/scenarios?level=3&partySize=6");
        assertThat(forSix).hasSize(13 + 6);
        assertThat(forSix.get(13).get("id").asString()).isEqualTo("party-l3-pack-moderate");
        assertThat(forSix.get(13).get("budget").asInt()).isEqualTo(6 * 225);
        assertThat(forSix.get(13).get("enemies").get(0).get("count").asInt()).isEqualTo(6);
        // The solo scenarios do not depend on it, and a party of one has fewer party scenarios than the others.
        assertThat(forSix.get(0)).isEqualTo(fetch("/api/v1/content/scenarios?level=3").get(0));
        assertThat(fetch("/api/v1/content/scenarios?level=3&partySize=1")).hasSize(13 + 4);
        // The leader of a mixed encounter comes first: at level 11, for six, an adult white dragon and eight trolls.
        JsonNode mixed = null;
        for (JsonNode s : fetch("/api/v1/content/scenarios?level=11&partySize=6")) {
            if (s.get("id").asString().equals("party-l11-mixed-high")) {
                mixed = s;
            }
        }
        assertThat(mixed.get("enemies").get(0).get("monsterSlug").asString()).isEqualTo("adult-white-dragon");
        assertThat(mixed.get("enemies").get(0).get("count").asInt()).isEqualTo(1);
        assertThat(mixed.get("enemies").get(1).get("count").asInt()).isEqualTo(8);
    }

    @Test
    void monstersPageBySlug() throws Exception {
        JsonNode first = fetch("/api/v1/content/monsters?limit=5");
        assertThat(first.get("items")).hasSize(5);
        assertThat(first.get("nextCursor").asString()).isEqualTo(first.get("items").get(4).get("slug").asString());
        JsonNode second = fetch("/api/v1/content/monsters?limit=5&cursor=" + first.get("nextCursor").asString());
        assertThat(second.get("items").get(0).get("slug").asString()).isGreaterThan(first.get("nextCursor").asString());

        JsonNode wolves = fetch("/api/v1/content/monsters?q=WOLF");
        assertThat(wolves.get("nextCursor").isNull()).isTrue();
        for (JsonNode m : wolves.get("items")) {
            assertThat(m.get("slug").asString() + m.get("name").asString().toLowerCase()).contains("wolf");
        }
        JsonNode dragons = fetch("/api/v1/content/monsters?q=red-dragon&minCr=10&maxCr=17&limit=400");
        assertThat(dragons.get("items")).isNotEmpty();
        dragons.get("items").forEach(m -> assertThat(m.get("cr").asDouble()).isBetween(10.0, 17.0));
        JsonNode all = fetch("/api/v1/content/monsters?limit=400");
        assertThat(all.get("items")).hasSize(342);
        long withAttack = 0;
        for (JsonNode m : all.get("items")) {
            if (m.get("hasAttack").asBoolean()) {
                withAttack++;
            }
        }
        assertThat(withAttack).isEqualTo(338); // 342 compiled, 338 with a usable attack
    }

    @Test
    void monstersSayHowMuchOfTheirStatBlockIsPlayed() throws Exception {
        JsonNode troll = fetch("/api/v1/content/monsters?q=troll").get("items").get(0);
        assertThat(troll.get("creatureType").asString()).isEqualTo("giant");
        assertThat(troll.get("attacksPerTurn").asInt()).isEqualTo(3);
        assertThat(troll.get("fidelity").get("tier").asString()).isEqualTo("partial");
        List<String> gaps = new ArrayList<>();
        troll.get("fidelity").get("gaps").forEach(g -> gaps.add(g.get("section").asString() + ": " + g.get("name").asString()));
        assertThat(gaps).containsExactly("trait: Loathsome Limbs");

        JsonNode scout = fetch("/api/v1/content/monsters?q=scout").get("items").get(0);
        assertThat(scout.get("fidelity").get("tier").asString()).isEqualTo("full");
        assertThat(scout.get("fidelity").get("gaps")).isEmpty();

        // The young red dragon follows its stat block: no legendary actions, and with its breath weapon played
        // nothing of it is missing.
        JsonNode young = fetch("/api/v1/content/monsters?q=young-red-dragon").get("items").get(0);
        assertThat(young.get("legendaryActions").asInt()).isZero();
        assertThat(young.get("fidelity").get("tier").asString()).isEqualTo("full");
        assertThat(young.get("fidelity").get("gaps")).isEmpty();
        JsonNode adult = fetch("/api/v1/content/monsters?q=adult-red-dragon").get("items").get(0);
        assertThat(adult.get("legendaryActions").asInt()).isEqualTo(3);

        // What is not read of a played save action is a gap of its own section.
        List<String> wightGaps = new ArrayList<>();
        fetch("/api/v1/content/monsters?q=wight").get("items").get(0).get("fidelity").get("gaps")
                .forEach(g -> wightGaps.add(g.get("section").asString() + ": " + g.get("name").asString()));
        assertThat(wightGaps).contains("on-fail: Life Drain").doesNotContain("action: Life Drain");

        JsonNode seahorse = fetch("/api/v1/content/monsters?q=seahorse&maxCr=0").get("items").get(0);
        assertThat(seahorse.get("hasAttack").asBoolean()).isFalse();
        assertThat(seahorse.get("attacksPerTurn").asInt()).isZero();
    }

    @Test
    void weaponsCarryTheirDamageAndProperties() throws Exception {
        JsonNode weapons = fetch("/api/v1/content/weapons?level=3");
        assertThat(weapons).hasSize(8);
        JsonNode longsword = null;
        for (JsonNode w : weapons) {
            if (w.get("name").asString().equals("Longsword")) {
                longsword = w;
            }
        }
        assertThat(longsword.get("damage").asString()).isEqualTo("1d8");
        assertThat(longsword.get("versatileDamage").asString()).isEqualTo("1d10");
        assertThat(longsword.get("damageType").asString()).isEqualTo("slashing");
        assertThat(longsword.get("category").asString()).isEqualTo("martial");
        assertThat(longsword.get("range").asString()).isEqualTo("melee");
        assertThat(longsword.get("properties")).extracting(JsonNode::asString).contains("versatile");
    }

    @Test
    void armorsListLightToHeavy() throws Exception {
        JsonNode armors = fetch("/api/v1/content/armors?level=3");
        assertThat(armors).hasSize(8);
        assertThat(armors.get(2).get("name").asString()).isEqualTo("Scale Mail");
        assertThat(armors.get(2).get("baseAc").asInt()).isEqualTo(14);
        assertThat(armors.get(2).get("category").asString()).isEqualTo("medium");
        assertThat(armors.get(4).get("name").asString()).isEqualTo("Half-Plate Armor");
        assertThat(armors.get(4).get("baseAc").asInt()).isEqualTo(15);
        assertThat(armors.get(4).get("category").asString()).isEqualTo("medium");
        assertThat(armors.get(5).get("name").asString()).isEqualTo("Chain Mail");
        assertThat(armors.get(5).get("baseAc").asInt()).isEqualTo(16);
        assertThat(armors.get(5).get("category").asString()).isEqualTo("heavy");
        assertThat(armors.get(6).get("name").asString()).isEqualTo("Splint Armor");
        assertThat(armors.get(6).get("baseAc").asInt()).isEqualTo(17);
        assertThat(armors.get(7).get("name").asString()).isEqualTo("Plate Armor");
        assertThat(armors.get(7).get("baseAc").asInt()).isEqualTo(18);
        assertThat(armors.get(7).get("category").asString()).isEqualTo("heavy");
    }

    @Test
    void mapsReportTheirCapacities() throws Exception {
        JsonNode maps = fetch("/api/v1/content/maps");
        assertThat(maps).hasSize(3);
        JsonNode party = maps.get(2);
        assertThat(party.get("id").asString()).isEqualTo("party-field");
        assertThat(party.get("width").asInt()).isEqualTo(22);
        assertThat(party.get("partyCapacity").asInt()).isEqualTo(6);
        assertThat(party.get("enemyCapacity").asInt()).isEqualTo(30);
        assertThat(maps.get(0).get("partyCapacity").asInt()).isEqualTo(1);
        assertThat(maps.get(0).get("enemyCapacity").asInt()).isEqualTo(6);
    }

    @Test
    void partyTemplatesListTheirRoles() throws Exception {
        JsonNode templates = fetch("/api/v1/content/party-templates");
        assertThat(templates).hasSize(3);
        assertThat(templates.get(0).get("id").asString()).isEqualTo("R6");
        assertThat(templates.get(0).get("roles")).hasSize(6);
        assertThat(templates.get(0).get("flex").asString()).isEqualTo("burst");
        assertThat(templates.get(2).get("weight").asInt()).isEqualTo(1);
    }

    @Test
    void theListOfFeatsSaysWhichFitAClassAndWhatEachNeeds() throws Exception {
        JsonNode list = fetch("/api/v1/content/feats?class=fighter&level=5");

        assertThat(list.get("class").asString()).isEqualTo("fighter");
        assertThat(list.get("level").asInt()).isEqualTo(5);
        assertThat(list.get("slots")).isEqualTo(mapper.readTree("[4]"));
        assertThat(list.get("backgrounds")).hasSize(4);
        assertThat(one(list.get("backgrounds"), "criminal")).isEqualTo(mapper.readTree("""
                {"slug":"criminal","name":"Criminal","abilities":["dex","con","int"],"feat":"alert"}"""));
        JsonNode grappler = one(list.get("feats"), "grappler");
        assertThat(grappler.get("fits").asBoolean()).isTrue();
        assertThat(grappler.get("needs").asString()).isEqualTo("Strength or Dexterity 13");
        assertThat(grappler.get("raise")).isEqualTo(mapper.readTree("{\"points\":1,\"of\":[\"str\",\"dex\"],\"most\":20}"));
        assertThat(one(list.get("feats"), "alert").has("raise")).isFalse();
        assertThat(one(list.get("feats"), "alert").has("needs")).isFalse();
    }

    /** Spell Recall needs Spellcasting, which the Pact Magic of a warlock is not. */
    @Test
    void aFeatThatDoesNotFitSaysWhatItNeeds() throws Exception {
        JsonNode list = fetch("/api/v1/content/feats?class=warlock&level=19");

        JsonNode recall = one(list.get("feats"), "boon-of-spell-recall");
        assertThat(recall.get("fits").asBoolean()).isFalse();
        assertThat(recall.get("needs").asString()).isEqualTo("the Spellcasting feature");
        assertThat(one(list.get("feats"), "archery").get("needs").asString()).isEqualTo("the Fighting Style feature");
        assertThat(list.get("slots")).isEqualTo(mapper.readTree("[4,8,12,16,19]"));
    }

    @Test
    void theListOfFeatsNeedsAKnownClassAndALevelOfAHero() throws Exception {
        for (String query : new String[] {"level=3", "class=wizard", "class=artificer&level=3", "class=wizard&level=21"}) {
            mvc.perform(get("/api/v1/content/feats?" + query)).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("invalid-request"));
        }
    }

    @Test
    void theListOfItemsHoldsEveryItemWithWhatAHeroOfTheClassGetsOfIt() throws Exception {
        JsonNode list = fetch("/api/v1/content/items?class=fighter&level=5");

        assertThat(list.get("class").asString()).isEqualTo("fighter");
        assertThat(list.get("level").asInt()).isEqualTo(5);
        assertThat(list.get("attunement").asInt()).isEqualTo(3);
        assertThat(list.get("items")).hasSize(258);
        JsonNode weapon = one(list.get("items"), "weapon");
        assertThat(weapon.get("choices")).isEqualTo(mapper.readTree("{\"on\":[\"main\",\"second\"]}"));
        assertThat(weapon.get("kinds").valueStream().map(kind -> kind.get("slug").asString()))
                .containsExactly("weapon-1", "weapon-2", "weapon-3");
        assertThat(weapon.get("place").asString()).isEqualTo("weapon");
        assertThat(one(list.get("items"), "elven-chain").get("choices"))
                .isEqualTo(mapper.readTree("{\"base\":[\"Chain Shirt\",\"Chain Mail\"]}"));
        assertThat(one(list.get("items"), "cloak-of-protection").propertyNames()).containsExactlyInAnyOrder(
                "slug", "name", "type", "rarity", "attunement", "place", "fits", "grade", "text");
        JsonNode avenger = one(list.get("items"), "holy-avenger");
        assertThat(avenger.get("fits").asBoolean()).isFalse();
        assertThat(avenger.get("needs").asString()).isEqualTo("only a Paladin can attune to a Holy Avenger");
        assertThat(avenger.has("choices")).isFalse();
    }

    /** What can be had and is played comes first, then what is not played, what does nothing, and what cannot be had. */
    @Test
    void theListOfItemsIsInTheOrderOfWhatItIsWorthToAPersonAndThenByName() throws Exception {
        JsonNode items = fetch("/api/v1/content/items?class=fighter&level=5").get("items");

        List<String> ranks = items.valueStream()
                .map(item -> !item.get("fits").asBoolean() ? "4" : switch (item.get("grade").asString()) {
                    case "full", "partial" -> "1";
                    case "not-played" -> "2";
                    default -> "3";
                })
                .toList();
        assertThat(ranks).isSorted().contains("1", "2", "3", "4");
        assertThat(items.valueStream()
                        .filter(item -> item.get("fits").asBoolean() && "not-played".equals(item.get("grade").asString()))
                        .map(item -> item.get("name").asString()))
                .isNotEmpty()
                .isSorted();
    }

    @Test
    void theListOfItemsFollowsTheClassAndTheLevel() throws Exception {
        JsonNode wizard = fetch("/api/v1/content/items?class=wizard&level=1");
        JsonNode rogue = fetch("/api/v1/content/items?class=rogue&level=13");

        assertThat(one(wizard.get("items"), "shield").get("fits").asBoolean()).isFalse();
        assertThat(one(wizard.get("items"), "shield").has("choices")).isFalse();
        assertThat(one(wizard.get("items"), "weapon").get("choices"))
                .isEqualTo(mapper.readTree("{\"on\":[\"main\"]}"));
        assertThat(one(wizard.get("items"), "wand-of-the-war-mage").get("fits").asBoolean()).isTrue();
        assertThat(rogue.get("attunement").asInt()).isEqualTo(4);
    }

    /** A fighter is built with a Greatsword and a paladin with a sword and a shield. */
    @ParameterizedTest
    @CsvSource({"fighter, true", "barbarian, true", "ranger, true", "paladin, false"})
    void theListOfItemsSaysWhereAShieldNeedsAnotherWeapon(String classSlug, boolean needs) throws Exception {
        JsonNode shield = one(fetch("/api/v1/content/items?class=" + classSlug + "&level=5").get("items"), "shield");

        assertThat(shield.get("text").asString().contains("with a weapon that leaves a hand free")).isEqualTo(needs);
        assertThat(shield.get("kinds").get(0).get("text").asString().contains("with a weapon that leaves a hand free"))
                .isEqualTo(needs);
    }

    @Test
    void theListOfItemsIsSearchedByNameAndSlugWhateverTheCase() throws Exception {
        assertThat(fetch("/api/v1/content/items?class=fighter&level=5&q=LUCKSTONE").get("items").valueStream()
                        .map(item -> item.get("slug").asString()))
                .containsExactly("stone-of-good-luck");
        assertThat(fetch("/api/v1/content/items?class=fighter&level=5&q=cloak-of").get("items").valueStream()
                        .map(item -> item.get("slug").asString()))
                .contains("cloak-of-protection")
                .allSatisfy(slug -> assertThat(slug).contains("cloak-of"));
        assertThat(fetch("/api/v1/content/items?class=fighter&level=5&q=nothing-is-called-so").get("items")).isEmpty();
    }

    @Test
    void theListOfItemsNeedsAKnownClassAndALevelOfAHero() throws Exception {
        for (String query : new String[] {"level=3", "class=wizard", "class=artificer&level=3", "class=wizard&level=21"}) {
            mvc.perform(get("/api/v1/content/items?" + query)).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("invalid-request"));
        }
    }

    private static JsonNode one(JsonNode array, String slug) {
        List<JsonNode> found = new ArrayList<>();
        array.forEach(item -> {
            if (slug.equals(item.get("slug").asString())) {
                found.add(item);
            }
        });
        assertThat(found).hasSize(1);
        return found.get(0);
    }

    @Test
    void invalidParametersAre400() throws Exception {
        mvc.perform(get("/api/v1/content/classes?level=4")).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("invalid-request"));
        mvc.perform(get("/api/v1/content/classes")).andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/content/classes?level=abc")).andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/content/monsters?limit=0")).andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/content/monsters?limit=401")).andExpect(status().isBadRequest());
    }

    /** A party size outside 1 to 6 has one answer, the one a bad level has: 400 with the field named. */
    @Test
    void aPartySizeOutsideOneToSixIs400() throws Exception {
        for (String size : new String[] {"0", "7", "-1", "x"}) {
            mvc.perform(get("/api/v1/content/scenarios?level=3&partySize=" + size)).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("invalid-request"))
                    .andExpect(content().string(org.hamcrest.Matchers.containsString("partySize")));
        }
        for (String size : new String[] {"1", "6"}) {
            mvc.perform(get("/api/v1/content/scenarios?level=3&partySize=" + size)).andExpect(status().isOk());
        }
    }
}
