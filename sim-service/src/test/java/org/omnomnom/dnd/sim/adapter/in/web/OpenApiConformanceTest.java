package org.omnomnom.dnd.sim.adapter.in.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import org.junit.jupiter.api.Test;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.testsupport.OpenApiSchema;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Checks real responses against {@code docs/api/openapi.yaml}, the contract the service was designed from: every
 * required property present, no property the schema does not declare, values of the declared type, enum, bounds and
 * discriminated variant. A small JSON Schema interpreter covers the subset the contract uses.
 */
@SpringBootTest
@AutoConfigureMockMvc
class OpenApiConformanceTest {

    @Autowired
    MockMvc mvc;

    @Autowired
    ObjectMapper mapper;

    // ---- helpers ----------------------------------------------------------------------------------

    private JsonNode call(org.springframework.test.web.servlet.RequestBuilder request, int expectedStatus) throws Exception {
        var res = mvc.perform(request).andReturn().getResponse();
        assertThat(res.getStatus()).as(res.getContentAsString()).isEqualTo(expectedStatus);
        return mapper.readTree(res.getContentAsString());
    }

    private JsonNode send(String path, String body, int status) throws Exception {
        return call(post(path).contentType(MediaType.APPLICATION_JSON).content(body), status);
    }

    private static void conforms(JsonNode body, String schema) {
        OpenApiSchema.assertConforms(body, schema);
    }

    private static void conformsEach(JsonNode array, String schema) {
        assertThat(array.isArray() && array.size() > 0).isTrue();
        array.forEach(item -> conforms(item, schema));
    }

    // ---- the checks -------------------------------------------------------------------------------

    @Test
    void noDescriptionInTheContractIsCutShortByAnUnquotedComma() {
        assertThat(OpenApiSchema.keysWithoutValues())
                .as("keys of docs/api/openapi.yaml with no value: quote the description they were cut from")
                .isEmpty();
    }

    @Test
    void theInterpreterCatchesViolations() throws Exception {
        List<String> errors = new ArrayList<>();
        OpenApiSchema.check(mapper.readTree("{\"point\":1,\"lo\":0,\"hi\":2,\"extra\":true}"), Map.of("$ref", "#/components/schemas/Interval"), "i", errors);
        assertThat(errors).anyMatch(e -> e.contains("extra"));
        errors.clear();
        OpenApiSchema.check(mapper.readTree("{\"point\":1,\"lo\":0}"), Map.of("$ref", "#/components/schemas/Interval"), "i", errors);
        assertThat(errors).anyMatch(e -> e.contains("missing required property hi"));
        errors.clear();
        OpenApiSchema.check(mapper.readTree("{\"kind\":\"nonsense\"}"), Map.of("$ref", "#/components/schemas/CombatEvent"), "e", errors);
        assertThat(errors).anyMatch(e -> e.contains("unknown discriminator"));
        errors.clear();
        OpenApiSchema.check(mapper.readTree("{\"kind\":\"attack\",\"attacker\":\"a\",\"target\":\"b\",\"weapon\":\"w\",\"d20\":25,\"hit\":true,\"crit\":false,\"damage\":3}"),
                Map.of("$ref", "#/components/schemas/CombatEvent"), "e", errors);
        assertThat(errors).anyMatch(e -> e.contains("above 20"));
    }

    @Test
    void encounterResponses() throws Exception {
        JsonNode solo = send("/api/v1/simulate/encounter", SimulateApiTest.SOLO.formatted(3, true), 200);
        conforms(solo, "EncounterResponse");
        // Every event kind the engine emitted in this log is valid against its variant (checked inside EncounterResponse).
        JsonNode party = send("/api/v1/simulate/encounter", """
                {"level":11,"party":[{"type":"build","genome":{"classSlug":"druid"}},{"type":"filler","role":"tank"},{"type":"filler","role":"healer"},
                 {"type":"filler","role":"controller"}],"scenarioId":"party-l11-mixed-high","runs":2,"seed":3,"includeLog":true}""", 200);
        conforms(party, "EncounterResponse");
        Set<String> kinds = new TreeSet<>();
        party.get("log").get("events").forEach(e -> kinds.add(e.get("kind").asString()));
        assertThat(kinds).contains("initiative", "round", "turn", "attack", "end");
    }

