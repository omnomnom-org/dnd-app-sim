package org.omnomnom.dnd.sim.domain.content.build;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.omnomnom.dnd.sim.domain.combat.AttackKind;
import org.omnomnom.dnd.sim.domain.combat.AttackProfile;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.Feature;
import org.omnomnom.dnd.sim.domain.combat.ResourceIds;
import org.omnomnom.dnd.sim.domain.combat.spell.Spell;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellcastingSpec;
import org.omnomnom.dnd.sim.domain.content.BuildProgression;
import org.omnomnom.dnd.sim.domain.content.ClassInfo;
import org.omnomnom.dnd.sim.domain.content.ClassTraining;
import org.omnomnom.dnd.sim.domain.content.equipment.ArmorInfo;
import org.omnomnom.dnd.sim.domain.content.equipment.WeaponInfo;
import org.omnomnom.dnd.sim.domain.content.equipment.WeaponProperty;
import org.omnomnom.dnd.sim.domain.content.feature.CunningActionFeature;
import org.omnomnom.dnd.sim.domain.content.spell.SpellCatalog;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.dice.Dice;

/** Port of {@code sim/src/content/character.spec.ts}. */
class CharacterCompilerTest {

    /** A fighter with the levels the seed gives the Champion's two critical-hit features. */
    static final ClassInfo FIGHTER = new ClassInfo("fighter", 10, List.of(Ability.STR, Ability.CON), List.of(), ClassTraining.EVERYTHING,
            Map.of("champion-improved-critical", 3, "champion-superior-critical", 15));
    /** The same with the Champion's second Fighting Style at level 7. */
    static final ClassInfo CHAMPION = new ClassInfo("fighter", 10, List.of(Ability.STR, Ability.CON), List.of(), ClassTraining.EVERYTHING,
            Map.of("champion-improved-critical", 3, "champion-superior-critical", 15, "champion-additional-fighting-style", 7));
    static final WeaponInfo GREATSWORD = weapon("Greatsword", AttackKind.MELEE, 2, 6, DamageType.SLASHING, null, null, null, null,
            WeaponProperty.HEAVY, WeaponProperty.TWO_HANDED);
    static final ClassInfo BARBARIAN = new ClassInfo("barbarian", 12, List.of(Ability.STR, Ability.CON), List.of(), ClassTraining.EVERYTHING,
            Map.of("barbarian-reckless-attack", 2));
    /** A paladin and a monk with the levels the seed gives the features these tests look for. */
    static final ClassInfo PALADIN = new ClassInfo("paladin", 10, List.of(Ability.WIS, Ability.CHA), List.of(), ClassTraining.EVERYTHING,
            Map.of("paladin-paladins-smite", 2, "paladin-aura-of-protection", 6));
    static final ClassInfo MONK = new ClassInfo("monk", 8, List.of(Ability.STR, Ability.DEX), List.of(), ClassTraining.EVERYTHING,
            Map.of("monk-monks-focus", 2, "monk-stunning-strike", 5));
    static final ClassInfo ROGUE = new ClassInfo("rogue", 8, List.of(Ability.DEX, Ability.INT));

    private static WeaponInfo weapon(String name, AttackKind range, int count, int sides, DamageType type,
            Integer versatileCount, Integer versatileSides, Integer rangeNormal, Integer rangeLong, WeaponProperty... props) {
        var set = EnumSet.noneOf(WeaponProperty.class);
        set.addAll(List.of(props));
        return new WeaponInfo(name, WeaponInfo.Category.MARTIAL, range, count, sides, type, set, versatileCount,
                versatileSides, rangeNormal, rangeLong);
    }

    static final WeaponInfo LONGSWORD = weapon("Longsword", AttackKind.MELEE, 1, 8, DamageType.SLASHING, 1, 10, null, null,
            WeaponProperty.VERSATILE);
    static final WeaponInfo GREATAXE = weapon("Greataxe", AttackKind.MELEE, 1, 12, DamageType.SLASHING, null, null, null, null,
            WeaponProperty.HEAVY, WeaponProperty.TWO_HANDED);
    static final WeaponInfo RAPIER = weapon("Rapier", AttackKind.MELEE, 1, 8, DamageType.PIERCING, null, null, null, null,
            WeaponProperty.FINESSE);
    static final WeaponInfo LONGBOW = weapon("Longbow", AttackKind.RANGED, 1, 8, DamageType.PIERCING, null, null, 150, 600,
            WeaponProperty.HEAVY, WeaponProperty.TWO_HANDED, WeaponProperty.AMMUNITION, WeaponProperty.RANGE);

    static final ArmorInfo CHAIN_MAIL = new ArmorInfo("Chain Mail", ArmorInfo.Category.HEAVY, 16, false, 0);
    static final ArmorInfo STUDDED = new ArmorInfo("Studded Leather", ArmorInfo.Category.LIGHT, 12, true, null);
    static final ArmorInfo BREASTPLATE = new ArmorInfo("Breastplate", ArmorInfo.Category.MEDIUM, 14, true, 2);

    private static BuildSpec.Builder base() {
        return BuildSpec.builder("T", FIGHTER, 3, AbilityScores.of(16, 14, 14, 10, 10, 10), LONGSWORD);
    }

    // ---- maxHitPoints --------------------------------------------------------------------------

    @Test
    void levelOneIsMaxDiePlusCon() {
        assertThat(CharacterCompiler.maxHitPoints(10, 1, 2)).isEqualTo(12);
    }

    @Test
    void hitPointsAcrossClassesAtLevelThree() {
        assertThat(CharacterCompiler.maxHitPoints(10, 3, 2)).isEqualTo(28); // 10 + 2 + 2*(6+2)
        assertThat(CharacterCompiler.maxHitPoints(12, 3, 3)).isEqualTo(35); // 12 + 3 + 2*(7+3)
        assertThat(CharacterCompiler.maxHitPoints(8, 3, 1)).isEqualTo(21); // 8 + 1 + 2*(5+1)
    }

