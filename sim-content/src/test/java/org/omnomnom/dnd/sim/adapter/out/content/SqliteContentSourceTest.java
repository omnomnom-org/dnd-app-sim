package org.omnomnom.dnd.sim.adapter.out.content;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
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
import org.omnomnom.dnd.sim.domain.core.Size;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.testsupport.ContentJson;
import org.omnomnom.dnd.sim.testsupport.GoldenFile;
import org.omnomnom.dnd.sim.testsupport.TestJson;
import tools.jackson.databind.JsonNode;

/**
 * Checks the seed-backed content source against the real data (a port of {@code srd-monsters.spec.ts} and the
 * loader assertions in {@code walking-skeleton.spec.ts}), the compiled monsters against the golden file
 * {@code golden/monsters.json} (all 342 by hash, three in full), and the seed tables as the source reads them against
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
        assertThat(templates).hasSize(342);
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

    /**
     * A monster's size is the one of the seed, and the larger where the seed gives two ("Medium or Small"). The rows are read
     * here a second time, and the larger is the later one of {@link Size}.
     */
    @Test
    void everyMonsterHasTheLargerOfTheSizesTheSeedGivesIt() throws Exception {
        Map<String, List<Size>> ofTheSeed = new HashMap<>();
        try (java.sql.Connection conn = SeedDatabase.open(); java.sql.Statement st = conn.createStatement();
                java.sql.ResultSet rows = st.executeQuery("SELECT m.monsterSlug, c.sizeName FROM Monster m"
                        + " JOIN MonsterSize s USING (monsterID) JOIN CreatureSize c USING (sizeID) WHERE m.active = 1")) {
            while (rows.next()) {
                ofTheSeed.computeIfAbsent(rows.getString(1), slug -> new ArrayList<>())
                        .add(Size.fromCode(rows.getString(2).toLowerCase(Locale.ROOT)));
            }
        }
        assertThat(ofTheSeed.values()).filteredOn(sizes -> sizes.size() == 2).hasSize(30);
        assertThat(templates).isNotEmpty().allSatisfy(t ->
                assertThat(t.size()).as(t.slug()).isEqualTo(Collections.max(ofTheSeed.get(t.slug()))));
        assertThat(templates.stream().collect(Collectors.groupingBy(MonsterTemplate::size, Collectors.counting())))
                .containsExactlyInAnyOrderEntriesOf(Map.of(Size.TINY, 26L, Size.SMALL, 25L, Size.MEDIUM, 130L, Size.LARGE, 112L,
                        Size.HUGE, 34L, Size.GARGANTUAN, 15L));
    }

    @Test
    void mostMonstersHaveAtLeastOneAttack() {
        long withAttacks = templates.stream().filter(t -> !t.attacks().isEmpty()).count();
        assertThat(withAttacks).isEqualTo(338).isGreaterThan((long) (templates.size() * 0.7));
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

    /**
     * "AC 12, HP 3 (1d6), Speed 5 ft., Swim 30 ft." and "Tentacles. Melee Attack Roll: +4, reach 5 ft. Hit: 1 Bludgeoning damage."
     * Only the walking Speed is played, and the hit puts no condition on its target, as the Giant Octopus's does.
     */
    @Test
    void theOctopusCompilesToItsKnownStatBlock() {
        MonsterTemplate octopus = templates.stream().filter(t -> t.slug().equals("octopus")).findFirst().orElseThrow();
        assertThat(octopus)
                .extracting(MonsterTemplate::ac, MonsterTemplate::maxHp, MonsterTemplate::speedFt)
                .containsExactly(12, 3, 5);
        assertThat(octopus.fidelity().gaps()).isEmpty();
        assertThat(octopus.attacks()).singleElement().satisfies(tentacles -> {
            assertThat(tentacles)
                    .extracting(a -> a.name(), a -> a.kind(), a -> a.attackBonus(), a -> a.reachFt(), a -> a.damageType())
                    .containsExactly("Tentacles", AttackKind.MELEE, 4, 5, DamageType.BLUDGEONING);
            assertThat(tentacles.averageDamage()).isEqualTo(1);
            assertThat(tentacles.onHit()).isEmpty();
        });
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
        assertThat(rows).hasSize(1396);
        assertThat(rows.stream().filter(a -> a.saveDc() != null)).hasSize(322);
        assertThat(rows.stream().filter(a -> a.saveAbilityID() != null)).hasSize(243);
        assertThat(rows.stream().filter(a -> a.rechargeMin() != null)).hasSize(88);
        assertThat(rows.stream().filter(a -> a.usesPerDay() != null)).hasSize(62);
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

    /** The seed's proficiency rows, class by class: one row for each category of armor, and one for shields. */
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
     * single weapons ("Rapiers", "Hand crossbows") are the martial weapons with the property their class asks for:
     * Finesse or Light for the rogue, Light for the monk. A longsword has neither.
     */
    @Test
    void weaponProficienciesComeFromTheSeedsProficiencyRows() {
        for (String slug : ContentGoldens.CLASS_SLUGS) {
            ClassTraining training = source.classInfo(slug).training();
            boolean martial = List.of("barbarian", "fighter", "paladin", "ranger").contains(slug);
            assertThat(training.weaponCategories()).as(slug).isEqualTo(
                    martial ? Set.of(WeaponInfo.Category.SIMPLE, WeaponInfo.Category.MARTIAL) : Set.of(WeaponInfo.Category.SIMPLE));
            Set<String> named = switch (slug) {
                case "rogue" -> Set.of("Rapier", "Scimitar", "Shortsword", "Whip", "Hand Crossbow");
                case "monk" -> Set.of("Scimitar", "Shortsword", "Hand Crossbow");
                default -> Set.of();
            };
            assertThat(training.weapons()).as(slug).isEqualTo(named);
        }
        ClassTraining rogue = source.classInfo("rogue").training();
        assertThat(rogue.isProficientWith(source.weapon("Rapier"))).isTrue();
        assertThat(rogue.isProficientWith(source.weapon("Shortbow"))).isTrue(); // a simple weapon
        assertThat(rogue.isProficientWith(source.weapon("Longbow"))).isFalse();
        assertThat(rogue.isProficientWith(source.weapon("Longsword"))).isFalse();
        assertThat(rogue.isProficientWith(source.weapon("Greataxe"))).isFalse();
        assertThat(source.classInfo("bard").training().isProficientWith(source.weapon("Rapier"))).isFalse();
        assertThat(rogue.canUseShield()).isFalse();
        assertThat(rogue.canWear(source.armor("Studded Leather Armor"))).isTrue();
        assertThat(rogue.canWear(source.armor("Chain Shirt"))).isFalse();
    }

    /** The seed's price is in copper pieces: plate 1,500 GP, splint 200 GP. */
    @Test
    void heavyArmorCarriesTheStrengthItAsksForAndItsPrice() {
        assertThat(source.armor("Plate Armor")).isEqualTo(new ArmorInfo("Plate Armor", ArmorInfo.Category.HEAVY, 18, false, 0, 15, 150_000));
        assertThat(source.armor("Splint Armor")).isEqualTo(new ArmorInfo("Splint Armor", ArmorInfo.Category.HEAVY, 17, false, 0, 15, 20_000));
        assertThat(source.armor("Chain Mail").strengthRequirement()).isEqualTo(13);
        assertThat(source.armor("Breastplate").strengthRequirement()).isNull();
        assertThat(source.armor("Studded Leather Armor").strengthRequirement()).isNull();
    }

    /** The prices the armor rule's budgets are held against, in gold pieces as the seed lists them (100 copper each). */
    @Test
    void armorPricesComeFromTheSeed() {
        Map<String, Integer> gp = Map.of(
                "Studded Leather Armor", 45, "Chain Shirt", 50, "Scale Mail", 50, "Breastplate", 400, "Half-Plate Armor", 750,
                "Chain Mail", 75, "Splint Armor", 200, "Plate Armor", 1_500);
        gp.forEach((name, price) -> assertThat(source.armor(name).costCp()).as(name).isEqualTo(price * 100));
        assertThat(source.armor("Half-Plate Armor")).isEqualTo(
                new ArmorInfo("Half-Plate Armor", ArmorInfo.Category.MEDIUM, 15, true, 2, null, 75_000));
        assertThat(source.armor("Scale Mail")).isEqualTo(new ArmorInfo("Scale Mail", ArmorInfo.Category.MEDIUM, 14, true, 2, null, 5_000));
    }

    /** The two subclass features whose text gives a caster spells beyond its class's list. */
    @Test
    void featureTextComesFromTheSeed() {
        assertThat(source.featureText("fiend-patron-fiend-spells"))
                .contains("you thereafter always have the listed spells prepared")
                .contains("Fiend Spells Warlock Level | Spells")
                .contains("3 | Burning Hands, Command, Scorching Ray, Suggestion")
                .contains("5 | Fireball, Stinking Cloud");
        assertThat(source.featureText("lore-magical-discoveries"))
                .contains("You learn two spells of your choice. These spells can come from the Cleric, Druid, or Wizard spell list")
                .contains("A spell you choose must be a cantrip or a spell for which you have spell slots");
        assertThat(source.classInfo("bard").featureLevels()).containsEntry("lore-magical-discoveries", 6);
        assertThat(source.classInfo("warlock").featureLevels()).containsEntry("fiend-patron-fiend-spells", 3);
        assertThatThrownBy(() -> source.featureText("no-such-feature")).hasMessageContaining("feature not found");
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

    /** The monk's class table: the Martial Arts die is a d6, then a d8 from level 5, a d10 from 11 and a d12 from 17. */
    @Test
    void theMartialArtsDieComesFromTheMonksTable() {
        for (int level = 1; level <= 20; level++) {
            int expected = level >= 17 ? 12 : level >= 11 ? 10 : level >= 5 ? 8 : 6;
            assertThat(source.progression("monk", level).martialArtsDie()).as("level %d", level).isEqualTo(expected);
        }
        assertThat(source.progression("fighter", 5).martialArtsDie()).isZero();
        assertThat(source.progression("rogue", 5).martialArtsDie()).isZero();
    }

    /** The druid's class table: Wild Shape twice from level 2, three times from 6 and four times from 17. */
    @Test
    void theUsesOfWildShapeComeFromTheDruidsTable() {
        for (int level = 1; level <= 20; level++) {
            int expected = level >= 17 ? 4 : level >= 6 ? 3 : level >= 2 ? 2 : 0;
            assertThat(source.progression("druid", level).wildShapeUses()).as("level %d", level).isEqualTo(expected);
        }
        assertThat(source.progression("cleric", 5).wildShapeUses()).isZero();
    }

    /** The levels the builds read by feature slug, and that a feature of another class or level is not had. */
    @Test
    void featureLevelsComeFromTheSeedsFeatureRows() {
        ClassInfo fighter = source.classInfo("fighter");
        assertThat(fighter.featureLevels())
                .containsEntry("fighter-fighting-style", 1)
                .containsEntry("champion-improved-critical", 3)
                .containsEntry("champion-additional-fighting-style", 7)
                .containsEntry("champion-superior-critical", 15);
        assertThat(source.classInfo("paladin").featureLevels()).containsEntry("paladin-fighting-style", 2)
                .containsEntry("paladin-paladins-smite", 2);
        assertThat(source.classInfo("ranger").featureLevels()).containsEntry("ranger-fighting-style", 2)
                .containsEntry("ranger-relentless-hunter", 13).containsEntry("ranger-precise-hunter", 17);
        assertThat(source.classInfo("rogue").featureLevels()).containsEntry("rogue-steady-aim", 3);
        assertThat(source.classInfo("monk").featureLevels()).containsEntry("monk-heightened-focus", 10).containsEntry("monk-monks-focus", 2);
        assertThat(fighter.hasFeature("champion-superior-critical", 14)).isFalse();
        assertThat(fighter.hasFeature("champion-superior-critical", 15)).isTrue();
        assertThat(fighter.hasFeature("monk-heightened-focus", 20)).isFalse();
        for (String slug : List.of("barbarian", "rogue", "monk", "wizard", "cleric", "bard", "sorcerer", "warlock", "druid")) {
            assertThat(source.classInfo(slug).featureLevels()).as(slug).isNotEmpty().doesNotContainKey(slug + "-fighting-style");
        }
    }

    /**
     * Who a heal or a buff may be cast on, and what an area does to a creature at 0 Hit Points, are rules the engine
     * and the turn policy quote from the seed. This holds each quotation against it.
     */
    @Test
    void theRulesTextOfHelpingOneselfAndOfTheFallenIsTheSeeds() throws Exception {
        Map<String, String> spells = Map.of(
                "cure-wounds", "A creature you touch regains a number of Hit Points",
                "healing-word", "A creature of your choice that you can see within range regains Hit Points",
                "bless", "You bless up to three creatures within range.",
                "haste", "Choose a willing creature that you can see within range.");
        try (java.sql.Connection conn = SeedDatabase.open()) {
            for (var spell : spells.entrySet()) {
                assertThat(text(conn, "SELECT spellDescription FROM Spell WHERE spellSlug = ?", spell.getKey())).as(spell.getKey())
                        .contains(spell.getValue());
            }
            assertThat(text(conn, "SELECT spellRange FROM Spell WHERE spellSlug = ?", "cure-wounds")).isEqualTo("Touch");
            assertThat(text(conn, "SELECT featureDescription FROM ClassFeature WHERE featureSlug = ?", "paladin-lay-on-hands"))
                    .contains("As a Bonus Action, you can touch a creature (which could be yourself)");
            assertThat(text(conn, "SELECT conditionDescription FROM Condition WHERE conditionSlug = ?", "unconscious"))
                    .contains("You automatically fail Strength and Dexterity saving throws.");
        }
    }

    /**
     * What Hypnotic Pattern does, what Divine Smite costs and when concentration ends for a creature that cannot act
     * are rules the engine quotes from the seed. This holds each quotation against it. (That a turn has one spell
     * slot, that a creature concentrates on one effect and how Quickened Spell works are not in the seed, and the
     * code says so where it quotes them.)
     */
    @Test
    void theRulesTextOfOneSpellAtATimeIsTheSeeds() throws Exception {
        try (java.sql.Connection conn = SeedDatabase.open()) {
            assertThat(text(conn, "SELECT spellDescription FROM Spell WHERE spellSlug = ?", "hypnotic-pattern"))
                    .contains("must succeed on a Wisdom saving throw or have the Charmed condition for the duration. While Charmed, the"
                            + " creature has the Incapacitated condition and a Speed of 0.")
                    .contains("The spell ends for an affected creature if it takes any damage or if someone else uses an action to shake"
                            + " the creature out of its stupor.");
            assertThat(text(conn, "SELECT spellCastingTime FROM Spell WHERE spellSlug = ?", "divine-smite"))
                    .isEqualTo("Bonus Action, which you take immediately after hitting a target with a Melee weapon or an Unarmed Strike");
            assertThat(text(conn, "SELECT spellDescription FROM Spell WHERE spellSlug = ?", "divine-smite"))
                    .contains("The damage increases by 1d8 if the target is a Fiend or an Undead.");
            assertThat(text(conn, "SELECT featureDescription FROM ClassFeature WHERE featureSlug = ?", "paladin-paladins-smite"))
                    .contains("you can cast it without expending a spell slot, but you must finish a Long Rest before you can cast it in"
                            + " this way again.");
            assertThat(text(conn, "SELECT spellDescription FROM Spell WHERE spellSlug = ?", "haste"))
                    .contains("When the spell ends, the target is Incapacitated and has a Speed of 0 until the end of its next turn");
            assertThat(text(conn, "SELECT conditionDescription FROM Condition WHERE conditionSlug = ?", "incapacitated"))
                    .contains("Your Concentration is broken.");
            assertThat(text(conn, "SELECT conditionDescription FROM Condition WHERE conditionSlug = ?", "unconscious"))
                    .contains("You have the Incapacitated and Prone conditions");
        }
    }

    /**
     * Steady Aim, the two marks and what rides on them, the spells whose attacks may go to several creatures and Vicious
     * Mockery are played as the seed has them. This holds each quotation against it. (That a creature may move between
     * its attacks, and the Disadvantage of a ranged attack beside an enemy, are not in the seed, and the code says so
     * where it quotes them.)
     */
    @Test
    void theRulesTextOfTheAttackActionIsTheSeeds() throws Exception {
        Map<String, String> features = Map.of(
                "rogue-steady-aim",
                "As a Bonus Action, you give yourself Advantage on your next attack roll on the current turn. You can use this feature only"
                        + " if you haven't moved during this turn, and after you use it, your Speed is 0 until the end of the current turn.",
                "ranger-favored-enemy", "You can cast it twice without expending a spell slot",
                "ranger-relentless-hunter", "Taking damage can't break your Concentration on Hunter's Mark.",
                "ranger-precise-hunter",
                "You have Advantage on attack rolls against the creature currently marked by your Hunter's Mark.");
        Map<String, List<String>> spells = Map.of(
                "hunters-mark", List.of(
                        "you deal an extra 1d6 Force damage to the target whenever you hit it with an attack roll.",
                        "If the target drops to 0 Hit Points before this spell ends, you can take a Bonus Action to move the mark to a new"
                                + " creature you can see within range."),
                "hex", List.of(
                        "you deal an extra 1d6 Necrotic damage to the target whenever you hit it with an attack roll.",
                        "If the target drops to 0 Hit Points before this spell ends, you can take a Bonus Action on a later turn to curse a"
                                + " new creature."),
                "vicious-mockery", List.of(
                        "The target must succeed on a Wisdom saving throw or take 1d6 Psychic damage and have Disadvantage on the next attack"
                                + " roll it makes before the end of its next turn.",
                        "The damage increases by 1d6 when you reach levels 5 (2d6), 11 (3d6), and 17 (4d6)."),
                "eldritch-blast", List.of("You can direct the beams at the same target or at different ones."),
                "scorching-ray", List.of("You can hurl them at one target within range or at several."));
        Map<String, String> levelTimeRangeAndConcentration = Map.of(
                "hunters-mark", "1|Bonus Action|90 feet|1",
                "hex", "1|Bonus Action|90 feet|1",
                "vicious-mockery", "0|Action|60 feet|0");
        try (java.sql.Connection conn = SeedDatabase.open()) {
            for (var feature : features.entrySet()) {
                assertThat(text(conn, "SELECT featureDescription FROM ClassFeature WHERE featureSlug = ?", feature.getKey()))
                        .as(feature.getKey()).contains(feature.getValue());
            }
            for (var spell : spells.entrySet()) {
                assertThat(text(conn, "SELECT spellDescription FROM Spell WHERE spellSlug = ?", spell.getKey())).as(spell.getKey())
                        .contains(spell.getValue());
            }
            for (var spell : levelTimeRangeAndConcentration.entrySet()) {
                assertThat(text(conn, "SELECT spellLevel || '|' || spellCastingTime || '|' || spellRange || '|' || spellConcentration"
                        + " FROM Spell WHERE spellSlug = ?", spell.getKey())).as(spell.getKey()).isEqualTo(spell.getValue());
            }
        }
    }

    /**
     * The numbers the builds take from the text of a feature or a feat are written in the code beside a quotation of
     * that text. This holds each quotation against the seed, so a changed text is noticed.
     */
    @Test
    void theRulesTextTheBuildsQuoteIsTheSeeds() throws Exception {
        Map<String, String> features = Map.of(
                "champion-improved-critical", "can score a Critical Hit on a roll of 19 or 20 on the d20",
                "champion-superior-critical", "can now score a Critical Hit on a roll of 18-20 on the d20",
                "champion-additional-fighting-style", "You gain another Fighting Style feat of your choice.",
                "monk-martial-arts", "Bonus Unarmed Strike. You can make an Unarmed Strike as a Bonus Action.",
                "monk-monks-focus", "Flurry of Blows. You can expend 1 Focus Point to make two Unarmed Strikes as a Bonus Action.",
                "monk-heightened-focus", "make three Unarmed Strikes with it instead of two",
                "draconic-sorcery-draconic-resilience", "your base Armor Class equals 10 plus your Dexterity and Charisma modifiers");
        Map<String, String> feats = Map.of(
                "Ability Score Improvement",
                "Increase one ability score of your choice by 2, or increase two ability scores of your choice by 1. This feat can't increase"
                        + " an ability score above 20.",
                "Archery", "You gain a +2 bonus to attack rolls you make with Ranged weapons.",
                "Defense", "While you're wearing Light, Medium, or Heavy armor, you gain a +1 bonus to Armor Class.",
                "Great Weapon Fighting",
                "When you roll damage for an attack you make with a Melee weapon that you are holding with two hands, you can treat any 1 or"
                        + " 2 on a damage die as a 3. The weapon must have the Two-Handed or Versatile property to gain this benefit.",
                "Two Weapon Fighting", "When you make an extra attack as a result of using a weapon that has the Light property");
        try (java.sql.Connection conn = SeedDatabase.open()) {
            for (var feature : features.entrySet()) {
                assertThat(text(conn, "SELECT featureDescription FROM ClassFeature WHERE featureSlug = ?", feature.getKey()))
                        .as(feature.getKey()).contains(feature.getValue());
            }
            for (var feat : feats.entrySet()) {
                assertThat(text(conn, "SELECT featDescription FROM Feat WHERE featName = ?", feat.getKey())).as(feat.getKey())
                        .contains(feat.getValue());
            }
            assertThat(text(conn, "SELECT spellDescription FROM Spell WHERE spellSlug = ?", "mage-armor"))
                    .contains("the target's base AC becomes 13 plus its Dexterity modifier");
            assertThat(text(conn, "SELECT spellLevel || ' ' || spellRange || ' ' || spellConcentration || ' ' || spellDescription"
                    + " FROM Spell WHERE spellSlug = ?", "starry-wisp"))
                    .startsWith("0 60 feet 0 ")
                    .contains("Make a ranged spell attack against the target. On a hit, the target takes 1d8 Radiant damage")
                    .contains("The damage increases by 1d8 when you reach levels 5 (2d8), 11 (3d8), and 17 (4d8).");
            assertThat(text(conn, "SELECT spellLevel || ' ' || spellRange || ' ' || spellConcentration || ' ' || spellDescription || ' '"
                    + " || spellHigherLevel FROM Spell WHERE spellSlug = ?", "mind-spike"))
                    .startsWith("2 120 feet 1 ")
                    .contains("The target makes a Wisdom saving throw, taking 3d8 Psychic damage on a failed save or half as much damage"
                            + " on a successful one.")
                    .contains("The damage increases by 1d8 for each spell slot level above 2.");
            // The fighting styles of the seed are these four; it has no Dueling.
            try (java.sql.Statement st = conn.createStatement();
                    java.sql.ResultSet rs = st.executeQuery("SELECT featName FROM Feat WHERE featCategory = 'fighting_style' ORDER BY featName")) {
                List<String> styles = new ArrayList<>();
                while (rs.next()) {
                    styles.add(rs.getString(1));
                }
                assertThat(styles).containsExactly("Archery", "Defense", "Great Weapon Fighting", "Two Weapon Fighting");
            }
        }
    }

    /** What Wild Shape costs, gives and takes away is played by its text. This holds each quotation in the code against the seed. */
    @Test
    void theRulesTextOfWildShapeIsTheSeeds() throws Exception {
        List<String> quoted = List.of(
                "As a Bonus Action, you shape-shift into a Beast form",
                "You stay in that form for a number of hours equal to half your Druid level or until you use Wild Shape again, have the"
                        + " Incapacitated condition, or die. You can also leave the form early as a Bonus Action.",
                "You regain one expended use when you finish a Short Rest, and you regain all expended uses when you finish a Long Rest.",
                "You gain additional uses when you reach certain Druid levels",
                "chosen from among Beast stat blocks that have a maximum Challenge Rating of 1/4 and that lack a Fly Speed",
                "you gain a number of Temporary Hit Points equal to your Druid level.",
                "Your game statistics are replaced by the Beast's stat block, but you retain your creature type; Hit Points; Hit Point Dice;"
                        + " Intelligence, Wisdom, and Charisma scores; class features; languages; and feats.",
                "If a skill or saving throw modifier in the Beast's stat block is higher than yours, use the one in the stat block.",
                "No Spellcasting. You can't cast spells, but shapeshifting doesn't break your Concentration or otherwise interfere with a"
                        + " spell you've already cast.");
        try (java.sql.Connection conn = SeedDatabase.open()) {
            assertThat(text(conn, "SELECT featureDescription FROM ClassFeature WHERE featureSlug = ?", "druid-wild-shape")).contains(quoted);
        }
    }

    /**
     * What a class gets back at a Short Rest beyond its own uses, and why two features that give something back are not built.
     * This holds each quotation in the code against the seed, with the level the feature comes at and the size of the Hit Dice.
     */
    @Test
    void theRulesTextOfTheRecoveriesIsTheSeeds() throws Exception {
        Map<String, List<String>> features = Map.of(
                "wizard-arcane-recovery", List.of("When you finish a Short Rest, you can choose expended spell slots to recover.",
                        "The spell slots can have a combined level equal to no more than half your Wizard level (round up), and none of the"
                                + " slots can be level 6 or higher.",
                        "Once you use this feature, you can't do so again until you finish a Long Rest."),
                "land-natural-recovery", List.of("In addition, when you finish a Short Rest, you can choose expended spell slots to recover."
                        + " The spell slots can have a combined level that is equal to or less than half your Druid level (round up), and none"
                        + " of them can be level 6+.",
                        "Once you recover spell slots with this feature, you can't do so again until you finish a Long Rest."),
                "sorcerer-sorcerous-restoration", List.of("When you finish a Short Rest, you can regain expended Sorcery Points, but no more"
                        + " than a number equal to half your Sorcerer level (round down). Once you use this feature, you can't do so again"
                        + " until you finish a Long Rest."),
                "warlock-magical-cunning", List.of("You can perform an esoteric rite for 1 minute. At the end of it, you regain expended Pact"
                        + " Magic spell slots but no more than a number equal to half your maximum (round up)."),
                "monk-uncanny-metabolism", List.of("When you roll Initiative, you can regain all expended Focus Points."));
        try (java.sql.Connection conn = SeedDatabase.open()) {
            for (var feature : features.entrySet()) {
                // two of the rows have a typographic apostrophe
                String text = text(conn, "SELECT featureDescription FROM ClassFeature WHERE featureSlug = ?", feature.getKey()).replace('\u2019', '\'');
                assertThat(text).as(feature.getKey()).contains(feature.getValue());
            }
        }
        assertThat(source.classInfo("wizard").featureLevels()).containsEntry("wizard-arcane-recovery", 1);
        assertThat(source.classInfo("druid").featureLevels()).containsEntry("land-natural-recovery", 6);
        assertThat(source.classInfo("sorcerer").featureLevels()).containsEntry("sorcerer-sorcerous-restoration", 5);
        assertThat(Stream.of("barbarian", "fighter", "bard", "sorcerer").map(slug -> source.classInfo(slug).hitDieSides()))
                .containsExactly(12, 10, 8, 6);
    }

    /**
     * The second weapon of a class stands on its line of starting equipment, and what a feature does for a weapon that is
     * thrown follows from the words of the feature. The code quotes both; this holds each quotation against the seed.
     */
    @Test
    void theRulesTextOfTheSecondWeaponIsTheSeeds() throws Exception {
        Map<String, List<String>> equipment = Map.of(
                "barbarian", List.of("Greataxe, 4 Handaxes, Explorer's Pack, and 15 GP"),
                "fighter", List.of("Chain Mail, Greatsword, Flail, 8 Javelins", "Studded Leather Armor, Scimitar, Shortsword, Longbow, 20 Arrows"),
                "monk", List.of("Spear, 5 Daggers"),
                "paladin", List.of("Chain Mail, Shield, Longsword, 6 Javelins"),
                "ranger", List.of("Studded Leather Armor, Scimitar, Shortsword, Longbow, 20 Arrows"),
                "rogue", List.of("Leather Armor, 2 Daggers, Shortsword, Shortbow, 20 Arrows"));
        Map<String, String> features = Map.of(
                "barbarian-rage", "When you make an attack using Strength",
                // the seed's text has the hyphen of the line it was copied from
                "barbarian-reckless-attack", "on at- tack rolls using Strength",
                "monk-martial-arts", "You can roll 1d6 in place of the normal damage of your Unarmed Strike or Monk weapons.",
                "monk-stunning-strike", "Once per turn when you hit a creature with a Monk weapon or an Unarmed Strike",
                "rogue-sneak-attack", "the attack uses a Finesse or a Ranged weapon");
        try (java.sql.Connection conn = SeedDatabase.open()) {
            for (var line : equipment.entrySet()) {
                assertThat(text(conn, "SELECT classStartingEquipmentText FROM Class WHERE classSlug = ?", line.getKey())).as(line.getKey())
                        .contains(line.getValue());
            }
            for (var feature : features.entrySet()) {
                assertThat(text(conn, "SELECT featureDescription FROM ClassFeature WHERE featureSlug = ?", feature.getKey()))
                        .as(feature.getKey()).contains(feature.getValue());
            }
            assertThat(text(conn, "SELECT weaponPropertyDescription FROM WeaponProperty WHERE weaponPropertyName = ?", "Thrown"))
                    .contains("you can throw the weapon to make a ranged attack, and you can draw that weapon as part of the attack")
                    .contains("If the weapon is a Melee weapon, use the same ability modifier for the attack and damage rolls that you use for"
                            + " a melee attack with that weapon.");
        }
    }

    /**
     * What a failed saving throw, an attack roll that missed or a hit still brings some classes, what two of them roll Initiative
     * and deal damage by, and the Reactions that take damage off a blow. This holds each quotation in the code and in
     * docs/hero-play.md against the seed.
     */
    @Test
    void theRulesTextOfSavesMissesAndBlowsIsTheSeeds() throws Exception {
        Map<String, List<String>> features = Map.of(
                "fighter-indomitable", List.of("If you fail a saving throw, you can reroll it with a bonus equal to your Fighter level."
                        + " You must use the new roll, and you can't use this feature again until you finish a Long Rest.",
                        "You can use this feature twice before a Long Rest starting at level 13 and three times before a Long Rest starting"
                                + " at level 17."),
                "monk-disciplined-survivor", List.of("Your physical and mental discipline grant you proficiency in all saving throws.",
                        "Additionally, whenever you make a saving throw and fail, you can expend 1 Focus Point to reroll it, and you must use"
                                + " the new roll."),
                "fighter-studied-attacks", List.of("If you make an attack roll against a creature and miss, you have Advantage on your next"
                        + " attack roll against that creature before the end of your next turn."),
                "monk-stunning-strike", List.of("On a successful save, the target's Speed is halved until the start of your next turn, and"
                        + " the next attack roll made against the target before then has Advantage."),
                // the seed's text has the hyphen of the line it was copied from
                "barbarian-feral-instinct", List.of("Your instincts are so honed that you have Advan- tage on Initiative rolls."),
                "champion-remarkable-athlete", List.of("you have Advantage on Initiative rolls and Strength (Athletics) checks."),
                "monk-empowered-strikes", List.of("Whenever you deal damage with your Unarmed Strike, it can deal your choice of Force"
                        + " damage or its normal damage type."),
                "rogue-uncanny-dodge", List.of("When an attacker that you can see hits you with an attack roll, you can take a Reaction to"
                        + " halve the attack's damage against you (round down)."),
                "monk-deflect-attacks", List.of("When an attack roll hits you and its damage includes Bludgeoning, Piercing, or Slashing"
                        + " damage, you can take a Reaction to reduce the attack's total damage against you. The reduction equals 1d10 plus"
                        + " your Dexterity modifier and Monk level."),
                "monk-deflect-energy", List.of("You can now use your Deflect Attacks feature against attacks that deal any damage type"));
        try (java.sql.Connection conn = SeedDatabase.open()) {
            for (var feature : features.entrySet()) {
                assertThat(text(conn, "SELECT featureDescription FROM ClassFeature WHERE featureSlug = ?", feature.getKey()))
                        .as(feature.getKey()).contains(feature.getValue());
            }
            // the die of it counts on a death save too
            assertThat(text(conn, "SELECT spellDescription FROM Spell WHERE spellSlug = ?", "bless"))
                    .contains("Whenever a target makes an attack roll or a saving throw before the spell ends");
        }
    }

    /**
     * The scenario libraries are sized by the 2024 "XP Budget per Character". The seed declares that table and has no
     * rows for it, so the simulator keeps its own copy, that of the SRD 5.2.1 ({@code XpBudget} in the domain). The day
     * a synced seed has the rows this test fails: read them through the content source then, compare them with
     * {@code XpBudget}, and delete its table, so that no budget is read from two places.
     */
    @Test
    void theSeedDeclaresTheEncounterBudgetTableAndHasNoRowsForIt() throws Exception {
        try (java.sql.Connection conn = SeedDatabase.open();
                java.sql.Statement st = conn.createStatement();
                java.sql.ResultSet rs = st.executeQuery("SELECT COUNT(*), COUNT(xpLow), COUNT(xpModerate), COUNT(xpHigh) FROM EncounterXpBudget")) {
            assertThat(rs.next()).isTrue();
            assertThat(rs.getInt(1)).as("rows of EncounterXpBudget in the seed: see the Javadoc of this test").isZero();
        }
    }

    private static String text(java.sql.Connection conn, String sql, String key) throws java.sql.SQLException {
        try (java.sql.PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, key);
            try (java.sql.ResultSet rs = ps.executeQuery()) {
                assertThat(rs.next()).as(key).isTrue();
                return rs.getString(1);
            }
        }
    }

    @Test
    void barbarianProgressionAtLevelThreeComesFromTheSeeds() {
        BuildProgression p = source.progression("barbarian", 3);
        assertThat(p.rageUses()).isEqualTo(3);
        assertThat(p.rageDamageBonus()).isEqualTo(2);
        assertThat(p.extraAttacks()).isZero(); // no Extra Attack until level 5
    }

    /** The monk's table: "Unarmored Movement Bonus". No other class has such a column. */
    @Test
    void theMonksUnarmoredMovementComesFromItsTable() {
        assertThat(source.progression("monk", 1).unarmoredMovementFt()).isZero();
        assertThat(source.progression("monk", 3).unarmoredMovementFt()).isEqualTo(10);
        assertThat(source.progression("monk", 6).unarmoredMovementFt()).isEqualTo(15);
        assertThat(source.progression("monk", 11).unarmoredMovementFt()).isEqualTo(20);
        assertThat(source.progression("monk", 17).unarmoredMovementFt()).isEqualTo(25);
        assertThat(source.progression("rogue", 17).unarmoredMovementFt()).isZero();
        assertThat(source.classInfo("barbarian").featureLevels()).containsEntry("barbarian-fast-movement", 5);
        assertThat(source.classInfo("ranger").featureLevels()).containsEntry("ranger-roving", 6);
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
        assertThat(want.size()).isEqualTo(342);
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
