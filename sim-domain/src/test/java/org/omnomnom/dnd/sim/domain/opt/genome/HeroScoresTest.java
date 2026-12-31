package org.omnomnom.dnd.sim.domain.opt.genome;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.omnomnom.dnd.sim.adapter.out.content.SqliteContentSource;
import org.omnomnom.dnd.sim.domain.combat.AttackProfile;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.content.build.AbilityProgression;
import org.omnomnom.dnd.sim.domain.content.build.Fillers;
import org.omnomnom.dnd.sim.domain.content.build.Role;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterCatalog;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Cell;

/**
 * Every hero, evolved or filler, has the scores its background and its levels give it, and every number that is
 * derived from a score follows them. The expected numbers are worked out by hand in the comments.
 */
class HeroScoresTest {

    private static final int[] LEVELS = {3, 5, 11, 17};

    static final Map<Integer, MartialCatalog> CATALOGS = new LinkedHashMap<>();
    static final Map<Integer, Map<Role, Fillers.Filler>> FILLERS = new LinkedHashMap<>();
    static final Map<String, List<Integer>> FEAT_LEVELS = new LinkedHashMap<>();

    @BeforeAll
    static void open() {
        try (SqliteContentSource source = SqliteContentSource.open()) {
            MonsterCatalog monsters = MonsterCatalog.load(source);
            for (int level : LEVELS) {
                CATALOGS.put(level, MartialCatalog.load(source, monsters, level));
                FILLERS.put(level, Fillers.load(source, level));
            }
            for (BuildClass c : BuildClass.ALL_CLASSES) {
                FEAT_LEVELS.put(c.code(), source.classInfo(c.code()).featLevels());
            }
        }
    }

    private static Combatant hero(BuildClass c, List<Integer> assignment, String weapon, String armor, boolean shield, boolean twoHanded,
            int level) {
        MartialCatalog catalog = CATALOGS.get(level);
        return Genomes.build(Genomes.repair(new Genome(c, assignment, weapon, armor, shield, twoHanded, null), catalog), catalog, "hero");
    }

    private static AttackProfile weapon(Combatant c) {
        return c.attacks().get(0);
    }

    @Test
    void everyEvolvedHeroHasTheScoresOfItsBackgroundAndLevels() {
        List<Integer> assignment = List.of(2, 0, 1, 5, 3, 4);
        AbilityScores base = Genomes.abilitiesFrom(assignment);
        for (int level : LEVELS) {
            for (BuildClass c : BuildClass.ALL_CLASSES) {
                MartialCatalog catalog = CATALOGS.get(level);
                Genome g = Genomes.repair(new Genome(c, assignment, "Rapier", null, false, false, null), catalog);
                AbilityScores expected = AbilityProgression.at(base, FEAT_LEVELS.get(c.code()), level);
                assertThat(Genomes.build(g, catalog, "hero").abilities()).as("%s at level %d", c.code(), level).isEqualTo(expected);
                assertThat(Genomes.abilitiesAt(g, catalog)).isEqualTo(expected);
                assertThat(expected).isNotEqualTo(base);
            }
        }
    }