    @Test
    void eachLevelAddsAtLeastOneEvenWithAHugeConPenalty() {
        // level 1: 6 - 5 = 1, then +1 and +1
        assertThat(CharacterCompiler.maxHitPoints(6, 3, -5)).isEqualTo(3);
    }

    @Test
    void rejectsLevelsBelowOne() {
        assertThatThrownBy(() -> CharacterCompiler.maxHitPoints(10, 0, 0)).isInstanceOf(IllegalArgumentException.class);
    }

    // ---- armorClass ----------------------------------------------------------------------------

    @Test
    void heavyArmorIgnoresDex() {
        assertThat(CharacterCompiler.armorClass(base().armor(CHAIN_MAIL).build())).isEqualTo(16);
    }

    @Test
    void lightArmorAddsFullDex() {
        BuildSpec s = BuildSpec.builder("T", FIGHTER, 3, AbilityScores.of(10, 16, 14, 10, 10, 10), LONGSWORD).armor(STUDDED).build();
        assertThat(CharacterCompiler.armorClass(s)).isEqualTo(15); // 12 + 3
    }

    @Test
    void mediumArmorCapsDexAtTwo() {
        BuildSpec s = BuildSpec.builder("T", FIGHTER, 3, AbilityScores.of(10, 18, 14, 10, 10, 10), LONGSWORD).armor(BREASTPLATE).build();
        assertThat(CharacterCompiler.armorClass(s)).isEqualTo(16); // 14 + 2
    }

    @Test
    void shieldAndDefenseStyleStackWithArmor() {
        BuildSpec s = base().armor(CHAIN_MAIL).shield(true).fightingStyle(FightingStyle.DEFENSE).build();
        assertThat(CharacterCompiler.armorClass(s)).isEqualTo(16 + 2 + 1);
    }

    @Test
    void defenseStyleDoesNotApplyWithoutArmor() {
        BuildSpec s = BuildSpec.builder("T", FIGHTER, 3, AbilityScores.of(16, 14, 16, 10, 10, 10), LONGSWORD)
                .unarmoredDefense(UnarmoredDefense.BARBARIAN).fightingStyle(FightingStyle.DEFENSE).build();
        assertThat(CharacterCompiler.armorClass(s)).isEqualTo(10 + 2 + 3);
    }

    @Test
    void barbarianUnarmoredDefenseIsTenPlusDexPlusConShieldAllowed() {
        BuildSpec s = BuildSpec.builder("T", BARBARIAN, 3, AbilityScores.of(16, 14, 16, 10, 10, 10), LONGSWORD)
                .unarmoredDefense(UnarmoredDefense.BARBARIAN).shield(true).build();
        assertThat(CharacterCompiler.armorClass(s)).isEqualTo(10 + 2 + 3 + 2);
    }

    @Test
    void monkUnarmoredDefenseUsesWisdom() {
        BuildSpec s = BuildSpec.builder("T", FIGHTER, 3, AbilityScores.of(10, 16, 10, 10, 14, 10), LONGSWORD)
                .unarmoredDefense(UnarmoredDefense.MONK).build();
        assertThat(CharacterCompiler.armorClass(s)).isEqualTo(10 + 3 + 2);
    }

    // ---- weaponAbility / weaponAttack ----------------------------------------------------------

    @Test
    void meleeUsesStrAndFinessePicksTheBetterOfStrDex() {
        assertThat(CharacterCompiler.weaponAbility(base().build())).isEqualTo(Ability.STR);
        assertThat(CharacterCompiler.weaponAbility(
                BuildSpec.builder("T", FIGHTER, 3, AbilityScores.of(10, 16, 14, 10, 10, 10), RAPIER).build())).isEqualTo(Ability.DEX);
        assertThat(CharacterCompiler.weaponAbility(
                BuildSpec.builder("T", FIGHTER, 3, AbilityScores.of(18, 12, 14, 10, 10, 10), RAPIER).build())).isEqualTo(Ability.STR);
    }

    @Test
    void rangedUsesDex() {
        BuildSpec s = BuildSpec.builder("T", FIGHTER, 3, AbilityScores.of(16, 14, 14, 10, 10, 10), LONGBOW).build();
        assertThat(CharacterCompiler.weaponAbility(s)).isEqualTo(Ability.DEX);
    }

    @Test
    void fighterLevelThreeLongsword() {
        var a = CharacterCompiler.weaponAttack(base().build());
        assertThat(a.attackBonus()).isEqualTo(3 + 2); // Str +3, prof +2
        assertThat(a.damage().mean()).isEqualTo(4.5 + 3); // 1d8 + 3
        assertThat(a.critRange()).isEqualTo(20);
        assertThat(a.reachFt()).isEqualTo(5);
    }

    @Test
    void twoHandedVersatileUsesTheVersatileDie() {
        var a = CharacterCompiler.weaponAttack(base().twoHanded(true).build());
        assertThat(a.damage()).isEqualTo(Dice.of(1, 10, 3));
    }

    @Test
    void archeryAddsTwoOnlyToRangedAttacks() {
        BuildSpec ranged = BuildSpec.builder("T", FIGHTER, 3, AbilityScores.of(16, 14, 14, 10, 10, 10), LONGBOW)
                .fightingStyle(FightingStyle.ARCHERY).build();
        var r = CharacterCompiler.weaponAttack(ranged);
        assertThat(r.attackBonus()).isEqualTo(2 + 2 + 2); // Dex +2, prof +2, archery +2
        assertThat(r.rangeFt()).isEqualTo(150);
        assertThat(r.rangeLongFt()).isEqualTo(600);
        assertThat(r.reachFt()).isNull();
        var m = CharacterCompiler.weaponAttack(base().fightingStyle(FightingStyle.ARCHERY).build());
        assertThat(m.attackBonus()).isEqualTo(3 + 2);
    }

    // ---- the second weapon ----------------------------------------------------------------------