    /** Heroes of both kinds, with and without a subclass, spells, a fighting style and something not played, and a filler. */
    @Test
    void aPartyOfHeroesConforms() throws Exception {
        JsonNode answer = send("/api/v1/simulate/encounter", """
                {"party":[{"type":"build","level":5,"role":"tank","genome":{"classSlug":"fighter"}},
                 {"type":"build","level":5,"genome":{"classSlug":"ranger"}},
                 {"type":"build","level":2,"genome":{"classSlug":"wizard"}},
                 {"type":"build","level":9,"abilityScores":{"str":22,"dex":10,"con":14,"int":8,"wis":10,"cha":8},
                  "genome":{"classSlug":"monk"}},
                 {"type":"filler","level":6,"role":"healer"}],
                 "enemies":[{"monsterSlug":"troll","count":1}],"seed":3}""", 200);

        conforms(answer, "EncounterResponse");
        JsonNode members = answer.get("members");
        assertThat(members.get(0).get("hero").get("notes").size()).isPositive();
        assertThat(members.get(1).get("hero").get("fidelity").get("entries").size()).isPositive();
        assertThat(members.get(2).get("hero").get("spells").size()).isPositive();
        assertThat(members.get(3).get("hero").get("fightingStyle").isNull()).isTrue();
        // The interpreter does look into a hero.
        ObjectNode changed = (ObjectNode) members.get(0).get("hero").deepCopy();
        changed.put("effects", "elf");
        assertThat(OpenApiSchema.violations(changed, "HeroView")).containsExactly("HeroView.effects: property is not declared in the schema");
    }

