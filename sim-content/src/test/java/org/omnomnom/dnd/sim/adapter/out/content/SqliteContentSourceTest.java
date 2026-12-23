package org.omnomnom.dnd.sim.adapter.out.content;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.omnomnom.dnd.sim.domain.combat.AttackKind;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.content.BuildProgression;
import org.omnomnom.dnd.sim.domain.content.ClassInfo;
import org.omnomnom.dnd.sim.domain.content.ClassTraining;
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

/**
 * Checks the seed-backed content source against the real data (a port of {@code srd-monsters.spec.ts} and the
 * loader assertions in {@code walking-skeleton.spec.ts}), the compiled monsters against the golden file
 * {@code golden/monsters.json} (all 341 by hash, three in full), and the seed tables as the source reads them against
 * the golden file {@code golden/content.json}: every weapon and armor, the 12 classes, class progression and spell
 * slots at levels 1-19, and experience points by challenge rating.
 */
class SqliteContentSourceTest {

    static SqliteContentSource source;
    static List<MonsterSource> sources;
    static List<MonsterTemplate> templates;
    static JsonNode golden;
    static JsonNode content;

    @BeforeAll
    static void load() throws Exception {
        source = SqliteContentSource.open();
        sources = source.monsterSources();
        templates = MonsterGoldens.templates(source);
        golden = GoldenFile.load(MonsterGoldens.FILE);
        content = GoldenFile.load(ContentGoldens.FILE);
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

    /**
     * The seed's "Ability Score Improvement" row of each class names the levels in its text, and "Epic Boon" is a row
     * of its own at level 19. The fighter has two more feat levels than the others and the rogue one.
     */
    @Test
    void featLevelsComeFromTheSeedsFeatureText() {
        for (String slug : ContentGoldens.CLASS_SLUGS) {
            List<Integer> expected = switch (slug) {
                case "fighter" -> List.of(4, 6, 8, 12, 14, 16, 19);
                case "rogue" -> List.of(4, 8, 10, 12, 16, 19);
                default -> List.of(4, 8, 12, 16, 19);
            };
            assertThat(source.classInfo(slug).featLevels()).as(slug).isEqualTo(expected);
        }
    }

    /** The seed's proficiency rows, class by class. "All armor" is light, medium and heavy; shields are a row of their own. */
    @Test
    void armorTrainingComesFromTheSeedsProficiencyRows() {
        var light = ArmorInfo.Category.LIGHT;
        var medium = ArmorInfo.Category.MEDIUM;
        var heavy = ArmorInfo.Category.HEAVY;
        var shield = ArmorInfo.Category.SHIELD;
        Map<String, Set<ArmorInfo.Category>> expected = Map.ofEntries(
                Map.entry("barbarian", Set.of(light, medium, shield)),
                Map.entry("bard", Set.of(light)),
                Map.entry("cleric", Set.of(light, medium, shield)),
                Map.entry("druid", Set.of(light, shield)),
                Map.entry("fighter", Set.of(light, medium, heavy, shield)),
                Map.entry("monk", Set.of()),
                Map.entry("paladin", Set.of(light, medium, heavy, shield)),
                Map.entry("ranger", Set.of(light, medium, shield)),
                Map.entry("rogue", Set.of(light)),
                Map.entry("sorcerer", Set.of()),
                Map.entry("warlock", Set.of(light)),
                Map.entry("wizard", Set.of()));
        assertThat(expected).hasSize(ContentGoldens.CLASS_SLUGS.size());
        expected.forEach((slug, armor) -> assertThat(source.classInfo(slug).training().armor()).as(slug).isEqualTo(armor));
    }

    /**
     * Every class is proficient with simple weapons; four with martial weapons as well. The rogue's and the monk's
     * single weapons are rows of kind "tool" in the seed ("Rapiers", "Hand crossbows") and are read as weapons.
     */
    @Test
    void weaponProficienciesComeFromTheSeedsProficiencyRows() {
        for (String slug : ContentGoldens.CLASS_SLUGS) {
            ClassTraining training = source.classInfo(slug).training();
            boolean martial = List.of("barbarian", "fighter", "paladin", "ranger").contains(slug);
            assertThat(training.weaponCategories()).as(slug).isEqualTo(
                    martial ? Set.of(WeaponInfo.Category.SIMPLE, WeaponInfo.Category.MARTIAL) : Set.of(WeaponInfo.Category.SIMPLE));
            Set<String> named = switch (slug) {
                case "rogue" -> Set.of("Longsword", "Rapier", "Scimitar", "Shortsword", "Whip", "Hand Crossbow");
                case "monk" -> Set.of("Scimitar", "Shortsword", "Hand Crossbow");
                default -> Set.of();
            };
            assertThat(training.weapons()).as(slug).isEqualTo(named);
        }
        ClassTraining rogue = source.classInfo("rogue").training();
        assertThat(rogue.isProficientWith(source.weapon("Rapier"))).isTrue();
        assertThat(rogue.isProficientWith(source.weapon("Shortbow"))).isTrue(); // a simple weapon
        assertThat(rogue.isProficientWith(source.weapon("Longbow"))).isFalse();
        assertThat(rogue.isProficientWith(source.weapon("Greataxe"))).isFalse();
        assertThat(source.classInfo("bard").training().isProficientWith(source.weapon("Rapier"))).isFalse();
        assertThat(rogue.canUseShield()).isFalse();
        assertThat(rogue.canWear(source.armor("Studded Leather Armor"))).isTrue();
        assertThat(rogue.canWear(source.armor("Chain Shirt"))).isFalse();
    }

    @Test
    void heavyArmorCarriesTheStrengthItAsksFor() {
        assertThat(source.armor("Plate Armor")).isEqualTo(new ArmorInfo("Plate Armor", ArmorInfo.Category.HEAVY, 18, false, 0, 15));
        assertThat(source.armor("Splint Armor")).isEqualTo(new ArmorInfo("Splint Armor", ArmorInfo.Category.HEAVY, 17, false, 0, 15));
        assertThat(source.armor("Chain Mail").strengthRequirement()).isEqualTo(13);
        assertThat(source.armor("Breastplate").strengthRequirement()).isNull();
        assertThat(source.armor("Studded Leather Armor").strengthRequirement()).isNull();
    }

    @Test
    void classSpellListsComeFromTheSeed() {
        assertThat(source.spellList("wizard")).contains("mage-armor", "fireball", "fire-bolt").doesNotContain("cure-wounds", "bless");
        assertThat(source.spellList("sorcerer")).contains("mage-armor");
        assertThat(source.spellList("bard")).contains("cure-wounds", "healing-word", "hold-person", "hypnotic-pattern", "vicious-mockery")
                .doesNotContain("bless", "haste", "mage-armor");
        assertThat(source.spellList("warlock")).contains("eldritch-blast", "hex", "hold-person").doesNotContain("fireball");
        assertThat(source.spellList("paladin")).contains("bless", "cure-wounds");
        assertThat(source.spellList("fighter")).isEmpty();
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

    // ---- the seed tables against the golden file -----------------------------------------------

    private static void assertRecorded(String part, JsonNode actual) {
        GoldenFile.assertMatches(ContentGoldens.FILE, part, content.get(part), actual);
    }

    @Test
    void theGoldenFileHoldsTheSixTablesAndNothingElse() {
        assertThat(content.propertyNames()).containsExactly(
                ContentGoldens.WEAPONS, ContentGoldens.ARMORS, ContentGoldens.CLASSES, ContentGoldens.PROGRESSION,
                ContentGoldens.SLOTS, ContentGoldens.XP);
    }

    @Test
    void allWeaponsMatchTheGoldenFile() {
        JsonNode weapons = ContentGoldens.weapons(source);
        assertThat(weapons.size()).isGreaterThan(30);
        assertRecorded(ContentGoldens.WEAPONS, weapons);
    }

    @Test
    void allArmorsMatchTheGoldenFile() {
        JsonNode armors = ContentGoldens.armors(source);
        assertThat(armors.size()).isGreaterThan(10);
        assertRecorded(ContentGoldens.ARMORS, armors);
    }

    @Test
    void allClassesMatchTheGoldenFile() {
        JsonNode classes = ContentGoldens.classes(source);
        assertThat(classes.size()).isEqualTo(12);
        assertRecorded(ContentGoldens.CLASSES, classes);
    }

    @Test
    void progressionAndSpellSlotsMatchForEveryClassAndLevel() {
        JsonNode progression = ContentGoldens.progression(source);
        JsonNode slots = ContentGoldens.slots(source);
        assertThat(progression.size() + slots.size()).isEqualTo(12 * 19 * 2);
        assertRecorded(ContentGoldens.PROGRESSION, progression);
        assertRecorded(ContentGoldens.SLOTS, slots);
    }

    @Test
    void experiencePointsByChallengeRatingMatch() {
        JsonNode xp = ContentGoldens.xp(source);
        assertThat(xp.size()).isEqualTo(source.xpByChallengeRating().size()).isPositive();
        assertRecorded(ContentGoldens.XP, xp);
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
