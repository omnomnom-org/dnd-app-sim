package org.omnomnom.dnd.sim.adapter.out.content;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.omnomnom.dnd.sim.domain.combat.AttackKind;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.content.BuildProgression;
import org.omnomnom.dnd.sim.domain.content.ClassInfo;
import org.omnomnom.dnd.sim.domain.content.ContentIds;
import org.omnomnom.dnd.sim.domain.content.MonsterSource;
import org.omnomnom.dnd.sim.domain.content.equipment.ArmorInfo;
import org.omnomnom.dnd.sim.domain.content.equipment.WeaponInfo;
import org.omnomnom.dnd.sim.domain.content.equipment.WeaponProperty;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterCompiler;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterTemplate;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.testsupport.ContentJson;
import org.omnomnom.dnd.sim.testsupport.GoldenFile;
import org.omnomnom.dnd.sim.testsupport.TestJson;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Checks the seed-backed content source against the real data (a port of {@code srd-monsters.spec.ts} and the
 * loader assertions in {@code walking-skeleton.spec.ts}), the compiled monsters against the golden file
 * {@code golden/monsters.json} (all 341 by hash, three in full), and the loaders against what the TypeScript loaders
 * produce from the same seeds ({@code tools/reference/gen-content.mts}): every weapon and armor, the 12 classes, and
 * class progression and spell slots at levels 1-19.
 */
class SqliteContentSourceTest {

    static SqliteContentSource source;
    static List<MonsterSource> sources;
    static List<MonsterTemplate> templates;
    static JsonNode ref;
    static JsonNode golden;

    @BeforeAll
    static void load() throws Exception {
        source = SqliteContentSource.open();
        sources = source.monsterSources();
        templates = MonsterGoldens.templates(source);
        ref = TestJson.load("/reference/content.json");
        golden = GoldenFile.load(MonsterGoldens.FILE);
    }

    @AfterAll
    static void close() {
        source.close();
    }

    // ---- port of srd-monsters.spec.ts ----------------------------------------------------------

    @Test
    void monstersAreOrderedBySlug() {
        List<String> slugs = sources.stream().map(s -> s.monster().monsterSlug()).toList();
        assertThat(slugs).isSorted();
        assertThat(slugs).doesNotHaveDuplicates();
    }

    @Test
    void compilesEveryMonsterWithoutThrowing() {
        assertThat(templates).hasSize(341);
    }

    @Test
    void everyTemplateHasValidScalars() {
        for (MonsterTemplate t : templates) {
            assertThat(t.ac()).isPositive();
            assertThat(t.maxHp()).isPositive();
            assertThat(t.speedFt()).isGreaterThanOrEqualTo(0);
            assertThat(t.cr()).isGreaterThanOrEqualTo(0);
        }
    }

    @Test
    void mostMonstersHaveAtLeastOneAttack() {
        long withAttacks = templates.stream().filter(t -> !t.attacks().isEmpty()).count();
        assertThat(withAttacks).isEqualTo(337).isGreaterThan((long) (templates.size() * 0.7));
        // The rest have no attack roll in their stat block, and no save action either.
        assertThat(templates.stream().filter(t -> t.attacks().isEmpty()).map(MonsterTemplate::slug))
                .containsExactly("seahorse", "shrieker-fungus", "vampire-bat", "vampire-mist");
        assertThat(templates.stream().filter(t -> t.attacks().isEmpty())).isNotEmpty().allMatch(t -> t.saveActions().isEmpty());
    }

    @Test
    void theGoblinMinionCompilesToItsKnownStatBlock() {
        MonsterTemplate goblin = templates.stream().filter(t -> t.slug().equals("goblin-minion")).findFirst().orElseThrow();
        assertThat(goblin.ac()).isEqualTo(12);
        assertThat(goblin.maxHp()).isEqualTo(7);
        assertThat(goblin.attacks().get(0).name()).isEqualTo("Dagger");
    }