    @Test
    void everyEventKindIsExercisedAndConforms() throws Exception {
        // Casters, a healer, a ranger and bosses between them produce all 23 kinds in fights through the service;
        // collect across a few fights. The two kinds that come from a save action take a monster that has one: the
        // young red dragon with its two winter wolves breathes fire on its own turn (ability, paid with its action) and
        // then rolls to get the breath back (recharge); the nalfeshnee uses its Horror Nimbus as a bonus action; the
        // lich spends its legendary actions on Disrupt Life.
        // (The young dragon has no legendary actions in its stat block; the adult one does, and attacks with them.)
        // The fight of a wizard and a monk against trolls is there for the control: Hypnotic Pattern and Stunning Strike
        // each cost a troll its turn. The fight after it is there for the opportunity attack: three heroes among eight
        // goblins, one of them a barbarian with the Hit Points to walk out of a goblin's reach, with the first seed for
        // which one of the goblins' strikes at a hero walking away lands (seed 1). The next is there for the Dash: two
        // heroes and four zombies, which are slow, so that a Dash towards them ends where none can walk up and strike
        // (seed 1, the first; four Dashes). The one after it is there for an ability that forces no
        // save: a rogue takes aim. The last is there for the heal, which hangs on nobody's choice: a troll that a barbarian
        // has wounded regenerates at the start of its turn (so it does with each of the seeds 1 to 100).
        Set<String> seen = new TreeSet<>();
        Set<String> costs = new TreeSet<>();
        Set<String> abilities = new TreeSet<>();
        Set<Boolean> recharged = new TreeSet<>();
        int opportunityAttacksThatHit = 0;
        int dashes = 0;
        int deathSavesFailedByDamage = 0;
        int longestPath = 0;
        List<String> bodies = new ArrayList<>(List.of(
            """
            {"level":11,"party":[{"type":"build","genome":{"classSlug":"paladin"}},{"type":"filler","role":"healer"},{"type":"filler","role":"buffer"},
             {"type":"filler","role":"controller"},{"type":"filler","role":"sustained-dps"}],
             "enemies":[{"monsterSlug":"young-red-dragon","count":1},{"monsterSlug":"winter-wolf","count":2}],"runs":4,"seed":5,"includeLog":true,"logRun":1}""",
            """
            {"level":5,"party":[{"type":"build","genome":{"classSlug":"ranger"}},{"type":"filler","role":"healer"},{"type":"filler","role":"buffer"},
             {"type":"filler","role":"controller"}],"enemies":[{"monsterSlug":"goblin-warrior","count":20}],"runs":3,"seed":8,"includeLog":true}""",
            """
            {"level":3,"party":[{"type":"build","genome":{"classSlug":"warlock"}}],"enemies":[{"monsterSlug":"goblin-warrior","count":3}],"runs":1,"seed":4,"includeLog":true}""",
            """
            {"level":11,"party":[{"type":"build","genome":{"classSlug":"fighter"}},{"type":"filler","role":"healer"},{"type":"filler","role":"sustained-dps"}],
             "enemies":[{"monsterSlug":"adult-red-dragon","count":1}],"runs":1,"seed":5,"includeLog":true}""",
            """
            {"level":17,"party":[{"type":"build","genome":{"classSlug":"fighter"}},{"type":"filler","role":"healer"},{"type":"filler","role":"sustained-dps"}],
             "enemies":[{"monsterSlug":"lich","count":1}],"runs":1,"seed":5,"includeLog":true}""",
            """
            {"level":11,"party":[{"type":"build","genome":{"classSlug":"fighter"}}],"enemies":[{"monsterSlug":"nalfeshnee","count":1}],"runs":1,"seed":5,"includeLog":true}""",
            """
            {"level":11,"party":[{"type":"build","genome":{"classSlug":"wizard"}},{"type":"build","genome":{"classSlug":"monk"}}],
             "enemies":[{"monsterSlug":"troll","count":2}],"runs":1,"seed":3,"includeLog":true}""",
            """
            {"level":5,"party":[{"type":"build","genome":{"classSlug":"barbarian"}},{"type":"filler","role":"tank"},{"type":"filler","role":"sustained-dps"}],
             "enemies":[{"monsterSlug":"goblin-warrior","count":8}],"runs":1,"seed":1,"includeLog":true}""",
            """
            {"level":5,"party":[{"type":"build","genome":{"classSlug":"fighter"}},{"type":"filler","role":"tank"}],
             "enemies":[{"monsterSlug":"zombie","count":4}],"runs":1,"seed":1,"includeLog":true}""",
            """
            {"level":3,"party":[{"type":"build","genome":{"classSlug":"rogue"}}],"enemies":[{"monsterSlug":"zombie","count":1}],"runs":1,"seed":1,"includeLog":true}""",
            """
            {"level":5,"party":[{"type":"build","genome":{"classSlug":"barbarian"}}],"enemies":[{"monsterSlug":"troll","count":1}],"runs":1,"seed":1,"includeLog":true}"""));
        // What happens at a death, a riposte, a Legendary Resistance, an area over the fallen and a strike at somebody who walks
        // away are in some of these fights.
        for (int seed = 1; seed <= 20; seed++) {
            bodies.add("""
                    {"level":3,"party":[{"type":"build","genome":{"classSlug":"fighter"}},{"type":"filler","role":"tank"},{"type":"filler","role":"controller"}],
                     "enemies":[{"monsterSlug":"pirate-captain","count":1},{"monsterSlug":"magma-mephit","count":4}],"runs":1,"seed":%d,"includeLog":true}"""
                    .formatted(seed));
            bodies.add("""
                    {"level":11,"party":[{"type":"build","genome":{"classSlug":"monk"}},{"type":"filler","role":"controller"}],
                     "enemies":[{"monsterSlug":"adult-white-dragon","count":1}],"runs":1,"seed":%d,"includeLog":true}"""
                    .formatted(seed));
            bodies.add("""
                    {"level":5,"party":[{"type":"build","genome":{"classSlug":"fighter"}},{"type":"filler","role":"tank"},{"type":"filler","role":"sustained-dps"}],
                     "enemies":[{"monsterSlug":"ogre","count":3}],"runs":1,"seed":%d,"includeLog":true}"""
                    .formatted(seed));
        }
        for (String b : bodies) {
            JsonNode r = send("/api/v1/simulate/encounter", b, 200);
            conforms(r, "EncounterResponse");
            for (JsonNode e : r.get("log").get("events")) {
                String kind = e.get("kind").asString();
                seen.add(kind);
                if (kind.equals("ability")) {
                    costs.add(e.get("cost").asString());
                    abilities.add(e.get("ability").asString());
                } else if (kind.equals("recharge")) {
                    recharged.add(e.get("recharged").asBoolean());
                } else if (kind.equals("move")) {
                    JsonNode path = e.get("path");
                    assertThat(path.get(0)).isEqualTo(e.get("from"));
                    assertThat(path.get(path.size() - 1)).isEqualTo(e.get("to"));
                    longestPath = Math.max(longestPath, path.size());
                } else if (kind.equals("opportunity") && e.get("hit").asBoolean()) {
                    opportunityAttacksThatHit++;
                } else if (kind.equals("dash")) {
                    dashes++;
                } else if (kind.equals("deathSave") && e.has("cause")) {
                    assertThat(e.get("cause").asString()).isEqualTo("damage");
                    assertThat(e.get("d20").asInt()).isZero();
                    deathSavesFailedByDamage++;
                }
            }
        }
        assertThat(seen).containsExactly(
                "ability", "attack", "buffApplied", "buffBoost", "caughtFriends", "concentrationBroken", "condition", "controlDenied", "dash", "death", "deathSave",
                "down", "end", "heal", "initiative", "legendary", "marked", "move", "opportunity", "recharge", "round", "spell", "turn");
        // An ability paid for in each of the ways there are, and a Recharge roll that came up short and one that did not.
        assertThat(costs).containsExactly("action", "bonus-action", "legendary", "none", "reaction");
        assertThat(abilities).contains("Death Burst", "Legendary Resistance", "Riposte", "Steady Aim");
        assertThat(recharged).containsExactly(false, true);
        // Every move carries the cells it walked, from its first to its last; some walk several cells. And an
        // opportunity attack is made while the mover is still in reach, so some of them hit.
        assertThat(longestPath).isGreaterThan(2);
        assertThat(opportunityAttacksThatHit).isPositive();
        assertThat(dashes).isGreaterThan(1);
        // In these fights a creature at 0 Hit Points was caught in an area, and failed a death save by its damage.
        assertThat(deathSavesFailedByDamage).isPositive();
    }

