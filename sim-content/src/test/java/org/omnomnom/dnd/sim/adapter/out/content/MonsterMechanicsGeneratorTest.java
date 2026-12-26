package org.omnomnom.dnd.sim.adapter.out.content;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.omnomnom.dnd.sim.adapter.out.content.MonsterMechanicsGenerator.Damage;
import org.omnomnom.dnd.sim.adapter.out.content.MonsterMechanicsGenerator.Row;
import org.omnomnom.dnd.sim.adapter.out.content.SaveActionGrammar.Header;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * How the generator reads what an attack does beyond its damage, and how it gathers a stat block's save actions. (The
 * whole output is covered by the file test, the reading of one save action by the grammar's test.) Every row and every
 * override in this class is invented: they belong to a "test-dragon" the seeds do not have.
 */
class MonsterMechanicsGeneratorTest {

    private static final String SLUG = "test-dragon";
    private static final String FIRE_BREATH = "Fire Breath";
    private static final String BREATH_TEXT =
            "Dexterity Saving Throw: DC 17, each creature in a 30-foot Cone. Failure: 56 (16d6) Fire damage. Success: Half damage.";
    private static final Header DEX_17 = new Header("Dexterity", 17);
    private static final List<Damage> FIRE_56 = List.of(new Damage(56, "Fire"));
    private static final JsonNode NO_OVERRIDES = json("{}");

    private static JsonNode json(String singleQuoted) {
        return JsonMapper.builder().build().readTree(singleQuoted.replace('\'', '"'));
    }

    private static Row saveRow(String section, String name, Header save, String text, List<Damage> damage) {
        return new Row(section, name, null, null, save, text, damage);
    }

    /** The save actions of a stat block, with the given {@code saves} part of an overrides file. */
    private static ObjectNode saves(String slug, List<Row> rows, JsonNode overrides) {
        return MonsterMechanicsGenerator.saveActions(slug, rows, SaveOverrides.of(overrides));
    }

    private static List<Row> fireBreath() {
        return List.of(saveRow("action", FIRE_BREATH, DEX_17, BREATH_TEXT, FIRE_56));
    }

    /** What the generator writes for an attack of a tyrannosaurus with this text, with single quotes; null for no attack. */
    private static String beyondDamage(String attackText) {
        return MonsterMechanicsGenerator.beyondDamage("tyrannosaurus-rex", attackText).map(o -> o.toString().replace('"', '\'')).orElse(null);
    }

    @Test
    void anAttackThatOnlyDealsDamageDoesNothingElse() {
        assertThat(beyondDamage("Melee Attack Roll: +7, reach 5 ft. Hit: 13 (2d8 + 4) Slashing damage.")).isEqualTo("{}");
        assertThat(beyondDamage("Ranged Attack Roll: +9, range 150/600 ft. Hit: 17 (2d10 + 6) Piercing damage plus 7 (2d6) Cold damage."))
                .isEqualTo("{}");
        assertThat(beyondDamage("Melee Attack Roll: +1, reach 5 ft. Hit: 1 (1d4 \u2212 1) Piercing damage.")).isEqualTo("{}");
    }

    @Test
    void conditionsAHitImposesAreReadIntoEffects() {
        assertThat(beyondDamage("Melee Attack Roll: +10, reach 15 ft. Hit: 25 (4d8 + 7) Bludgeoning damage. "
                        + "If the target is a Huge or smaller creature, it has the Prone condition."))
                .isEqualTo("{'onHit':[{'conditions':['prone']}]}");
        assertThat(beyondDamage("Melee Attack Roll: +10, reach 10 ft. Hit: 33 (4d12 + 7) Piercing damage. "
                        + "If the target is a Large or smaller creature, it has the Grappled condition (escape DC 17). "
                        + "While Grappled, the target has the Restrained condition and can't be targeted by the tyrannosaurus's Tail."))
                .isEqualTo("{'onHit':[{'conditions':['grappled','restrained'],'escapeDc':17,'sparedFrom':'Tail'}]}");
    }