    @Test
    void aSpawnedSrdMonsterCanBePlacedOnTheBoard() {
        MonsterTemplate any = templates.stream().filter(t -> !t.attacks().isEmpty()).findFirst().orElseThrow();
        Combatant c = MonsterCompiler.spawn(any, new MonsterCompiler.Placement("m", Side.ENEMY, new Cell(2, 2)));
        assertThat(c.isConscious()).isTrue();
        assertThat(c.attacks()).isNotEmpty();
    }

    // ---- the columns of a row that forces a saving throw or is not at will ---------------------

    private static MonsterSource.ActionRow row(String slug, String name) {
        MonsterSource monster = sources.stream().filter(s -> s.monster().monsterSlug().equals(slug)).findFirst().orElseThrow();
        return monster.actions().stream().filter(a -> a.actionName().equals(name)).findFirst().orElseThrow();
    }

    @Test
    void readsTheSaveAndTheUsageLimitOfARow() {
        // "Fire Breath (Recharge 5-6). Dexterity Saving Throw: DC 17, ..."
        MonsterSource.ActionRow breath = row("young-red-dragon", "Fire Breath");
        assertThat(breath.saveAbilityID()).isEqualTo(2);
        assertThat(ContentIds.abilityById(breath.saveAbilityID())).isEqualTo(Ability.DEX);
        assertThat(breath.saveDc()).isEqualTo(17);
        assertThat(breath.rechargeMin()).isEqualTo(5);
        assertThat(breath.usesPerDay()).isNull();

        // "Dominate Mind (2/Day). Wisdom Saving Throw: DC 16, ..."
        MonsterSource.ActionRow dominate = row("aboleth", "Dominate Mind");
        assertThat(ContentIds.abilityById(dominate.saveAbilityID())).isEqualTo(Ability.WIS);
        assertThat(dominate.saveDc()).isEqualTo(16);
        assertThat(dominate.rechargeMin()).isNull();
        assertThat(dominate.usesPerDay()).isEqualTo(2);

        // "Whirlwind (Recharge 4-6). Strength Saving Throw: DC 13, ..."
        MonsterSource.ActionRow whirlwind = row("air-elemental", "Whirlwind");
        assertThat(ContentIds.abilityById(whirlwind.saveAbilityID())).isEqualTo(Ability.STR);
        assertThat(whirlwind.saveDc()).isEqualTo(13);
        assertThat(whirlwind.rechargeMin()).isEqualTo(4);
    }

    @Test
    void aRowWithoutASaveOrALimitLeavesTheColumnsEmpty() {
        MonsterSource.ActionRow rend = row("hezrou", "Rend");
        assertThat(rend.saveAbilityID()).isNull();
        assertThat(rend.saveDc()).isNull();
        assertThat(rend.rechargeMin()).isNull();
        assertThat(rend.usesPerDay()).isNull();
        // An attack can have a Recharge too: "Rock (Recharge 6)".
        MonsterSource.ActionRow rock = row("ape", "Rock");
        assertThat(rock.rechargeMin()).isEqualTo(6);
        assertThat(rock.saveDc()).isNull();
    }

    @Test
    void theSaveAndUsageColumnsAreReadForEveryRow() {
        List<MonsterSource.ActionRow> rows = sources.stream().flatMap(s -> s.actions().stream()).toList();
        assertThat(rows).hasSize(1392);
        assertThat(rows.stream().filter(a -> a.saveDc() != null)).hasSize(322);
        assertThat(rows.stream().filter(a -> a.saveAbilityID() != null)).hasSize(243);
        assertThat(rows.stream().filter(a -> a.rechargeMin() != null)).hasSize(88);
        assertThat(rows.stream().filter(a -> a.usesPerDay() != null)).hasSize(61);
        assertThat(rows).noneMatch(a -> a.rechargeMin() != null && a.usesPerDay() != null);
        assertThat(rows.stream().map(MonsterSource.ActionRow::rechargeMin).filter(java.util.Objects::nonNull)).containsOnly(4, 5, 6);
    }