    /** The schema of a move is not so loose that a move without the cells it walked passes, or with one cell only. */
    @Test
    void theMoveSchemaAsksForThePathWalked() throws Exception {
        String start = "{\"kind\":\"move\",\"id\":\"g\",\"from\":{\"x\":1,\"y\":1},\"to\":{\"x\":2,\"y\":1},\"costFt\":5";
        assertThat(OpenApiSchema.violations(mapper.readTree(start + ",\"path\":[{\"x\":1,\"y\":1},{\"x\":2,\"y\":1}]}"), "CombatEvent"))
                .isEmpty();
        assertThat(OpenApiSchema.violations(mapper.readTree(start + "}"), "CombatEvent"))
                .anyMatch(e -> e.contains("missing required property path"));
        assertThat(OpenApiSchema.violations(mapper.readTree(start + ",\"path\":[{\"x\":1,\"y\":1}]}"), "CombatEvent"))
                .isNotEmpty();
        assertThat(OpenApiSchema.violations(mapper.readTree(start + ",\"path\":[{\"x\":1,\"y\":1},{\"x\":2}]}"), "CombatEvent"))
                .isNotEmpty();
    }

    /**
     * A Dash as the service's own mapper writes it is what the contract says, and the contract's schema for it is not
     * so loose that a Dash by nobody, or one that carries something else, passes.
     */
    @Test
    void aDashIsWrittenAsTheContractSaysAndItsSchemaRejectsAnythingElse() throws Exception {
        JsonNode written = mapper.readTree(mapper.writerFor(CombatEvent.class).writeValueAsString(new CombatEvent.Dash("goblin")));

        assertThat(written).isEqualTo(mapper.readTree("{\"kind\":\"dash\",\"id\":\"goblin\"}"));
        assertThat(OpenApiSchema.violations(written, "CombatEvent")).isEmpty();
        JsonNode forABonusAction = mapper.readTree(
                mapper.writerFor(CombatEvent.class).writeValueAsString(new CombatEvent.Dash("spy", "bonus-action")));
        assertThat(forABonusAction).isEqualTo(mapper.readTree("{\"kind\":\"dash\",\"id\":\"spy\",\"cost\":\"bonus-action\"}"));
        assertThat(OpenApiSchema.violations(forABonusAction, "CombatEvent")).isEmpty();
        assertThat(OpenApiSchema.violations(mapper.readTree("{\"kind\":\"dash\",\"id\":\"spy\",\"cost\":\"reaction\"}"), "CombatEvent"))
                .anyMatch(e -> e.contains("cost"));
        assertThat(OpenApiSchema.violations(mapper.readTree("{\"kind\":\"dash\"}"), "CombatEvent"))
                .anyMatch(e -> e.contains("missing required property id"));
        assertThat(OpenApiSchema.violations(mapper.readTree("{\"kind\":\"dash\",\"id\":\"goblin\",\"feet\":30}"), "CombatEvent"))
                .anyMatch(e -> e.contains("feet"));
    }

    /**
     * A condition gained and one lost as the service's own mapper writes them are what the contract says, and the
     * contract's schema rejects one without a cause and a condition the game does not have.
     */
    @Test
    void aConditionIsWrittenAsTheContractSaysAndItsSchemaRejectsAnythingElse() throws Exception {
        var writer = mapper.writerFor(CombatEvent.class);
        JsonNode gained = mapper.readTree(writer.writeValueAsString(CombatEvent.ConditionChange.gained("hero", Condition.PRONE, "wolf", "Bite")));
        JsonNode lost = mapper.readTree(writer.writeValueAsString(
                CombatEvent.ConditionChange.lost("hero", Condition.PRONE, "wolf", CombatEvent.ConditionChange.STOOD_UP)));

        String prone = "{\"kind\":\"condition\",\"target\":\"hero\",\"condition\":\"prone\",\"source\":\"wolf\",";
        assertThat(gained).isEqualTo(mapper.readTree(prone + "\"cause\":\"Bite\",\"applied\":true}"));
        assertThat(lost).isEqualTo(mapper.readTree(prone + "\"cause\":\"stood-up\",\"applied\":false}"));
        assertThat(OpenApiSchema.violations(gained, "CombatEvent")).isEmpty();
        assertThat(OpenApiSchema.violations(lost, "CombatEvent")).isEmpty();
        assertThat(OpenApiSchema.violations(mapper.readTree(prone + "\"applied\":false}"), "CombatEvent"))
                .anyMatch(e -> e.contains("missing required property cause"));
        assertThat(OpenApiSchema.violations(
                mapper.readTree((prone + "\"cause\":\"Bite\",\"applied\":true}").replace("prone", "sleepy")), "CombatEvent"))
                .isNotEmpty();
    }