    static final WeaponInfo JAVELIN = weapon("Javelin", AttackKind.MELEE, 1, 6, DamageType.PIERCING, null, null, 30, 120, WeaponProperty.THROWN);
    static final WeaponInfo DAGGER = weapon("Dagger", AttackKind.MELEE, 1, 4, DamageType.PIERCING, null, null, 20, 60,
            WeaponProperty.FINESSE, WeaponProperty.LIGHT, WeaponProperty.THROWN);
    static final WeaponInfo SHORTSWORD = weapon("Shortsword", AttackKind.MELEE, 1, 6, DamageType.PIERCING, null, null, null, null,
            WeaponProperty.FINESSE, WeaponProperty.LIGHT);

    private static AttackProfile second(BuildSpec.Builder spec, WeaponInfo weapon, boolean thrown) {
        List<AttackProfile> attacks = CharacterCompiler.compile(spec.secondWeapon(new SecondWeapon(weapon, thrown)).build()).activeAttacks();
        assertThat(attacks).hasSize(2);
        assertThat(attacks.get(0)).as("the main weapon comes first and is as it was").isEqualTo(CharacterCompiler.weaponAttack(spec.build()));
        assertThat(attacks.get(0).isInHand()).isTrue();
        return attacks.get(1);
    }

    @Test
    void aBuildWithoutASecondWeaponHasOneAttack() {
        assertThat(CharacterCompiler.compile(base().build()).activeAttacks()).containsExactly(CharacterCompiler.weaponAttack(base().build()));
    }

    /** "If the weapon is a Melee weapon, use the same ability modifier for the attack and damage rolls that you use for a melee attack". */
    @Test
    void aThrownWeaponIsARangedAttackWithTheAbilityOfAMeleeOne() {
        AttackProfile javelin = second(base(), JAVELIN, true);
        assertThat(javelin.kind()).isEqualTo(AttackKind.RANGED);
        assertThat(javelin.reachFt()).isNull();
        assertThat(javelin.rangeFt()).isEqualTo(30);
        assertThat(javelin.rangeLongFt()).isEqualTo(120);
        assertThat(javelin.attackBonus()).isEqualTo(3 + 2); // Str +3, prof +2
        assertThat(javelin.damage()).isEqualTo(Dice.of(1, 6, 3));
        assertThat(javelin.usesStrength()).isTrue();
        assertThat(javelin.isMeleeWeapon()).isTrue();
        assertThat(javelin.isInHand()).isFalse();
        // a dagger has the better of the two, which here is Dexterity
        AttackProfile dagger = second(BuildSpec.builder("T", ROGUE, 3, AbilityScores.of(10, 18, 14, 10, 10, 10), RAPIER), DAGGER, true);
        assertThat(dagger.damage()).isEqualTo(Dice.of(1, 4, 4));
        assertThat(dagger.usesStrength()).isFalse();
        assertThat(dagger.finesse()).isTrue();
    }

    @Test
    void theBladeAnArcherCarriesIsAMeleeAttackThatIsNotInHand() {
        AttackProfile blade = second(BuildSpec.builder("T", FIGHTER, 3, AbilityScores.of(10, 16, 14, 10, 10, 10), LONGBOW), SHORTSWORD, false);
        assertThat(blade.kind()).isEqualTo(AttackKind.MELEE);
        assertThat(blade.reachFt()).isEqualTo(5);
        assertThat(blade.rangeFt()).isNull();
        assertThat(blade.attackBonus()).isEqualTo(3 + 2);
        assertThat(blade.isInHand()).isFalse();
    }

    /** "+2 bonus to attack rolls you make with Ranged weapons": an archer's bow has it; its blade and what it throws have not. */
    @Test
    void archeryReachesABowAndNoThrownWeapon() {
        AbilityScores scores = AbilityScores.of(16, 16, 14, 10, 10, 10);
        BuildSpec.Builder archer = BuildSpec.builder("T", FIGHTER, 3, scores, LONGBOW).fightingStyle(FightingStyle.ARCHERY);
        assertThat(CharacterCompiler.weaponAttack(archer.build()).attackBonus()).isEqualTo(3 + 2 + 2);
        assertThat(second(archer, JAVELIN, true).attackBonus()).isEqualTo(3 + 2);
        assertThat(second(archer, SHORTSWORD, false).attackBonus()).isEqualTo(3 + 2);
        assertThat(second(archer, LONGBOW, false).attackBonus()).as("a second bow").isEqualTo(3 + 2 + 2);
    }

    /** The Champion's critical range is for every weapon; the dice of two hands are for the weapon held in them. */
    @Test
    void theSecondWeaponCritsLikeTheFirstAndIsHeldInOneHand() {
        AttackProfile longsword = second(BuildSpec.builder("T", FIGHTER, 3, AbilityScores.of(16, 14, 14, 10, 10, 10), GREATSWORD)
                .subclass("champion").twoHanded(true), LONGSWORD, false);
        assertThat(longsword.critRange()).isEqualTo(19);
        assertThat(longsword.damage()).isEqualTo(Dice.of(1, 8, 3));
    }

    /** A class proficient with simple weapons only: it has its bonus with the javelin and not with the longsword beside it. */
    @Test
    void proficiencyIsAskedForEachWeaponAlone() {
        ClassTraining simpleOnly = new ClassTraining(Set.of(), Set.of(WeaponInfo.Category.SIMPLE), Set.of());
        ClassInfo farmer = new ClassInfo("farmer", 8, List.of(), List.of(), simpleOnly, Map.of());
        WeaponInfo simpleJavelin = new WeaponInfo("Javelin", WeaponInfo.Category.SIMPLE, AttackKind.MELEE, 1, 6, DamageType.PIERCING,
                EnumSet.of(WeaponProperty.THROWN), null, null, 30, 120);
        BuildSpec.Builder spec = BuildSpec.builder("T", farmer, 3, AbilityScores.of(16, 10, 14, 10, 10, 10), LONGSWORD);
        assertThat(second(spec, simpleJavelin, true).attackBonus()).isEqualTo(3 + 2);
        assertThat(CharacterCompiler.weaponAttack(spec.build()).attackBonus()).isEqualTo(3);
    }