    // ---- loader assertions from walking-skeleton.spec.ts ---------------------------------------

    @Test
    void loadsRealClassWeaponAndArmorData() {
        ClassInfo fighter = source.classInfo("fighter");
        assertThat(fighter.hitDieSides()).isEqualTo(10);
        assertThat(fighter.saveProficiencies()).containsExactlyInAnyOrder(Ability.CON, Ability.STR);
        WeaponInfo longsword = source.weapon("Longsword");
        assertThat(longsword.name()).isEqualTo("Longsword");
        assertThat(longsword.has(WeaponProperty.VERSATILE)).isTrue();
        assertThat(source.armor("Chain Mail").baseAc()).isEqualTo(16);
    }

    @Test
    void barbarianProgressionAtLevelThreeComesFromTheSeeds() {
        BuildProgression p = source.progression("barbarian", 3);
        assertThat(p.rageUses()).isEqualTo(3);
        assertThat(p.rageDamageBonus()).isEqualTo(2);
        assertThat(p.extraAttacks()).isZero(); // no Extra Attack until level 5
    }

    @Test
    void unknownNamesAreRejectedWithAHelpfulMessage() {
        assertThatThrownBy(() -> source.weapon("Vorpal Banana")).hasMessageContaining("weapon not found");
        assertThatThrownBy(() -> source.armor("Vorpal Banana")).hasMessageContaining("armor not found");
        assertThatThrownBy(() -> source.classInfo("artificer-of-doom")).hasMessageContaining("class not found");
    }

    // ---- the compiled monsters against the golden file -----------------------------------------

    @Test
    void everyMonsterTemplateMatchesTheGoldenFileByHash() {
        JsonNode want = golden.get(MonsterGoldens.HASHES);
        assertThat(want.size()).isEqualTo(341);
        assertThat(templates.stream().map(MonsterTemplate::slug)).containsExactlyElementsOf(want.propertyNames());
        List<String> mismatches = new ArrayList<>();
        for (MonsterTemplate t : templates) {
            if (!MonsterGoldens.hash(t).equals(want.get(t.slug()).asString())) {
                mismatches.add(t.slug());
            }
        }
        assertThat(mismatches)
                .as(GoldenFile.mismatch(MonsterGoldens.FILE, "monsters whose compiled template is not the one recorded"))
                .isEmpty();
    }

    @Test
    void readableExampleTemplatesMatchTheGoldenFileExactly() {
        JsonNode examples = golden.get(MonsterGoldens.EXAMPLES);
        assertThat(examples.propertyNames()).containsExactlyElementsOf(MonsterGoldens.EXAMPLE_SLUGS);
        for (MonsterTemplate t : templates) {
            if (examples.has(t.slug())) {
                assertThat(TestJson.canonical(ContentJson.toJson(t)))
                        .as(GoldenFile.mismatch(MonsterGoldens.FILE, t.slug()))
                        .isEqualTo(TestJson.canonical(examples.get(t.slug())));
            }
        }
        assertThat(examples.size()).isEqualTo(3);
    }

    // ---- parity with the TypeScript loaders ----------------------------------------------------

    @Test
    void allWeaponsMatchTheTypeScriptLoader() {
        JsonNode want = ref.get("weapons");
        assertThat(want.size()).isGreaterThan(30);
        for (JsonNode w : want) {
            WeaponInfo got = source.weapon(w.get("name").asString());
            assertSameJson(ContentJson.toJson(got), normalizeWeapon(w), w.get("name").asString());
        }
    }

    @Test
    void allArmorsMatchTheTypeScriptLoader() {
        JsonNode want = ref.get("armors");
        assertThat(want.size()).isGreaterThan(10);
        for (JsonNode a : want) {
            ArmorInfo got = source.armor(a.get("name").asString());
            assertSameJson(ContentJson.toJson(got), a, a.get("name").asString());
        }
    }