    /**
     * A death save failed because of damage as the service's own mapper writes it is what the contract says: the kind
     * a reader already knows, no roll, and the cause. A rolled one is written as it always was, with no cause at all, and
     * says what was added to the roll when something was.
     * And the schema is not so loose that another cause passes, or a roll no d20 shows.
     */
    @Test
    void aDeathSaveFailedByDamageIsWrittenAsTheContractSaysAndARolledOneIsUnchanged() throws Exception {
        var writer = mapper.writerFor(CombatEvent.class);
        JsonNode byDamage = mapper.readTree(writer.writeValueAsString(CombatEvent.DeathSave.failedByDamage("hero")));
        JsonNode rolled = mapper.readTree(writer.writeValueAsString(CombatEvent.DeathSave.rolled("hero", 7, false)));
        JsonNode helped = mapper.readTree(writer.writeValueAsString(CombatEvent.DeathSave.rolled("hero", 7, 9, true)));

        assertThat(byDamage).isEqualTo(mapper.readTree("{\"kind\":\"deathSave\",\"id\":\"hero\",\"d20\":0,\"success\":false,\"cause\":\"damage\"}"));
        assertThat(rolled).isEqualTo(mapper.readTree("{\"kind\":\"deathSave\",\"id\":\"hero\",\"d20\":7,\"success\":false}"));
        assertThat(helped).isEqualTo(mapper.readTree("{\"kind\":\"deathSave\",\"id\":\"hero\",\"d20\":7,\"success\":true,\"bonus\":9}"));
        assertThat(OpenApiSchema.violations(byDamage, "CombatEvent")).isEmpty();
        assertThat(OpenApiSchema.violations(rolled, "CombatEvent")).isEmpty();
        assertThat(OpenApiSchema.violations(helped, "CombatEvent")).isEmpty();
        assertThat(OpenApiSchema.violations(mapper.readTree(
                "{\"kind\":\"deathSave\",\"id\":\"hero\",\"d20\":0,\"success\":false,\"cause\":\"poison\"}"), "CombatEvent"))
                .anyMatch(e -> e.contains("poison"));
        assertThat(OpenApiSchema.violations(mapper.readTree(
                "{\"kind\":\"deathSave\",\"id\":\"hero\",\"d20\":21,\"success\":true}"), "CombatEvent"))
                .anyMatch(e -> e.contains("above 20"));
        assertThat(OpenApiSchema.violations(mapper.readTree("{\"kind\":\"deathSave\",\"id\":\"hero\",\"success\":false,\"cause\":\"damage\"}"), "CombatEvent"))
                .anyMatch(e -> e.contains("missing required property d20"));
    }

    /** Damage in full and the Hit Points it took, as the service's own mapper writes them, and never the one without the other. */
    @Test
    void anEventWithDamageSaysWhatItTookAsTheContractSays() throws Exception {
        var writer = mapper.writerFor(CombatEvent.class);
        List<CombatEvent> events = List.of(
                new CombatEvent.Attack("a", "b", "Maul", 15, true, false, 30, 4),
                new CombatEvent.Opportunity("a", "b", true, 30, 4),
                new CombatEvent.SpellCast("a", "Fireball", 3, 2, 30, 4, 0),
                new CombatEvent.AbilityUse("a", "Fire Breath", "action", 1, 30, 4),
                new CombatEvent.CaughtFriends("a", "Fire Breath", 1, 30, 4),
                new CombatEvent.Legendary("a", "b", 30, 4));
        for (CombatEvent event : events) {
            JsonNode written = mapper.readTree(writer.writeValueAsString(event));
            assertThat(written.get("damage").asInt()).isEqualTo(30);
            assertThat(written.get("taken").asInt()).isEqualTo(4);
            assertThat(OpenApiSchema.violations(written, "CombatEvent")).isEmpty();
            ((ObjectNode) written).remove("taken");
            assertThat(OpenApiSchema.violations(written, "CombatEvent")).anyMatch(e -> e.contains("missing required property taken"));
        }
    }