    @Test
    void reachWeaponsReachTenFeet() {
        WeaponInfo glaive = weapon("Glaive", AttackKind.MELEE, 1, 10, DamageType.SLASHING, null, null, null, null,
                WeaponProperty.REACH, WeaponProperty.HEAVY);
        var a = CharacterCompiler.weaponAttack(BuildSpec.builder("T", FIGHTER, 3, AbilityScores.allTens(), glaive).build());
        assertThat(a.reachFt()).isEqualTo(10);
    }

    @Test
    void championGetsANineteenTwentyCritRangeFromLevelThree() {
        assertThat(CharacterCompiler.weaponAttack(base().subclass("champion").build()).critRange()).isEqualTo(19);
        BuildSpec level2 = BuildSpec.builder("T", FIGHTER, 2, AbilityScores.of(16, 14, 14, 10, 10, 10), LONGSWORD).subclass("champion").build();
        assertThat(CharacterCompiler.weaponAttack(level2).critRange()).isEqualTo(20);
    }

    @Test
    void aChampionCritsOnEighteenFromTheLevelOfSuperiorCritical() {
        for (int level : new int[] {3, 14}) {
            BuildSpec spec = BuildSpec.builder("T", FIGHTER, level, AbilityScores.allTens(), LONGSWORD).subclass("champion").build();
            assertThat(CharacterCompiler.weaponAttack(spec).critRange()).as("level %d", level).isEqualTo(19);
        }
        for (int level : new int[] {15, 17, 20}) {
            BuildSpec spec = BuildSpec.builder("T", FIGHTER, level, AbilityScores.allTens(), LONGSWORD).subclass("champion").build();
            assertThat(CharacterCompiler.weaponAttack(spec).critRange()).as("level %d", level).isEqualTo(18);
        }
        // Not a Champion, or a class without the features: 20.
        BuildSpec other = BuildSpec.builder("T", FIGHTER, 17, AbilityScores.allTens(), LONGSWORD).subclass("battle-master").build();
        assertThat(CharacterCompiler.weaponAttack(other).critRange()).isEqualTo(20);
        BuildSpec rogue = BuildSpec.builder("T", ROGUE, 17, AbilityScores.allTens(), RAPIER).subclass("champion").build();
        assertThat(CharacterCompiler.weaponAttack(rogue).critRange()).isEqualTo(20);
    }

    // ---- fighting styles ------------------------------------------------------------------------

    private static List<String> featureIds(BuildSpec spec) {
        return CharacterCompiler.compile(spec).features().stream().map(Feature::id).toList();
    }

    @Test
    void greatWeaponFightingNeedsAMeleeWeaponHeldInTwoHands() {
        BuildSpec.Builder greatsword = BuildSpec.builder("T", FIGHTER, 3, AbilityScores.allTens(), GREATSWORD)
                .fightingStyle(FightingStyle.GREAT_WEAPON);
        assertThat(featureIds(greatsword.build())).containsExactly("great-weapon-fighting");
        // A versatile weapon counts in two hands and not in one.
        assertThat(featureIds(base().twoHanded(true).fightingStyle(FightingStyle.GREAT_WEAPON).build())).containsExactly("great-weapon-fighting");
        assertThat(featureIds(base().fightingStyle(FightingStyle.GREAT_WEAPON).build())).isEmpty();
        // A weapon without the Two-Handed or Versatile property does not, whatever the build says about its hands.
        BuildSpec rapier = BuildSpec.builder("T", FIGHTER, 3, AbilityScores.allTens(), RAPIER).twoHanded(true)
                .fightingStyle(FightingStyle.GREAT_WEAPON).build();
        assertThat(featureIds(rapier)).isEmpty();
        // A longbow is held in two hands but is not a melee weapon.
        BuildSpec bow = BuildSpec.builder("T", FIGHTER, 3, AbilityScores.allTens(), LONGBOW).twoHanded(true)
                .fightingStyle(FightingStyle.GREAT_WEAPON).build();
        assertThat(featureIds(bow)).isEmpty();
        // Another style, or none, does not bring the feature.
        assertThat(featureIds(BuildSpec.builder("T", FIGHTER, 3, AbilityScores.allTens(), GREATSWORD).fightingStyle(FightingStyle.DEFENSE)
                .armor(CHAIN_MAIL).build())).isEmpty();
        assertThat(featureIds(BuildSpec.builder("T", FIGHTER, 3, AbilityScores.allTens(), GREATSWORD).build())).isEmpty();
    }

    @Test
    void twoWeaponFightingDoesNothing() {
        BuildSpec with = base().armor(CHAIN_MAIL).fightingStyle(FightingStyle.TWO_WEAPON).build();
        BuildSpec without = base().armor(CHAIN_MAIL).build();
        assertThat(CharacterCompiler.fightingStyles(with)).isEmpty();
        assertThat(CharacterCompiler.armorClass(with)).isEqualTo(CharacterCompiler.armorClass(without));
        assertThat(CharacterCompiler.weaponAttack(with)).isEqualTo(CharacterCompiler.weaponAttack(without));
        assertThat(featureIds(with)).isEmpty();
    }