    /** The goblin's scimitar does nothing beyond damage; what a charge adds is not read. */
    @Test
    void damageDealtOnlyUnderAConditionIsReadOrLabelled() {
        assertThat(beyondDamage("Melee Attack Roll: +4, reach 5 ft. Hit: 5 (1d6 + 2) Slashing damage, "
                        + "plus 2 (1d4) Slashing damage if the attack roll had Advantage."))
                .isEqualTo("{}");
        assertThat(beyondDamage("Melee Attack Roll: +4, reach 5 ft. Hit: 9 (2d6 + 2) Bludgeoning damage, or 11 (2d8 + 2) Bludgeoning "
                        + "damage if the seahorse moved 20+ feet straight toward the target immediately before the hit."))
                .isEqualTo("{'unread':['extra-damage']}");
        assertThat(beyondDamage("Melee Attack Roll: +4, reach 5 ft. Hit: 20 (4d8 + 2) Necrotic damage, or 11 (2d8 + 2) Necrotic damage if the "
                        + "tyrannosaurus is Bloodied. If the target is a Medium or smaller creature, it has the Prone condition."))
                .isEqualTo("{'onHit':[{'conditions':['prone']}]}");
    }

    @Test
    void aConditionOnTheAttackRollIsReadBesideWhatTheHitDoes() {
        assertThat(beyondDamage("Melee or Ranged Attack Roll: +4 (with Advantage if the target is Grappled by "
                        + "the ankheg), reach 10 ft. or range 20/60 ft. Hit: 9 (3d4 + 2) Bludgeoning damage."))
                .isEqualTo("{'unread':['conditional-advantage']}");
        assertThat(beyondDamage("Melee Attack Roll: +5 (with Advantage if the target is Grappled by the ankheg), reach 5 ft. Hit: 10 (2d6 + 3) "
                        + "Slashing damage plus 3 (1d6) Acid damage. If the target is a Large or smaller creature, it has the Grappled condition "
                        + "(escape DC 13)."))
                .isEqualTo("{'onHit':[{'conditions':['grappled'],'escapeDc':13}],'unread':['conditional-advantage']}");
    }

    @Test
    void anEffectWithNoKnownWordIsStillLabelled() {
        assertThat(beyondDamage("Melee Attack Roll: +7, reach 5 ft. Hit: 14 (2d8 + 5) Piercing damage, and the "
                        + "target forgets its own name until the end of its next turn."))
                .isEqualTo("{'unread':['other']}");
    }

    /** An attack of the test dragon that holds in a way no sentence of the grammar says. */
    private static List<Row> tail() {
        return List.of(new Row("action", "Tail", null, "melee", null,
                "Melee Attack Roll: +9, reach 10 ft. Hit: 11 Bludgeoning damage, and the target is wrapped up.", List.of(new Damage(11, "Bludgeoning"))));
    }

    @Test
    void whatAHitDoesCanBeWrittenByHand() {
        assertThat(MonsterMechanicsGenerator.effects(SLUG, tail(), NO_OVERRIDES)).hasToString("{'Tail':{'unread':['other']}}".replace('\'', '"'));
        JsonNode overrides = json("{'effects':{'note':'hits the grammar cannot read','test-dragon':{'Tail':{'note':'wrapped up is held',"
                + "'onHit':[{'conditions':['grappled'],'escapeDc':15}]}}}}");
        assertThat(MonsterMechanicsGenerator.effects(SLUG, tail(), overrides))
                .hasToString("{'Tail':{'onHit':[{'conditions':['grappled'],'escapeDc':15}]}}".replace('\'', '"'));
        assertThat(MonsterMechanicsGenerator.effects("another-dragon", tail(), overrides).path("Tail").has("onHit")).isFalse();
    }

    @Test
    void whatAHitDoesByHandIsCheckedAndNeverSilentlyIgnored() {
        List<Row> rows = tail();
        // An attack the stat block does not have, no object at all, and what the loader would refuse.
        for (String entry : List.of("'Claw':{'onHit':[{'conditions':['prone']}]}", "'Tail':'grappled'", "'Tail':{'bogus':1}",
                "'Tail':{'onHit':[{'conditions':['dizzy']}]}", "'Tail':{'onHit':[{'conditions':['prone'],'limbs':2}]}", "'Tail':{'onHit':[{}]}")) {
            JsonNode overrides = json("{'effects':{'test-dragon':{" + entry + "}}}");
            assertThatThrownBy(() -> MonsterMechanicsGenerator.effects(SLUG, rows, overrides)).as(entry).isInstanceOf(IllegalStateException.class);
        }
        JsonNode forNoMonster = json("{'effects':{'test-dragon':{}}}");
        assertThatThrownBy(() -> MonsterMechanicsGenerator.generate(forNoMonster))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("the seeds do not have").hasMessageContaining(SLUG);
    }