    /** Friends caught in an area as the service's own mapper writes them; the schema has no such event for nobody, or by nobody. */
    @Test
    void friendsCaughtAreWrittenAsTheContractSaysAndItsSchemaRejectsAnythingElse() throws Exception {
        JsonNode written = mapper.readTree(mapper.writerFor(CombatEvent.class).writeValueAsString(new CombatEvent.CaughtFriends("mage", "Fireball", 2, 45, 31)));
        String caught = "{\"kind\":\"caughtFriends\",\"source\":\"mage\",\"what\":\"Fireball\",\"friends\":2,\"damage\":45,\"taken\":31}";

        assertThat(written).isEqualTo(mapper.readTree(caught));
        assertThat(OpenApiSchema.violations(written, "CombatEvent")).isEmpty();
        assertThat(OpenApiSchema.violations(mapper.readTree(caught.replace("\"friends\":2", "\"friends\":0")), "CombatEvent")).isNotEmpty();
        assertThat(OpenApiSchema.violations(mapper.readTree(caught.replace("\"source\":\"mage\",", "")), "CombatEvent"))
                .anyMatch(e -> e.contains("missing required property source"));
        assertThat(OpenApiSchema.violations(mapper.readTree(caught.replace("}", ",\"targets\":2}")), "CombatEvent")).anyMatch(e -> e.contains("targets"));
    }

    /**
     * A cast paid for with a legendary action as the service's own mapper writes it is what the contract says: the kind a reader
     * already knows, and what it cost. One on the caster's own turn is written as it always was, with no cost at all.
     */
    @Test
    void aLegendaryCastIsWrittenAsTheContractSaysAndAnyOtherIsUnchanged() throws Exception {
        var writer = mapper.writerFor(CombatEvent.class);
        JsonNode legendary = mapper.readTree(writer.writeValueAsString(
                new CombatEvent.SpellCast("dragon", "Fireball", 5, 3, 60, 60, 0, "legendary")));
        JsonNode own = mapper.readTree(writer.writeValueAsString(new CombatEvent.SpellCast("dragon", "Fireball", 5, 3, 60, 60, 0)));

        String cast = "{\"kind\":\"spell\",\"caster\":\"dragon\",\"spell\":\"Fireball\",\"slotLevel\":5,\"targets\":3,\"damage\":60,\"taken\":60,\"healing\":0";
        assertThat(legendary).isEqualTo(mapper.readTree(cast + ",\"cost\":\"legendary\"}"));
        assertThat(own).isEqualTo(mapper.readTree(cast + "}"));
        assertThat(OpenApiSchema.violations(legendary, "CombatEvent")).isEmpty();
        assertThat(OpenApiSchema.violations(own, "CombatEvent")).isEmpty();
        assertThat(OpenApiSchema.violations(mapper.readTree(cast + ",\"cost\":\"action\"}"), "CombatEvent"))
                .anyMatch(e -> e.contains("action"));
    }

    /**
     * The schemas of the two event kinds that come from a save action are not so loose that anything passes: a cost
     * the engine never logs, a die face a d6 does not have, a missing property.
     */
    @Test
    void theSaveActionEventSchemasRejectWhatTheEngineNeverLogs() throws Exception {
        assertThat(OpenApiSchema.violations(mapper.readTree(
                "{\"kind\":\"ability\",\"source\":\"d\",\"ability\":\"b\",\"cost\":\"free\",\"targets\":1,\"damage\":3}"), "CombatEvent"))
                .anyMatch(e -> e.contains("free"));
        assertThat(OpenApiSchema.violations(mapper.readTree(
                "{\"kind\":\"recharge\",\"id\":\"d\",\"ability\":\"b\",\"d6\":7,\"recharged\":true}"), "CombatEvent"))
                .anyMatch(e -> e.contains("above 6"));
        assertThat(OpenApiSchema.violations(mapper.readTree(
                "{\"kind\":\"recharge\",\"id\":\"d\",\"ability\":\"b\",\"d6\":3}"), "CombatEvent"))
                .anyMatch(e -> e.contains("missing required property recharged"));
    }

    @Test
    void evalAndCampaignResponses() throws Exception {
        conforms(send("/api/v1/simulate/eval", "{\"level\":3,\"genome\":{\"classSlug\":\"rogue\"},\"runs\":2,\"seed\":1}", 200), "EvalResponse");
        conforms(send("/api/v1/simulate/eval",
                "{\"level\":5,\"genome\":{\"classSlug\":\"bard\"},\"context\":\"party\",\"role\":\"buffer\",\"runs\":2,\"seed\":1}", 200), "EvalResponse");
        conforms(send("/api/v1/simulate/eval", "{\"level\":3,\"genome\":{\"classSlug\":\"cleric\"},\"role\":\"healer\",\"runs\":1}", 200), "EvalResponse");
        conforms(send("/api/v1/simulate/campaign", "{\"level\":3,\"genome\":{\"classSlug\":\"monk\"},\"days\":2,\"seed\":1}", 200), "CampaignResult");
    }