    /** "You gain another Fighting Style feat of your choice." at Champion level 7: the first that does something. */
    @Test
    void aChampionHasASecondStyleFromLevelSeven() {
        // Great Weapon Fighting on a greatsword in armor: Defense joins it.
        BuildSpec.Builder gwf = BuildSpec.builder("T", CHAMPION, 7, AbilityScores.allTens(), GREATSWORD).subclass("champion")
                .armor(CHAIN_MAIL).fightingStyle(FightingStyle.GREAT_WEAPON);
        assertThat(CharacterCompiler.fightingStyles(gwf.build())).containsExactlyInAnyOrder(FightingStyle.GREAT_WEAPON, FightingStyle.DEFENSE);
        assertThat(CharacterCompiler.armorClass(gwf.build())).isEqualTo(16 + 1);
        assertThat(featureIds(gwf.build())).containsExactly("great-weapon-fighting");
        // Defense on a greatsword: Great Weapon Fighting joins it. Defense on a longbow: Archery.
        BuildSpec defense = BuildSpec.builder("T", CHAMPION, 7, AbilityScores.allTens(), GREATSWORD).subclass("champion")
                .armor(CHAIN_MAIL).fightingStyle(FightingStyle.DEFENSE).build();
        assertThat(CharacterCompiler.fightingStyles(defense)).containsExactlyInAnyOrder(FightingStyle.GREAT_WEAPON, FightingStyle.DEFENSE);
        BuildSpec archer = BuildSpec.builder("T", CHAMPION, 7, AbilityScores.allTens(), LONGBOW).subclass("champion")
                .armor(CHAIN_MAIL).fightingStyle(FightingStyle.DEFENSE).build();
        assertThat(CharacterCompiler.fightingStyles(archer)).containsExactlyInAnyOrder(FightingStyle.ARCHERY, FightingStyle.DEFENSE);
        assertThat(CharacterCompiler.weaponAttack(archer).attackBonus()).isEqualTo(3 + 2); // proficiency +3 at level 7, Archery +2
        // A longsword and shield: Defense is all that does something.
        BuildSpec shield = BuildSpec.builder("T", CHAMPION, 7, AbilityScores.allTens(), LONGSWORD).subclass("champion")
                .armor(CHAIN_MAIL).shield(true).fightingStyle(FightingStyle.DEFENSE).build();
        assertThat(CharacterCompiler.fightingStyles(shield)).containsExactly(FightingStyle.DEFENSE);
        assertThat(CharacterCompiler.armorClass(shield)).isEqualTo(16 + 2 + 1);
    }

    @Test
    void theSecondStyleNeedsTheChampionAndItsLevel() {
        BuildSpec levelSix = BuildSpec.builder("T", CHAMPION, 6, AbilityScores.allTens(), GREATSWORD).subclass("champion")
                .armor(CHAIN_MAIL).fightingStyle(FightingStyle.GREAT_WEAPON).build();
        assertThat(CharacterCompiler.fightingStyles(levelSix)).containsExactly(FightingStyle.GREAT_WEAPON);
        assertThat(CharacterCompiler.armorClass(levelSix)).isEqualTo(16);
        BuildSpec notChampion = BuildSpec.builder("T", CHAMPION, 7, AbilityScores.allTens(), GREATSWORD).subclass("battle-master")
                .armor(CHAIN_MAIL).fightingStyle(FightingStyle.GREAT_WEAPON).build();
        assertThat(CharacterCompiler.fightingStyles(notChampion)).containsExactly(FightingStyle.GREAT_WEAPON);
    }

    /** The longsword is a martial weapon: a class proficient with simple weapons only attacks with Strength alone. */
    @Test
    void aNonProficientWeaponDropsTheProficiencyBonus() {
        ClassTraining simpleOnly = new ClassTraining(Set.of(), Set.of(WeaponInfo.Category.SIMPLE), Set.of());
        ClassInfo untrained = new ClassInfo("fighter", 10, List.of(Ability.STR, Ability.CON), List.of(), simpleOnly, Map.of());
        BuildSpec spec = BuildSpec.builder("T", untrained, 3, AbilityScores.of(16, 14, 14, 10, 10, 10), LONGSWORD).build();
        assertThat(CharacterCompiler.weaponAttack(spec).attackBonus()).isEqualTo(3);
        assertThat(CharacterCompiler.weaponAttack(base().build()).attackBonus()).isEqualTo(3 + 2);
    }

    /** A weapon the class is proficient with by name counts as much as one of a category it is proficient with. */
    @Test
    void aWeaponNamedInTheTrainingIsProficient() {
        ClassTraining simpleAndLongsword = new ClassTraining(Set.of(), Set.of(WeaponInfo.Category.SIMPLE), Set.of("Longsword"));
        ClassInfo rogueLike = new ClassInfo("rogue", 8, List.of(Ability.DEX, Ability.INT), List.of(), simpleAndLongsword, Map.of());
        BuildSpec.Builder spec = BuildSpec.builder("T", rogueLike, 3, AbilityScores.of(16, 14, 14, 10, 10, 10), LONGSWORD);
        assertThat(CharacterCompiler.weaponAttack(spec.build()).attackBonus()).isEqualTo(3 + 2);
        BuildSpec axe = BuildSpec.builder("T", rogueLike, 3, AbilityScores.of(16, 14, 14, 10, 10, 10), GREATAXE).build();
        assertThat(CharacterCompiler.weaponAttack(axe).attackBonus()).isEqualTo(3);
    }

    // ---- Speed ---------------------------------------------------------------------------------

    /** Chain mail asks for Strength 13, plate for 15: a wearer below that is 10 feet slower. */
    @Test
    void armorThatAsksForMoreStrengthThanTheWearerHasSlowsItByTenFeet() {
        ArmorInfo plate = new ArmorInfo("Plate Armor", ArmorInfo.Category.HEAVY, 18, false, 0, 15, 150_000);
        assertThat(CharacterCompiler.speedFt(plate, AbilityScores.of(15, 10, 10, 10, 10, 10))).isEqualTo(30);
        assertThat(CharacterCompiler.speedFt(plate, AbilityScores.of(14, 10, 10, 10, 10, 10))).isEqualTo(20);
        assertThat(CharacterCompiler.speedFt(BREASTPLATE, AbilityScores.of(8, 10, 10, 10, 10, 10))).isEqualTo(30);
        assertThat(CharacterCompiler.speedFt(null, AbilityScores.of(8, 10, 10, 10, 10, 10))).isEqualTo(30);
        Combatant slow = CharacterCompiler.compile(
                BuildSpec.builder("T", FIGHTER, 3, AbilityScores.of(14, 14, 14, 10, 10, 10), LONGSWORD).armor(plate).build());
        assertThat(slow.speedFt()).isEqualTo(20);
        assertThat(slow.ac()).isEqualTo(18);
        assertThat(CharacterCompiler.compile(base().armor(plate).build()).speedFt()).isEqualTo(30);
    }