    @Test
    void everyFillerHasTheScoresOfItsBackgroundAndLevels() {
        Map<Role, AbilityScores> base = Map.of(
                Role.TANK, AbilityScores.of(15, 13, 14, 10, 12, 8),
                Role.SUSTAINED_DPS, AbilityScores.of(10, 15, 14, 8, 13, 12),
                Role.BURST, AbilityScores.of(10, 15, 13, 12, 14, 8),
                Role.HEALER, AbilityScores.of(13, 10, 14, 8, 15, 12),
                Role.CONTROLLER, AbilityScores.of(8, 13, 14, 15, 12, 10),
                Role.BUFFER, AbilityScores.of(8, 14, 13, 10, 12, 15));
        Map<Role, String> classOf = Map.of(Role.TANK, "fighter", Role.SUSTAINED_DPS, "ranger", Role.BURST, "rogue", Role.HEALER, "cleric",
                Role.CONTROLLER, "wizard", Role.BUFFER, "bard");
        // Each is the standard array: the wizard's used to hold 14 twice and no 13.
        for (AbilityScores scores : base.values()) {
            assertThat(Arrays.stream(Ability.values()).map(scores::get).sorted().toList()).containsExactly(8, 10, 12, 13, 14, 15);
        }
        for (int level : LEVELS) {
            for (Role role : Role.values()) {
                assertThat(FILLERS.get(level).get(role).classSlug()).isEqualTo(classOf.get(role));
                Combatant filler = FILLERS.get(level).get(role).make("f", Side.PARTY, new Cell(0, 0));
                assertThat(filler.abilities()).as("%s at level %d", role.code(), level)
                        .isEqualTo(AbilityProgression.at(base.get(role), FEAT_LEVELS.get(classOf.get(role)), level));
            }
        }
        // The tank at level 17: Strength 15 +2 (background) +2 (level 4) +1 (level 6) = 20; Constitution 14 +1 +1 (6) +2 (8) +2 (12) =
        // 20; Dexterity 13 +2 (14) +2 (16) = 17.
        assertThat(FILLERS.get(17).get(Role.TANK).make("f", Side.PARTY, new Cell(0, 0)).abilities())
                .isEqualTo(AbilityScores.of(20, 17, 20, 10, 12, 8));
    }

    /** Strength 15, Constitution 14, Dexterity 13: at level 17 a fighter has 20, 20 and 17 (six feats). */
    @Test
    void aFightersAttackDamageHitPointsAndSavesFollowItsScores() {
        Combatant fighter = hero(BuildClass.FIGHTER, List.of(0, 2, 1, 5, 3, 4), "Greatsword", "Chain Mail", false, true, 17);
        assertThat(fighter.abilities()).isEqualTo(AbilityScores.of(20, 17, 20, 8, 12, 10));
        // Attack: Strength +5, proficiency +6. Damage: 2d6 + 5.
        assertThat(weapon(fighter).attackBonus()).isEqualTo(11);
        assertThat(weapon(fighter).damage()).isEqualTo(Dice.of(2, 6, 5));
        // Hit Points: 10 + 5 at level 1, then 16 levels of 6 + 5: the Constitution of level 17 counts for every level.
        assertThat(fighter.maxHp()).isEqualTo(15 + 16 * 11);
        // Saves: Strength and Constitution are proficient (+5 +6), Dexterity is not (+3).
        assertThat(fighter.saveBonus(Ability.STR)).isEqualTo(11);
        assertThat(fighter.saveBonus(Ability.CON)).isEqualTo(11);
        assertThat(fighter.saveBonus(Ability.DEX)).isEqualTo(3);
        // Initiative is rolled with the Dexterity modifier the combatant has.
        assertThat(fighter.abilityMod(Ability.DEX)).isEqualTo(3);
    }

    /** At level 3 nothing but the background has been added: Strength 17, Constitution 15. */
    @Test
    void atLevelThreeOnlyTheBackgroundCounts() {
        Combatant fighter = hero(BuildClass.FIGHTER, List.of(0, 2, 1, 5, 3, 4), "Greatsword", "Chain Mail", false, true, 3);
        assertThat(fighter.abilities()).isEqualTo(AbilityScores.of(17, 13, 15, 8, 12, 10));
        assertThat(weapon(fighter).attackBonus()).isEqualTo(3 + 2);
        assertThat(weapon(fighter).damage()).isEqualTo(Dice.of(2, 6, 3));
        assertThat(fighter.maxHp()).isEqualTo(10 + 2 + 2 * (6 + 2));
    }