    /** What the generator writes for one legendary action of a stat block that has a Fire Breath, with single quotes. */
    private static String legendary(String text) {
        List<Row> rows = List.of(fireBreath().get(0), saveRow("legendary_action", "Again", null, text, List.of()));
        return MonsterMechanicsGenerator.legendary(SLUG, rows, json("{'legendaryUses':{'default':3}}"))
                .map(o -> o.path("options").get(0).toString().replace('"', '\'')).orElseThrow();
    }

    /** "The kraken uses Lightning Strike." Whatever more the text says, or an action the stat block lacks, leaves it unread. */
    @Test
    void aLegendaryActionThatUsesAnActionByNameIsReadAsItsUse() {
        assertThat(legendary("The dragon uses Fire Breath.")).isEqualTo("{'name':'Again','use':'Fire Breath'}");
        assertThat(legendary("The dragon uses Fire Breath. The dragon can't take this action again until the start of its next turn."))
                .isEqualTo("{'name':'Again','use':'Fire Breath','oncePerRound':true}");
        String unread = "{'name':'Again'}";
        assertThat(legendary("The dragon uses Ice Breath.")).isEqualTo(unread);
        // A spell needs a list that has it (SpellcastingGrammarTest).
        assertThatThrownBy(() -> legendary("The dragon uses Spellcasting to cast Fear.")).hasMessageContaining("does not have: Fear");
        assertThat(legendary("If the dragon is Bloodied, it uses Fire Breath.")).isEqualTo(unread);
        assertThat(legendary("The dragon uses Fire Breath and regains 5 (1d10) Hit Points.")).isEqualTo(unread);
    }

    @Test
    void textThatIsNotAnAttackIsNotRead() {
        assertThat(beyondDamage("Dexterity Saving Throw: DC 21, each creature in a 60-foot Cone.")).isNull();
    }

    // ---- save actions --------------------------------------------------------------------------

    @Test
    void gathersTheRowsThatForceASaveWithoutAnAttackRollUnderTheirSections() {
        List<Row> rows = List.of(
                saveRow("action", FIRE_BREATH, DEX_17, BREATH_TEXT, FIRE_56),
                saveRow("bonus_action", "Tail Sweep", new Header("Strength", 15),
                        "Strength Saving Throw: DC 15, one creature within 10 feet. Failure: The target has the Prone condition.",
                        List.of()),
                saveRow("legendary_action", "Ember Burst", new Header("Dexterity", 15),
                        "Dexterity Saving Throw: DC 15, each creature in a 10-foot-radius Sphere centered on a point the dragon "
                                + "can see within 60 feet. Failure: 7 (2d6) Fire damage.",
                        List.of(new Damage(7, "Fire"))),
                // An attack that also forces a save is an attack, and a row without a save is neither.
                new Row("action", "Bite", null, "melee", new Header("Constitution", 13),
                        "Melee Attack Roll: +7, reach 5 ft. Hit: 9 (1d8 + 5) Piercing damage. Constitution Saving Throw: DC 13, "
                                + "the target. Failure: The target has the Poisoned condition.",
                        List.of(new Damage(9, "Piercing"))),
                saveRow("trait", "Legendary Resistance", null, "If the dragon fails a saving throw, it can choose to succeed instead.",
                        List.of()));

        assertThat(saves(SLUG, rows, NO_OVERRIDES)).hasToString(("{"
                + "'Fire Breath':{'section':'action','shape':'cone','sizeFt':30,'onSuccess':'half'},"
                + "'Tail Sweep':{'section':'bonus-action','shape':'single','rangeFt':10,'onSuccess':'none',"
                + "'onFail':[{'conditions':['prone']}]},"
                + "'Ember Burst':{'section':'legendary-action','shape':'sphere','sizeFt':10,'rangeFt':60,'onSuccess':'none'}"
                + "}").replace('\'', '"'));
    }

    @Test
    void aStatBlockWithoutSaveActionsHasNone() {
        Row bite = new Row("action", "Bite", null, "melee", null, "Melee Attack Roll: +7, reach 5 ft. Hit: 9 (1d8 + 5) Piercing damage.",
                List.of(new Damage(9, "Piercing")));
        assertThat(saves(SLUG, List.of(bite), NO_OVERRIDES).isEmpty()).isTrue();
    }