    /** Fast Movement and Roving: "while you aren't wearing Heavy armor", and from the level of the feature. */
    @ParameterizedTest
    @CsvSource({"barbarian,barbarian-fast-movement", "ranger,ranger-roving"})
    void aBarbarianAndARangerAreTenFeetFasterOutOfHeavyArmor(String slug, String feature) {
        ClassInfo fast = new ClassInfo(slug, 10, List.of(), List.of(), ClassTraining.EVERYTHING, Map.of(feature, 5));
        ArmorInfo splint = new ArmorInfo("Splint Armor", ArmorInfo.Category.HEAVY, 17, false, 0, 15, 20_000);
        AbilityScores strong = AbilityScores.of(16, 14, 14, 10, 10, 10);
        assertThat(CharacterCompiler.speedFt(BuildSpec.builder("T", fast, 4, strong, LONGSWORD).build())).isEqualTo(30);
        assertThat(CharacterCompiler.speedFt(BuildSpec.builder("T", fast, 5, strong, LONGSWORD).build())).isEqualTo(40);
        assertThat(CharacterCompiler.speedFt(BuildSpec.builder("T", fast, 5, strong, LONGSWORD).armor(BREASTPLATE).shield(true).build()))
                .isEqualTo(40);
        assertThat(CharacterCompiler.speedFt(BuildSpec.builder("T", fast, 5, strong, LONGSWORD).armor(splint).build())).isEqualTo(30);
        assertThat(CharacterCompiler.compile(BuildSpec.builder("T", fast, 5, strong, LONGSWORD).build()).speedFt()).isEqualTo(40);
    }

    /** Cunning Action (rogue 2) and Monk's Focus (monk 2): both actions, from the level of the feature. */
    @ParameterizedTest
    @CsvSource({"rogue,rogue-cunning-action", "monk,monk-monks-focus"})
    void aRogueAndAMonkDashAndDisengageForABonusAction(String slug, String feature) {
        ClassInfo nimble = new ClassInfo(slug, 8, List.of(), List.of(), ClassTraining.EVERYTHING, Map.of(feature, 2));
        AbilityScores scores = AbilityScores.of(10, 16, 14, 10, 16, 10);
        CunningActionFeature both = new CunningActionFeature(true);
        assertThat(CharacterCompiler.compile(BuildSpec.builder("T", nimble, 2, scores, LONGSWORD).build()).features()).contains(both);
        assertThat(CharacterCompiler.compile(BuildSpec.builder("T", nimble, 1, scores, LONGSWORD).build()).features()).filteredOn(both::equals).isEmpty();
    }

    /** Unarmored Movement: "while you aren't wearing armor or wielding a Shield". */
    @Test
    void aMonkIsFasterWithoutArmorAndWithoutAShield() {
        BuildProgression atEleven = new BuildProgression(0, 0, 0, 1, 10, 0, 20, 0);
        AbilityScores nimble = AbilityScores.of(10, 16, 14, 10, 16, 10);
        assertThat(CharacterCompiler.speedFt(BuildSpec.builder("T", FIGHTER, 11, nimble, LONGSWORD).progression(atEleven).build()))
                .isEqualTo(50);
        assertThat(CharacterCompiler.speedFt(
                BuildSpec.builder("T", FIGHTER, 11, nimble, LONGSWORD).progression(atEleven).shield(true).build())).isEqualTo(30);
        assertThat(CharacterCompiler.speedFt(
                BuildSpec.builder("T", FIGHTER, 11, nimble, LONGSWORD).progression(atEleven).armor(BREASTPLATE).build())).isEqualTo(30);
    }

    // ---- compileBuild --------------------------------------------------------------------------

    @Test
    void aLevelThreeSwordAndBoardFighterHasTheExpectedStatline() {
        Combatant fighter = CharacterCompiler.compile(
                BuildSpec.builder("Fighter", FIGHTER, 3, AbilityScores.of(16, 12, 14, 10, 10, 10), LONGSWORD)
                        .id("fighter").subclass("champion").armor(CHAIN_MAIL).shield(true)
                        .fightingStyle(FightingStyle.DEFENSE).build());
        assertThat(fighter.ac()).isEqualTo(16 + 2 + 1);
        assertThat(fighter.hp()).isEqualTo(28);
        assertThat(fighter.saveBonus(Ability.CON)).isEqualTo(2 + 2);
        assertThat(fighter.saveBonus(Ability.DEX)).isEqualTo(1);
        assertThat(fighter.attacks().get(0).attackBonus()).isEqualTo(5);
        assertThat(fighter.attacks().get(0).critRange()).isEqualTo(19);
    }

    @Test
    void aLevelThreeBarbarianIsUnarmoredAndTough() {
        Combatant barb = CharacterCompiler.compile(
                BuildSpec.builder("Barbarian", BARBARIAN, 3, AbilityScores.of(16, 14, 16, 8, 10, 8), GREATAXE)
                        .twoHanded(true).unarmoredDefense(UnarmoredDefense.BARBARIAN).build());
        assertThat(barb.ac()).isEqualTo(10 + 2 + 3);
        assertThat(barb.hp()).isEqualTo(35);
        assertThat(barb.attacks().get(0).damage().mean()).isEqualTo(6.5 + 3);
        assertThat(barb.id()).isEqualTo("barbarian"); // defaults to the class slug
    }

    @Test
    void aLevelThreeRogueUsesDexViaFinesse() {
        Combatant rogue = CharacterCompiler.compile(
                BuildSpec.builder("Rogue", ROGUE, 3, AbilityScores.of(10, 16, 12, 14, 10, 10), RAPIER)
                        .subclass("thief").armor(STUDDED).build());
        assertThat(rogue.ac()).isEqualTo(12 + 3);
        assertThat(rogue.hp()).isEqualTo(21);
        assertThat(rogue.attacks().get(0).attackBonus()).isEqualTo(3 + 2);
        assertThat(rogue.saveBonus(Ability.DEX)).isEqualTo(3 + 2);
        assertThat(rogue.saveBonus(Ability.INT)).isEqualTo(2 + 2);
    }