    /** Intelligence 15, Constitution 14: at level 5 a wizard has 19 and 15 (one feat). */
    @Test
    void aCastersSaveDcSpellAttackAndHitPointsFollowItsScores() {
        Combatant wizard = hero(BuildClass.WIZARD, List.of(5, 2, 1, 0, 3, 4), "Rapier", null, false, false, 5);
        assertThat(wizard.abilities()).isEqualTo(AbilityScores.of(8, 13, 15, 19, 12, 10));
        assertThat(wizard.spellSaveDc()).isEqualTo(8 + 3 + 4);
        assertThat(wizard.spellAttackBonus()).isEqualTo(3 + 4);
        assertThat(wizard.maxHp()).isEqualTo(6 + 2 + 4 * (4 + 2));
        assertThat(wizard.saveBonus(Ability.INT)).isEqualTo(4 + 3);
    }

    /** Unarmored Defense reads the raised scores: barbarian 10 + Dexterity + Constitution, monk 10 + Dexterity + Wisdom. */
    @Test
    void unarmoredDefenseFollowsTheScores() {
        // Strength 15, Constitution 14, Dexterity 13: at level 11 (feats at 4 and 8) 20, 16 and 13.
        Combatant barbarian = hero(BuildClass.BARBARIAN, List.of(0, 2, 1, 5, 3, 4), "Greataxe", null, false, true, 11);
        assertThat(barbarian.abilities()).isEqualTo(AbilityScores.of(20, 13, 16, 8, 12, 10));
        assertThat(barbarian.ac()).isEqualTo(10 + 1 + 3);
        assertThat(barbarian.maxHp()).isEqualTo(12 + 3 + 10 * (7 + 3));
        // Dexterity 15, Wisdom 14: at level 11 they are 20 and 16.
        Combatant monk = hero(BuildClass.MONK, List.of(3, 0, 2, 4, 1, 5), "Rapier", null, false, false, 11);
        assertThat(monk.abilities()).isEqualTo(AbilityScores.of(12, 20, 13, 10, 16, 8));
        assertThat(monk.ac()).isEqualTo(10 + 5 + 3);
        assertThat(weapon(monk).attackBonus()).isEqualTo(5 + 4);
        assertThat(monk.maxHp()).isEqualTo(8 + 1 + 10 * (5 + 1));
    }

    /** Armor adds the Dexterity modifier of the raised score, up to the armor's cap. */
    @Test
    void armorClassFollowsDexterityAndItsCaps() {
        // Dexterity 15: at level 11 it is 20 (+5). Studded leather adds all of it; a breastplate no more than 2. The
        // ranger's style, with none chosen, is Defense: 1 more in any armor.
        List<Integer> dexFirst = List.of(3, 0, 1, 4, 2, 5);
        assertThat(hero(BuildClass.RANGER, dexFirst, "Longbow", "Studded Leather Armor", false, true, 11).ac()).isEqualTo(12 + 5 + 1);
        assertThat(hero(BuildClass.RANGER, dexFirst, "Longbow", "Breastplate", false, true, 11).ac()).isEqualTo(14 + 2 + 1);
        assertThat(hero(BuildClass.RANGER, dexFirst, "Longbow", "Studded Leather Armor", false, true, 3).ac()).isEqualTo(12 + 3 + 1);
        // A rogue has no style: the armor and the Dexterity alone.
        assertThat(hero(BuildClass.ROGUE, dexFirst, "Rapier", "Studded Leather Armor", false, false, 11).ac()).isEqualTo(12 + 5);
    }

    /** A paladin's spell save DC and its aura read Charisma: 14 +1 (background) +1 (level 8) +2 (12) +2 (16) = 20 at level 17. */
    @Test
    void aPaladinsCharismaFollows() {
        Combatant paladin = hero(BuildClass.PALADIN, List.of(0, 4, 2, 5, 3, 1), "Longsword", "Chain Mail", true, false, 17);
        assertThat(paladin.abilities()).isEqualTo(AbilityScores.of(20, 10, 13, 8, 12, 20));
        assertThat(paladin.spellSaveDc()).isEqualTo(8 + 6 + 5);
        assertThat(paladin.abilityMod(Ability.CHA)).isEqualTo(5);
    }
}