    @Test
    void twoSaveActionsOfOneNameStopTheGenerator() {
        List<Row> rows = List.of(
                saveRow("action", FIRE_BREATH, DEX_17, BREATH_TEXT, FIRE_56),
                saveRow("legendary_action", FIRE_BREATH, DEX_17, BREATH_TEXT, FIRE_56));
        assertThatThrownBy(() -> saves(SLUG, rows, NO_OVERRIDES))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("two save actions of one name: test-dragon / Fire Breath");
    }

    @Test
    void aSaveThatIsNotTheOneInTheSeedsColumnsStopsTheGenerator() {
        for (Header seed : List.of(new Header("Dexterity", 18), new Header("Constitution", 17))) {
            List<Row> rows = List.of(saveRow("action", FIRE_BREATH, seed, BREATH_TEXT, FIRE_56));
            assertThatThrownBy(() -> saves(SLUG, rows, NO_OVERRIDES))
                    .isInstanceOf(IllegalStateException.class).hasMessageContaining("is not the seed's");
        }
        // A row whose columns hold no save is still transcribed; the compiler finds it has no DC to play.
        List<Row> withoutColumns = List.of(saveRow("action", FIRE_BREATH, null, BREATH_TEXT, FIRE_56));
        assertThat(saves(SLUG, withoutColumns, NO_OVERRIDES).has(FIRE_BREATH)).isTrue();
    }

    @Test
    void textTheGrammarCannotReadStopsTheGenerator() {
        List<Row> rows = List.of(saveRow("action", FIRE_BREATH, DEX_17, BREATH_TEXT, List.of(new Damage(55, "Fire"))));
        assertThatThrownBy(() -> saves(SLUG, rows, NO_OVERRIDES))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("test-dragon / Fire Breath");
    }