    @Test
    void aPaladinGishCarriesSpellSlotsAndDivineSmite() {
        Combatant pal = CharacterCompiler.compile(
                BuildSpec.builder("Paladin", PALADIN, 5, AbilityScores.of(16, 10, 14, 8, 10, 14), LONGSWORD)
                        .subclass("oath-of-devotion").armor(CHAIN_MAIL).shield(true).fightingStyle(FightingStyle.DEFENSE)
                        .progression(new BuildProgression(0, 0, 0, 1))
                        .spellcasting(new SpellcastingSpec(Ability.CHA, List.of(new SpellcastingSpec.Slot(1, 4)), List.of(), List.of(), false))
                        .build());
        assertThat(pal.extraAttacks()).isEqualTo(1);
        assertThat(pal.slotCount(1)).isEqualTo(4);
        assertThat(pal.spellSaveDc()).isEqualTo(8 + 3 + 2);
        assertThat(pal.features()).anyMatch(f -> f.id().equals("divine-smite"));
        assertThat(pal.resourceCount("lay-on-hands")).isEqualTo(25);
        assertThat(pal.features()).noneMatch(f -> f.id().equals("aura-of-protection")); // level 6+
    }

    @Test
    void classFeaturesAreAttachedByClassAndLevel() {
        BuildProgression rage = new BuildProgression(3, 2, 0, 0);
        Combatant barb = CharacterCompiler.compile(
                BuildSpec.builder("B", BARBARIAN, 3, AbilityScores.allTens(), GREATAXE).progression(rage).build());
        assertThat(barb.features().stream().map(Feature::id)).containsExactly("rage", "reckless-attack");
        assertThat(barb.resourceCount("rage")).isEqualTo(3);

        Combatant rogue = CharacterCompiler.compile(BuildSpec.builder("R", ROGUE, 5, AbilityScores.allTens(), RAPIER)
                .progression(new BuildProgression(0, 0, 3, 1)).build());
        assertThat(rogue.features().stream().map(Feature::id)).containsExactly("sneak-attack");

        ClassInfo ranger = new ClassInfo("ranger", 10, List.of(Ability.STR, Ability.DEX), List.of(), ClassTraining.EVERYTHING,
                Map.of("hunter-hunters-prey", 3));
        Combatant hunter = CharacterCompiler.compile(BuildSpec.builder("H", ranger, 5, AbilityScores.allTens(), LONGBOW)
                .subclass("hunter").progression(new BuildProgression(0, 0, 0, 1, 0, 0, 0, 2)).build());
        assertThat(hunter.features().stream().map(Feature::id)).containsExactly("colossus-slayer");
        assertThat(hunter.resourceCount("hunters-mark")).isEqualTo(2); // the table's figure, not the proficiency bonus of 3

        Combatant mk = CharacterCompiler.compile(BuildSpec.builder("M", MONK, 5, AbilityScores.allTens(), RAPIER).build());
        assertThat(mk.features().stream().map(Feature::id)).containsExactly("martial-arts", "cunning-action", "stunning-strike");
        assertThat(mk.resourceCount("focus")).isEqualTo(5);
    }

    @Test
    void eachCompiledCombatantOwnsItsFeatureInstances() {
        BuildSpec spec = BuildSpec.builder("B", BARBARIAN, 3, AbilityScores.allTens(), GREATAXE)
                .progression(new BuildProgression(3, 2, 0, 0)).build();
        Combatant a = CharacterCompiler.compile(spec);
        Combatant b = CharacterCompiler.compile(spec);
        assertThat(a.features().get(0)).isNotSameAs(b.features().get(0));
    }

    // ---- gaps found by mutation testing ---------------------------------------------------------

    @Test
    void hitPointsNeverDropBelowOne() {
        assertThat(CharacterCompiler.maxHitPoints(6, 1, -9)).isEqualTo(1);
    }

    @Test
    void anUnarmoredCharacterWithoutUnarmoredDefenseHasTenPlusDex() {
        // Dex 14 (+2): no armor, no shield, no Unarmored Defense.
        assertThat(CharacterCompiler.armorClass(base().build())).isEqualTo(12);
        // A negative Dex modifier lowers it (kills a sign flip on the Dex term).
        BuildSpec clumsy = BuildSpec.builder("T", FIGHTER, 3, AbilityScores.of(16, 8, 14, 10, 10, 10), LONGSWORD).build();
        assertThat(CharacterCompiler.armorClass(clumsy)).isEqualTo(9);
    }

    @Test
    void featuresDependOnTheClassNotJustTheProgressionOrSlots() {
        // Sneak Attack dice on a non-rogue progression, and slots on a non-paladin, grant nothing.
        Combatant fighter = CharacterCompiler.compile(base().progression(new BuildProgression(0, 0, 3, 1))
                .spellcasting(new SpellcastingSpec(Ability.CHA, List.of(new SpellcastingSpec.Slot(1, 4)), List.of(), List.of(), false))
                .build());
        assertThat(fighter.features()).isEmpty();
        // A rogue with no sneak dice (progression NONE) gets no Sneak Attack either.
        Combatant dull = CharacterCompiler.compile(BuildSpec.builder("R", ROGUE, 1, AbilityScores.allTens(), RAPIER).build());
        assertThat(dull.features()).isEmpty();
        // A paladin without slots has no Divine Smite.
        Combatant slotless = CharacterCompiler.compile(
                BuildSpec.builder("P", PALADIN, 2, AbilityScores.allTens(), LONGSWORD).build());
        assertThat(slotless.features()).isEmpty();
    }