    @Test
    void contentResponses() throws Exception {
        conformsEach(call(get("/api/v1/content/classes?level=3"), 200), "ClassInfo");
        conformsEach(call(get("/api/v1/content/roles"), 200), "RoleInfo");
        for (int level : new int[] {3, 5, 11, 17}) {
            conformsEach(call(get("/api/v1/content/scenarios?level=" + level), 200), "ScenarioInfo");
            conformsEach(call(get("/api/v1/content/weapons?level=" + level), 200), "WeaponInfo");
            conformsEach(call(get("/api/v1/content/armors?level=" + level), 200), "ArmorInfo");
        }
        conformsEach(call(get("/api/v1/content/maps"), 200), "MapInfo");
        conformsEach(call(get("/api/v1/content/party-templates"), 200), "PartyTemplateInfo");
        JsonNode page = call(get("/api/v1/content/monsters?limit=400"), 200);
        conformsEach(page.get("items"), "MonsterInfo");
        assertThat(page.get("nextCursor").isNull()).isTrue();
    }

    /** A hero whose spells were chosen answers with more fields, and the catalog of spells has its own shape. */
    @Test
    void chosenSpellsAndTheSpellCatalogConform() throws Exception {
        String party = """
                {"party":[
                  {"type":"build","level":5,"genome":{"classSlug":"wizard"},
                   "spells":[{"cantrips":["fire-bolt"],"prepared":["fireball","shield","magic-missile"]}]},
                  {"type":"build","level":7,"genome":{"classSlug":"bard"},"spells":[{"magicalDiscoveries":["fireball","shield"]}]},
                  {"type":"build","level":3,"genome":{"classSlug":"cleric"},"spells":[{"prepared":[]}]}],
                 "enemies":[{"monsterSlug":"troll","count":1}],"runs":2,"seed":7}""";

        JsonNode answer = send("/api/v1/simulate/encounter", party, 200);

        conforms(answer, "EncounterResponse");
        for (int i = 0; i < 3; i++) {
            JsonNode hero = answer.get("members").get(i).get("hero");
            conforms(hero, "HeroView");
            conformsEach(hero.get("spells"), "HeroSpells");
        }
        assertThat(answer.get("members").get(1).get("hero").get("spells").get(0).has("magicalDiscoveries")).isTrue();
        for (String query : new String[] {"class=bard&level=10", "class=paladin&level=1", "class=fighter&level=20"}) {
            conforms(call(get("/api/v1/content/spells?" + query), 200), "SpellCatalog");
        }
        conforms(call(get("/api/v1/content/spells?class=wizard"), 400), "Problem");
        conforms(call(get("/api/v1/content/spells?class=artificer&level=3"), 400), "Problem");
        conforms(call(get("/api/v1/content/spells?class=wizard&level=21"), 400), "Problem");
    }

    /** A hero with a background and feats answers with more fields, and the list of feats has its own shape. */
    @Test
    void chosenFeatsAndTheFeatListConform() throws Exception {
        String party = """
                {"party":[
                  {"type":"build","level":5,"genome":{"classSlug":"fighter"},
                   "background":{"slug":"criminal","raise":["dex","dex","con"]},
                   "feats":[{"feat":"ability-score-improvement","from":"class","level":4,"choices":{"raise":["str","con"]}},
                            {"feat":"alert","from":"background","choices":{"swap":"never"}},
                            {"feat":"savage-attacker","from":"other"}]},
                  {"type":"build","level":19,"genome":{"classSlug":"wizard"},
                   "spells":[{"prepared":["shield"]}],
                   "feats":[{"feat":"boon-of-spell-recall","from":"class","level":19,"choices":{"raise":["int"]}}]},
                  {"type":"build","level":12,"genome":{"classSlug":"cleric"},"background":{"slug":"sage","raise":["con","int","wis"]},
                   "abilityScores":{"str":10,"dex":12,"con":14,"int":10,"wis":18,"cha":10}}],
                 "enemies":[{"monsterSlug":"troll","count":1}],"runs":2,"seed":7}""";

        JsonNode answer = send("/api/v1/simulate/encounter", party, 200);

        conforms(answer, "EncounterResponse");
        for (int i = 0; i < 3; i++) {
            JsonNode hero = answer.get("members").get(i).get("hero");
            conforms(hero, "HeroView");
            assertThat(hero.has("feats")).isTrue();
        }
        for (String query : new String[] {"class=fighter&level=5", "class=warlock&level=19", "class=wizard&level=1"}) {
            conforms(call(get("/api/v1/content/feats?" + query), 200), "FeatCatalog");
        }
        conforms(call(get("/api/v1/content/feats?class=wizard"), 400), "Problem");
        conforms(call(get("/api/v1/content/feats?class=artificer&level=3"), 400), "Problem");
    }