    @Test
    void aSaveActionTranscribedByHandIsCopiedUnderItsRowsSectionWithoutItsNote() {
        JsonNode overrides = json("{'byHand':{'test-dragon':{'Fire Breath':{'note':'the damage type is chosen by the dragon',"
                + "'shape':'cone','sizeFt':30,'onSuccess':'half','unsupported':'no-damage'}}}}");
        String unreadable = "Dexterity Saving Throw: DC 17, each creature in a 30-foot Cone. Failure: 28 (8d6) damage of the "
                + "type chosen for the Draconic Origin trait. Success: Half damage.";
        List<Row> rows = List.of(saveRow("action", FIRE_BREATH, DEX_17, unreadable, List.of()));

        assertThat(saves(SLUG, rows, overrides)).hasToString(
                "{'Fire Breath':{'section':'action','shape':'cone','sizeFt':30,'onSuccess':'half','unsupported':'no-damage'}}"
                        .replace('\'', '"'));
        assertThatThrownBy(() -> saves(SLUG, rows, NO_OVERRIDES))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void aHandTranscriptionOfARowTheStatBlockLacksStopsTheGenerator() {
        JsonNode overrides = json("{'byHand':{'test-dragon':{'Frost Breath':{'shape':'cone','sizeFt':30,'onSuccess':'half'}}}}");
        List<Row> rows = List.of(saveRow("action", FIRE_BREATH, DEX_17, BREATH_TEXT, FIRE_56));
        assertThatThrownBy(() -> saves(SLUG, rows, overrides))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("does not have: Frost Breath");
    }

    @Test
    void anActionTheOverridesCallNotPlayableGetsTheirReason() {
        // Read alone the row is an at-will breath; the overrides know it is a step of something else.
        JsonNode overrides = json("{'notPlayable':{'note':'why rows are listed here',"
                + "'test-dragon':{'Fire Breath':{'note':'the third step of Roar','unsupported':'sequence'}}}}");
        List<Row> rows = List.of(saveRow("action", FIRE_BREATH, DEX_17, BREATH_TEXT, FIRE_56));

        assertThat(saves(SLUG, rows, overrides)).hasToString(
                "{'Fire Breath':{'section':'action','shape':'cone','sizeFt':30,'onSuccess':'half','unsupported':'sequence'}}"
                        .replace('\'', '"'));
        assertThat(saves("another-dragon", rows, overrides).path(FIRE_BREATH).has("unsupported"))
                .isFalse();
    }

    @Test
    void callingAnActionNotPlayableThatAlreadyIsNotStopsTheGenerator() {
        JsonNode overrides = json("{'notPlayable':{'test-dragon':{'Tail Sweep':{'unsupported':'sequence'}}}}");
        List<Row> rows = List.of(saveRow("action", "Tail Sweep", new Header("Strength", 15),
                "Strength Saving Throw: DC 15, one creature within 10 feet. Failure: The target is pushed up to 10 feet.", List.of()));
        assertThatThrownBy(() -> saves(SLUG, rows, overrides))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("need not say").hasMessageContaining("no-damage");
    }

    @Test
    void callingARowNotPlayableThatTheStatBlockLacksStopsTheGenerator() {
        JsonNode overrides = json("{'notPlayable':{'test-dragon':{'Frost Breath':{'unsupported':'sequence'}}}}");
        List<Row> rows = List.of(saveRow("action", FIRE_BREATH, DEX_17, BREATH_TEXT, FIRE_56));
        assertThatThrownBy(() -> saves(SLUG, rows, overrides))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("does not have: Frost Breath");
    }

    @Test
    void overridesForAMonsterTheSeedsLackStopTheGenerator() {
        Set<String> slugs = Set.of(SLUG);
        JsonNode known = json("{'byHand':{'note':'rows the grammar cannot read','test-dragon':{}},"
                + "'notPlayable':{'note':'rows not to play','test-dragon':{}}}");
        SaveOverrides.of(known).requireMonsters(slugs);
        SaveOverrides.of(NO_OVERRIDES).requireMonsters(slugs);

        SaveOverrides forADrake = SaveOverrides.of(json("{'byHand':{'test-drake':{}}}"));
        assertThatThrownBy(() -> forADrake.requireMonsters(slugs))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("test-drake");
        SaveOverrides forAWyrm = SaveOverrides.of(json("{'notPlayable':{'test-wyrm':{}}}"));
        assertThatThrownBy(() -> forAWyrm.requireMonsters(slugs))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("test-wyrm");
        // The generator checks this against the seeds before it transcribes anything.
        JsonNode forTheTestDragon = json("{'saves':{'byHand':{'test-dragon':{}}}}");
        assertThatThrownBy(() -> MonsterMechanicsGenerator.generate(forTheTestDragon))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("the seeds do not have").hasMessageContaining(SLUG);
    }

    // ---- the overrides are checked, never silently ignored -------------------------------------

    @Test
    void aNotPlayableEntryWithoutAReasonFromTheVocabularyStopsTheGenerator() {
        for (String entry : List.of("{'note':'x'}", "{'unsupported':'banana'}", "{'unsupported':''}", "{'unsupported':null}",
                "{'unsupported':7}", "{'unsupported':['sequence']}")) {
            JsonNode overrides = json("{'notPlayable':{'test-dragon':{'Fire Breath':" + entry + "}}}");
            assertThatThrownBy(() -> SaveOverrides.of(overrides)).as(entry)
                    .isInstanceOf(IllegalStateException.class).hasMessageContaining("reason from the vocabulary");
        }
        // A mistyped key is not an entry without effect, and nothing but a reason and a note may be given.
        for (String entry : List.of("{'note':'x','unsuported':'sequence'}", "{'unsupported':'sequence','bogus':1}")) {
            JsonNode overrides = json("{'notPlayable':{'test-dragon':{'Fire Breath':" + entry + "}}}");
            assertThatThrownBy(() -> SaveOverrides.of(overrides)).as(entry)
                    .isInstanceOf(IllegalStateException.class).hasMessageContaining("is not one of");
        }
        JsonNode aBareReason = json("{'notPlayable':{'test-dragon':{'Fire Breath':'sequence'}}}");
        assertThatThrownBy(() -> SaveOverrides.of(aBareReason))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("not an object");
        // Every reason of the vocabulary can be given.
        for (String reason : SaveActionsReader.UNSUPPORTED_REASONS) {
            JsonNode overrides = json("{'notPlayable':{'test-dragon':{'Fire Breath':{'unsupported':'" + reason + "'}}}}");
            assertThat(saves(SLUG, fireBreath(), overrides).path(FIRE_BREATH).path("unsupported").asString()).isEqualTo(reason);
        }
    }

    @Test
    void aHandTranscriptionTheLoaderWouldRefuseStopsTheGenerator() {
        List<Row> rows = fireBreath();
        for (String entry : List.of(
                "{'shape':'cube','sizeFt':30,'onSuccess':'half'}", "{'shape':'cone','sizeFt':-3,'onSuccess':'half'}",
                "{'shape':'cone','sizeFt':30,'onSuccess':'quarter'}", "{'shape':'cone','sizeFt':30,'onSuccess':'half','bogus':1}",
                "{'shape':'cone','sizeFt':30}", "{}", "'cone'", "{'onSuccess':'half'}",
                "{'shape':'cone','sizeFt':30,'onSuccess':'half','unsupported':'banana'}",
                "{'shape':'cone','sizeFt':30,'rangeFt':60,'onSuccess':'half'}")) {
            JsonNode overrides = json("{'byHand':{'test-dragon':{'Fire Breath':" + entry + "}}}");
            assertThatThrownBy(() -> saves(SLUG, rows, overrides)).as(entry).isInstanceOf(IllegalStateException.class);
        }
    }

    @Test
    void aHandTranscriptionCannotChangeTheRowsSection() {
        JsonNode overrides = json(
                "{'byHand':{'test-dragon':{'Fire Breath':{'section':'trait','shape':'cone','sizeFt':30,'onSuccess':'half'}}}}");
        List<Row> rows = fireBreath();
        assertThatThrownBy(() -> saves(SLUG, rows, overrides))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("section");
    }

    @Test
    void aHandTranscriptionMustFitTheSeedsDamageRows() {
        String cone = "'shape':'cone','sizeFt':30,'onSuccess':'half'";
        List<Row> rows = fireBreath();
        // one seed damage row: it cannot be called no-damage while the row is dealt, nor played when the row is set aside,
        // and there is no second row to set aside
        for (String entry : List.of("{" + cone + ",'unsupported':'no-damage'}", "{" + cone + ",'conditionalDamage':[0]}",
                "{" + cone + ",'conditionalDamage':[1]}", "{" + cone + ",'conditionalDamage':[0,1],'unsupported':'no-damage'}")) {
            JsonNode overrides = json("{'byHand':{'test-dragon':{'Fire Breath':" + entry + "}}}");
            assertThatThrownBy(() -> saves(SLUG, rows, overrides)).as(entry)
                    .isInstanceOf(IllegalStateException.class).hasMessageContaining("does not fit the seed's 1 damage rows");
        }
        JsonNode fits = json("{'byHand':{'test-dragon':{'Fire Breath':{" + cone + ",'conditionalDamage':[0],"
                + "'unsupported':'no-damage'}}}}");
        assertThat(saves(SLUG, fireBreath(), fits).path(FIRE_BREATH).path("conditionalDamage")).hasToString("[0]");
    }

    @Test
    void aHandTranscriptionUsesTheGeneratorsOwnRiderLabels() {
        String cone = "{'byHand':{'test-dragon':{'Fire Breath':{'shape':'cone','sizeFt':30,'onSuccess':'half','unread':";
        List<Row> rows = fireBreath();
        for (String riders : List.of("['banana']", "['prone','knocked-down']", "['saving-throw']", "['once-per-round']")) {
            JsonNode overrides = json(cone + riders + "}}}}");
            assertThatThrownBy(() -> saves(SLUG, rows, overrides)).as(riders)
                    .isInstanceOf(IllegalStateException.class).hasMessageContaining("no label");
        }
        assertThat(saves(SLUG, fireBreath(), json(cone + "['prone','deafened','other']}}}}")).path(FIRE_BREATH).path("unread"))
                .hasToString("[\"prone\",\"deafened\",\"other\"]");
    }

    @Test
    void aHandTranscriptionCannotMakeATraitOrAReactionAnActionToPlay() {
        String playable = "{'byHand':{'test-dragon':{'Fire Breath':{'shape':'cone','sizeFt':30,'onSuccess':'half'}}}}";
        String setOff = "{'byHand':{'test-dragon':{'Fire Breath':{'shape':'cone','sizeFt':30,'onSuccess':'half',"
                + "'unsupported':'trigger'}}}}";
        for (String section : List.of("trait", "reaction")) {
            List<Row> rows = List.of(saveRow(section, FIRE_BREATH, DEX_17, BREATH_TEXT, FIRE_56));
            JsonNode asPlayable = json(playable);
            assertThatThrownBy(() -> saves(SLUG, rows, asPlayable)).as(section)
                    .isInstanceOf(IllegalStateException.class).hasMessageContaining("as an action to play");
            assertThat(saves(SLUG, rows, json(setOff)).path(FIRE_BREATH).path("unsupported").asString()).isEqualTo("trigger");
        }
        assertThat(saves(SLUG, fireBreath(), json(playable)).path(FIRE_BREATH).has("unsupported")).isFalse();
    }

    @Test
    void aRowCannotBeBothTranscribedByHandAndCalledNotPlayable() {
        JsonNode overrides = json("{'byHand':{'test-dragon':{'Fire Breath':{'shape':'cone','sizeFt':30,'onSuccess':'half'}}},"
                + "'notPlayable':{'test-dragon':{'Fire Breath':{'unsupported':'sequence'}}}}");
        List<Row> rows = fireBreath();
        assertThatThrownBy(() -> saves(SLUG, rows, overrides))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("both");
    }

    @Test
    void overridesThatAreNotInTheShapeTheGeneratorReadsStopIt() {
        for (String saves : List.of("{'notPlayble':{}}", "{'byHand':[]}", "{'notPlayable':'none'}", "{'byHand':{'test-dragon':[]}}",
                "{'sceneSetting':{'sentences':'The dragon rears its head.'}}", "{'sceneSetting':{'sentence':[]}}",
                "{'sceneSetting':{'sentences':['The dragon rears its head.','The dragon rears its head.']}}",
                "{'sceneSetting':{'sentences':[' ']}}", "{'sceneSetting':{'sentences':[7]}}", "[]")) {
            JsonNode overrides = json(saves);
            assertThatThrownBy(() -> SaveOverrides.of(overrides)).as(saves).isInstanceOf(IllegalStateException.class);
        }
    }

    @Test
    void aSceneSettingSentenceThatNoRowNeedsStopsTheGenerator() {
        SaveOverrides overrides = SaveOverrides.of(json(
                "{'sceneSetting':{'sentences':['The dragon rears its head.','A sentence no row has.']}}"));
        List<Row> rows = List.of(saveRow("action", FIRE_BREATH, DEX_17, "The dragon rears its head. " + BREATH_TEXT, FIRE_56));
        MonsterMechanicsGenerator.saveActions(SLUG, rows, overrides);
        assertThatThrownBy(overrides::requireEverySentenceUsed)
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("A sentence no row has.")
                .satisfies(stop -> assertThat(stop.getMessage()).doesNotContain("rears"));

        // A sentence is needed only by a row that would otherwise stop on it: not by one that is not playable anyway.
        SaveOverrides unneeded = SaveOverrides.of(json("{'sceneSetting':{'sentences':['The dragon rears its head.']}}"));
        List<Row> noDamage = List.of(saveRow("action", "Tail Sweep", new Header("Strength", 15), "The dragon rears its head. "
                + "Strength Saving Throw: DC 15, one creature within 10 feet. Failure: The target is pushed up to 10 feet.", List.of()));
        MonsterMechanicsGenerator.saveActions(SLUG, noDamage, unneeded);
        assertThatThrownBy(unneeded::requireEverySentenceUsed).isInstanceOf(IllegalStateException.class);

        // The generator makes this check after it has read every stat block of the seeds.
        JsonNode real = MonsterMechanicsGenerator.overrides().deepCopy();
        ((ArrayNode) real.path("saves").path("sceneSetting").path("sentences")).add("A sentence no row has.");
        assertThatThrownBy(() -> MonsterMechanicsGenerator.generate(real))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("A sentence no row has.");
    }

    @Test
    void aRowInASectionASaveActionCannotBeInStopsTheGenerator() {
        List<Row> rows = List.of(saveRow("lair_action", FIRE_BREATH, DEX_17, BREATH_TEXT, FIRE_56));
        assertThatThrownBy(() -> saves(SLUG, rows, NO_OVERRIDES))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("lair-action");
    }

    @Test
    void anOpeningTheOverridesListAsSceneSettingIsPassedOver() {
        String text = "The dragon rears its head. " + BREATH_TEXT;
        List<Row> rows = List.of(saveRow("action", FIRE_BREATH, DEX_17, text, FIRE_56));
        JsonNode overrides = json("{'sceneSetting':{'sentences':['The dragon rears its head.']}}");

        assertThat(saves(SLUG, rows, overrides).path(FIRE_BREATH).has("unsupported")).isFalse();
        assertThatThrownBy(() -> saves(SLUG, rows, NO_OVERRIDES))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("before its saving throw");
    }
}