    /** Today's rangers have no slots: whoever gives them some gives them this with it, and nobody else has it. */
    @Test
    void ensnaringStrikeComesToARangerWhoHasTheSpellAndASlot() {
        ClassInfo ranger = new ClassInfo("ranger", 10, List.of(Ability.STR, Ability.DEX), List.of(), ClassTraining.EVERYTHING, Map.of());
        List<SpellcastingSpec.Slot> slots = List.of(new SpellcastingSpec.Slot(1, 2));

        assertThat(rangerCasting(ranger, slots, SpellCatalog.HUNTERS_MARK, SpellCatalog.ENSNARING_STRIKE)).containsExactly("ensnaring-strike");
        assertThat(rangerCasting(ranger, slots, SpellCatalog.HUNTERS_MARK)).isEmpty();
        assertThat(rangerCasting(ranger, List.of(), SpellCatalog.HUNTERS_MARK, SpellCatalog.ENSNARING_STRIKE)).isEmpty();
        assertThat(featureIds(BuildSpec.builder("H", ranger, 2, AbilityScores.allTens(), LONGBOW).build())).isEmpty();
    }

    private static List<String> rangerCasting(ClassInfo ranger, List<SpellcastingSpec.Slot> slots, Spell... spells) {
        return featureIds(BuildSpec.builder("H", ranger, 2, AbilityScores.allTens(), LONGBOW)
                .spellcasting(new SpellcastingSpec(Ability.WIS, slots, List.of(), List.of(spells), false)).build());
    }

    @Test
    void divineSmiteAndItsOneFreeCastComeWithPaladinsSmiteAndNotWithTheFirstSlots() {
        // The seed gives a paladin slots from level 1 and Paladin's Smite from level 2.
        ClassInfo paladinClass = new ClassInfo("paladin", 10, List.of(Ability.WIS, Ability.CHA), List.of(), ClassTraining.EVERYTHING,
                Map.of("paladin-paladins-smite", 2));
        SpellcastingSpec slots = new SpellcastingSpec(Ability.CHA, List.of(new SpellcastingSpec.Slot(1, 2)), List.of(), List.of(), false);
        Combatant one = CharacterCompiler.compile(
                BuildSpec.builder("P", paladinClass, 1, AbilityScores.allTens(), LONGSWORD).spellcasting(slots).build());
        Combatant two = CharacterCompiler.compile(
                BuildSpec.builder("P", paladinClass, 2, AbilityScores.allTens(), LONGSWORD).spellcasting(slots).build());

        assertThat(one.features()).isEmpty();
        assertThat(two.features().stream().map(Feature::id)).containsExactly("divine-smite");
        assertThat(one.resourceCount(ResourceIds.FREE_DIVINE_SMITE)).isZero();
        assertThat(two.resourceCount(ResourceIds.FREE_DIVINE_SMITE)).isEqualTo(1);
        // It comes back on a long rest only.
        two.spendResource(ResourceIds.FREE_DIVINE_SMITE, 1);
        two.shortRest();
        assertThat(two.resourceCount(ResourceIds.FREE_DIVINE_SMITE)).isZero();
        two.longRest();
        assertThat(two.resourceCount(ResourceIds.FREE_DIVINE_SMITE)).isEqualTo(1);
    }

    @Test
    void aRogueHasSteadyAimFromTheLevelTheSeedGivesIt() {
        ClassInfo rogue = new ClassInfo("rogue", 8, List.of(Ability.DEX, Ability.INT), List.of(), ClassTraining.EVERYTHING,
                Map.of("rogue-steady-aim", 3));
        Combatant two = CharacterCompiler.compile(BuildSpec.builder("R", rogue, 2, AbilityScores.allTens(), RAPIER).build());
        Combatant three = CharacterCompiler.compile(BuildSpec.builder("R", rogue, 3, AbilityScores.allTens(), RAPIER).build());
        assertThat(two.features()).filteredOn(Feature::steadyAim).isEmpty();
        assertThat(three.features()).anyMatch(Feature::steadyAim);
    }

    @Test
    void auraOfProtectionComesOnlineAtLevelSix() {
        Combatant five = CharacterCompiler.compile(BuildSpec.builder("P", PALADIN, 5, AbilityScores.allTens(), LONGSWORD).build());
        Combatant six = CharacterCompiler.compile(BuildSpec.builder("P", PALADIN, 6, AbilityScores.allTens(), LONGSWORD).build());
        assertThat(five.features()).noneMatch(f -> f.id().equals("aura-of-protection"));
        assertThat(six.features()).anyMatch(f -> f.id().equals("aura-of-protection"));
    }

    @Test
    void rageRechargesOneUsePerShortRestAndAllOnALongRest() {
        Combatant barb = CharacterCompiler.compile(BuildSpec.builder("B", BARBARIAN, 3, AbilityScores.allTens(), GREATAXE)
                .progression(new BuildProgression(3, 2, 0, 0)).build());
        barb.spendResource("rage", 3);
        barb.shortRest();
        assertThat(barb.resourceCount("rage")).isEqualTo(1);
        barb.longRest();
        assertThat(barb.resourceCount("rage")).isEqualTo(3);
    }

    @Test
    void monkFocusStartsAtLevelTwoAndStunningStrikeAtFive() {
        java.util.function.IntFunction<Combatant> at = level ->
                CharacterCompiler.compile(BuildSpec.builder("M", MONK, level, AbilityScores.allTens(), RAPIER).build());
        assertThat(at.apply(1).resourceCount("focus")).isZero();
        assertThat(at.apply(2).resourceCount("focus")).isEqualTo(2);
        assertThat(at.apply(4).features()).noneMatch(f -> f.id().equals("stunning-strike"));
        assertThat(at.apply(5).features()).anyMatch(f -> f.id().equals("stunning-strike"));
    }

    @Test
    void recklessAttackStartsAtLevelTwo() {
        BuildProgression rage = new BuildProgression(2, 2, 0, 0);
        Combatant one = CharacterCompiler.compile(BuildSpec.builder("B", BARBARIAN, 1, AbilityScores.allTens(), GREATAXE).progression(rage).build());
        Combatant two = CharacterCompiler.compile(BuildSpec.builder("B", BARBARIAN, 2, AbilityScores.allTens(), GREATAXE).progression(rage).build());
        assertThat(one.features()).noneMatch(f -> f.id().equals("reckless-attack"));
        assertThat(two.features()).anyMatch(f -> f.id().equals("reckless-attack"));
    }
}