    @Test
    void allClassesMatchTheTypeScriptLoader() {
        for (JsonNode c : ref.get("classes")) {
            ClassInfo got = source.classInfo(c.get("slug").asString());
            assertSameJson(ContentJson.toJson(got), c, c.get("slug").asString());
        }
        assertThat(ref.get("classes").size()).isEqualTo(12);
    }

    @Test
    void progressionAndSpellSlotsMatchForEveryClassAndLevel() {
        int checked = 0;
        for (var e : ref.get("progression").properties()) {
            String[] key = e.getKey().split("@");
            BuildProgression got = source.progression(key[0], Integer.parseInt(key[1]));
            JsonNode want = e.getValue();
            // TypeScript omits absent fields; the Java record uses zero for absent.
            assertThat(got.rageUses()).as(e.getKey() + " rageUses").isEqualTo(want.path("rageUses").asInt(0));
            assertThat(got.rageDamageBonus()).as(e.getKey() + " rageDamageBonus").isEqualTo(want.path("rageDamageBonus").asInt(0));
            assertThat(got.sneakAttackDice()).as(e.getKey() + " sneakAttackDice").isEqualTo(want.path("sneakAttackDice").asInt(0));
            assertThat(got.extraAttacks()).as(e.getKey() + " extraAttacks").isEqualTo(want.path("extraAttacks").asInt(0));
            checked++;
        }
        for (var e : ref.get("slots").properties()) {
            String[] key = e.getKey().split("@");
            ArrayNode got = TestJson.MAPPER.createArrayNode();
            source.spellSlots(key[0], Integer.parseInt(key[1])).forEach(s -> {
                ObjectNode n = got.addObject();
                n.put("level", s.level());
                n.put("count", s.count());
            });
            assertSameJson(got, e.getValue(), e.getKey() + " slots");
            checked++;
        }
        assertThat(checked).isEqualTo(12 * 19 * 2);
    }

    @Test
    void experiencePointsByChallengeRatingMatch() {
        var got = source.xpByChallengeRating();
        JsonNode want = ref.get("xp");
        assertThat(got).hasSize(want.size());
        want.properties().forEach(e -> assertThat(got.get(Double.parseDouble(e.getKey()))).as("CR " + e.getKey()).isEqualTo(e.getValue().asInt()));
    }

    /** Compares parsed JSON by canonical text: Jackson's equals distinguishes an int 5 from a long 5. */
    private static void assertSameJson(JsonNode actual, JsonNode expected, String what) {
        assertThat(TestJson.canonical(actual)).as(what).isEqualTo(TestJson.canonical(expected));
    }

    /** The TypeScript loader lists properties in query order and as lowercase names; compare them as sorted sets. */
    private static JsonNode normalizeWeapon(JsonNode w) {
        ObjectNode copy = (ObjectNode) w.deepCopy();
        List<String> props = new ArrayList<>();
        w.get("properties").forEach(p -> props.add(p.asString()));
        props.sort(Comparator.naturalOrder());
        ArrayNode sorted = copy.putArray("properties");
        props.forEach(sorted::add);
        // A flat-damage weapon (Blowgun) has no dice in the seeds: TypeScript carries null, Java uses 0 dice. Both roll
        // nothing (rolling zero dice draws nothing), so they behave identically.
        if (copy.get("diceCount").isNull()) copy.put("diceCount", 0);
        if (copy.get("diceSides").isNull()) copy.put("diceSides", 0);
        return copy;
    }

    @Test
    void weaponsExposeTypedPropertiesAndRanges() {
        WeaponInfo longbow = source.weapon("Longbow");
        assertThat(longbow.range()).isEqualTo(AttackKind.RANGED);
        assertThat(longbow.rangeNormalFt()).isEqualTo(150);
        assertThat(longbow.rangeLongFt()).isEqualTo(600);
        assertThat(longbow.has(WeaponProperty.TWO_HANDED)).isTrue();
        assertThat(longbow.damageType()).isEqualTo(DamageType.PIERCING);
    }
}