    @Test
    void chosenItemsAndTheItemListConform() throws Exception {
        String party = """
                {"party":[
                  {"type":"build","level":5,"genome":{"classSlug":"ranger"},
                   "items":[{"item":"weapon-1","choices":{"on":"second"}},{"item":"cloak-of-protection"},{"item":"dwarven-plate"}]},
                  {"type":"build","level":9,"genome":{"classSlug":"fighter","weaponName":"Longsword"},
                   "items":[{"item":"elven-chain","choices":{"base":"Chain Shirt"}},{"item":"shield-2"}]},
                  {"type":"build","level":5,"genome":{"classSlug":"wizard"},"items":[{"item":"wand-of-the-war-mage-1"}]}],
                 "enemies":[{"monsterSlug":"troll","count":1}],"runs":2,"seed":7}""";

        JsonNode answer = send("/api/v1/simulate/encounter", party, 200);

        conforms(answer, "EncounterResponse");
        for (int i = 0; i < 3; i++) {
            JsonNode hero = answer.get("members").get(i).get("hero");
            conforms(hero, "HeroView");
            assertThat(hero.has("items")).isTrue();
            assertThat(hero.has("attacks")).isTrue();
        }
        assertThat(answer.get("members").get(1).get("hero").get("notes").toString()).contains("armor-changed");
        assertThat(answer.get("members").get(0).get("hero").get("notes").toString()).contains("item-not-worn-instead");
        for (String query : new String[] {"class=fighter&level=5", "class=rogue&level=13", "class=wizard&level=1&q=wand"}) {
            conforms(call(get("/api/v1/content/items?" + query), 200), "ItemCatalog");
        }
        conforms(call(get("/api/v1/content/items?class=wizard"), 400), "Problem");
        conforms(call(get("/api/v1/content/items?class=artificer&level=3"), 400), "Problem");
    }

    @Test
    void chosenSpeciesAndTheSpeciesListConform() throws Exception {
        String party = """
                {"party":[
                  {"type":"build","level":5,"genome":{"classSlug":"fighter"},
                   "species":{"species":"goliath","option":"giant-ancestry-fires-burn"}},
                  {"type":"build","level":1,"genome":{"classSlug":"wizard"},"species":{"species":"human"},
                   "feats":[{"feat":"alert","from":"species"}]},
                  {"type":"build","level":9,"genome":{"classSlug":"rogue"},"species":{"species":"dwarf"}}],
                 "enemies":[{"monsterSlug":"troll","count":1}],"runs":2,"seed":7}""";

        JsonNode answer = send("/api/v1/simulate/encounter", party, 200);

        conforms(answer, "EncounterResponse");
        for (int i = 0; i < 3; i++) {
            JsonNode hero = answer.get("members").get(i).get("hero");
            conforms(hero, "HeroView");
            assertThat(hero.has("species")).isTrue();
        }
        for (String query : new String[] {"class=fighter&level=5", "class=wizard&level=1", "class=druid&level=3"}) {
            conforms(call(get("/api/v1/content/species?" + query), 200), "SpeciesCatalog");
        }
        conforms(call(get("/api/v1/content/species?class=wizard"), 400), "Problem");
    }

    @Test
    void namedMasteriesConform() throws Exception {
        String party = """
                {"party":[
                  {"type":"build","level":5,"genome":{"classSlug":"fighter"},"masteries":["Longsword","Warhammer"]},
                  {"type":"build","level":1,"genome":{"classSlug":"rogue"},"masteries":["Dagger"]}],
                 "enemies":[{"monsterSlug":"troll","count":1}],"runs":2,"seed":7}""";

        JsonNode answer = send("/api/v1/simulate/encounter", party, 200);

        conforms(answer, "EncounterResponse");
        for (int i = 0; i < 2; i++) {
            JsonNode hero = answer.get("members").get(i).get("hero");
            conforms(hero, "HeroView");
            conformsEach(hero.get("masteries"), "HeroMastery");
        }
    }

    @Test
    void problemResponses() throws Exception {
        conforms(send("/api/v1/simulate/encounter", "{\"level\":4}", 400), "Problem");
        conforms(send("/api/v1/simulate/encounter", "{oops", 400), "Problem");
        conforms(send("/api/v1/simulate/encounter",
                "{\"level\":3,\"party\":[{\"type\":\"filler\",\"role\":\"tank\"}],\"enemies\":[{\"monsterSlug\":\"nope\",\"count\":1}]}", 422), "Problem");
        conforms(call(get("/api/v1/content/classes?level=4"), 400), "Problem");
        conforms(send("/api/v1/simulate/encounter",
                "{\"party\":[{\"type\":\"filler\",\"role\":\"tank\",\"level\":3,\"feats\":[{\"feat\":\"alert\"}]}]}", 422), "Problem");
    }
}
