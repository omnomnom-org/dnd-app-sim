package org.omnomnom.dnd.sim.domain.content.build;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.omnomnom.dnd.sim.domain.combat.AttackKind;
import org.omnomnom.dnd.sim.domain.combat.AttackProfile;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.CombatantSpec;
import org.omnomnom.dnd.sim.domain.combat.ExtraDamage;
import org.omnomnom.dnd.sim.domain.combat.FeatureFactory;
import org.omnomnom.dnd.sim.domain.combat.Recharge;
import org.omnomnom.dnd.sim.domain.combat.ResourceIds;
import org.omnomnom.dnd.sim.domain.combat.ResourceSpec;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellcastingSpec;
import org.omnomnom.dnd.sim.domain.content.BuildProgression;
import org.omnomnom.dnd.sim.domain.content.ClassInfo;
import org.omnomnom.dnd.sim.domain.content.equipment.ArmorInfo;
import org.omnomnom.dnd.sim.domain.content.equipment.WeaponInfo;
import org.omnomnom.dnd.sim.domain.content.equipment.WeaponProperty;
import org.omnomnom.dnd.sim.domain.content.feature.AdvantageOnInitiativeFeature;
import org.omnomnom.dnd.sim.domain.content.feature.AuraOfProtectionFeature;
import org.omnomnom.dnd.sim.domain.content.feature.ColossusSlayerFeature;
import org.omnomnom.dnd.sim.domain.content.feature.CunningActionFeature;
import org.omnomnom.dnd.sim.domain.content.feature.DangerSenseFeature;
import org.omnomnom.dnd.sim.domain.content.feature.DeflectAttacksFeature;
import org.omnomnom.dnd.sim.domain.content.feature.DisciplinedSurvivorFeature;
import org.omnomnom.dnd.sim.domain.content.feature.DivineSmiteFeature;
import org.omnomnom.dnd.sim.domain.content.feature.EnsnaringStrikeFeature;
import org.omnomnom.dnd.sim.domain.content.feature.EvasionFeature;
import org.omnomnom.dnd.sim.domain.content.feature.FrenzyFeature;
import org.omnomnom.dnd.sim.domain.content.feature.GreatWeaponFightingFeature;
import org.omnomnom.dnd.sim.domain.content.feature.IndomitableFeature;
import org.omnomnom.dnd.sim.domain.content.feature.MartialArtsFeature;
import org.omnomnom.dnd.sim.domain.content.feature.PreciseHunterFeature;
import org.omnomnom.dnd.sim.domain.content.feature.RageFeature;
import org.omnomnom.dnd.sim.domain.content.feature.RecklessAttackFeature;
import org.omnomnom.dnd.sim.domain.content.feature.RelentlessHunterFeature;
import org.omnomnom.dnd.sim.domain.content.feature.RelentlessRageFeature;
import org.omnomnom.dnd.sim.domain.content.feature.SelfRestorationFeature;
import org.omnomnom.dnd.sim.domain.content.feature.SneakAttackFeature;
import org.omnomnom.dnd.sim.domain.content.feature.SteadyAimFeature;
import org.omnomnom.dnd.sim.domain.content.feature.StudiedAttacksFeature;
import org.omnomnom.dnd.sim.domain.content.feature.StunningStrikeFeature;
import org.omnomnom.dnd.sim.domain.content.feature.UncannyDodgeFeature;
import org.omnomnom.dnd.sim.domain.content.spell.SpellCatalog;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.core.CoreRules;
import org.omnomnom.dnd.sim.domain.combat.Mastery;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.core.Tiers;
import org.omnomnom.dnd.sim.domain.dice.Dice;

/**
 * The character-build compiler: turns a resolved martial build into an engine {@link Combatant}.
 *
 * <p>Scope: single-class martial builds with correct Hit Points, Armor Class, saving throws, the attack of the main weapon
 * and of the one carried beside it, the fighting styles that do something for the main weapon, and the class features that
 * attach to them (Rage, Sneak Attack, Steady Aim, Divine Smite, Martial Arts, ...). It is pure: it takes resolved data
 * objects so it can be tested without a database.
 */
public final class CharacterCompiler {

    private static final int BASE_SPEED_FT = 30;
    private static final int TOO_HEAVY_ARMOR_SPEED_PENALTY_FT = 10;

    private static final String CHAMPION = "champion";
    /** Seed: "Your attack rolls with weapons and Unarmed Strikes can score a Critical Hit on a roll of 19 or 20 on the d20." */
    private static final String IMPROVED_CRITICAL = "champion-improved-critical";
    /** Seed: "Your attack rolls with weapons and Unarmed Strikes can now score a Critical Hit on a roll of 18-20 on the d20." */
    private static final String SUPERIOR_CRITICAL = "champion-superior-critical";
    /** Seed: "You gain another Fighting Style feat of your choice." */
    private static final String ADDITIONAL_FIGHTING_STYLE = "champion-additional-fighting-style";
    /** Seed: "You can expend 1 Focus Point to use Flurry of Blows and make three Unarmed Strikes with it instead of two." */
    private static final String HEIGHTENED_FOCUS = "monk-heightened-focus";
    /** Seed: "As a Bonus Action, you give yourself Advantage on your next attack roll on the current turn." */
    private static final String STEADY_AIM = "rogue-steady-aim";
    /** Seed: "you can take one of the following actions as a Bonus Action: Dash, Disengage, or Hide". */
    private static final String CUNNING_ACTION = "rogue-cunning-action";
    /** Seed: "You can take the Disengage action as a Bonus Action", "You can take the Dash action as a Bonus Action". */
    private static final String MONKS_FOCUS = "monk-monks-focus";
    /** Seed: "you can take a Reaction to halve the attack's damage against you". */
    private static final String UNCANNY_DODGE = "rogue-uncanny-dodge";
    /** Seed: "you instead take no damage if you succeed on the saving throw and only half damage if you fail". */
    private static final String ROGUE_EVASION = "rogue-evasion";
    private static final String MONK_EVASION = "monk-evasion";
    /** Seed: "you can take a Reaction to reduce the attack's total damage against you". */
    private static final String DEFLECT_ATTACKS = "monk-deflect-attacks";
    /** Seed: "You can now use your Deflect Attacks feature against attacks that deal any damage type". */
    private static final String DEFLECT_ENERGY = "monk-deflect-energy";
    /** Seed: "You have Advantage on Dexterity saving throws unless you have the Incapacitated condition." */
    private static final String DANGER_SENSE = "barbarian-danger-sense";
    /** Seed: "If you drop to 0 Hit Points while your Rage is active and don't die outright, you can make a DC 10 Constitution saving throw." */
    private static final String RELENTLESS_RAGE = "barbarian-relentless-rage";
    /** Seed: "If you fail a saving throw, you can reroll it with a bonus equal to your Fighter level." */
    private static final String INDOMITABLE = "fighter-indomitable";
    /** Seed: "If you make an attack roll against a creature and miss, you have Advantage on your next attack roll against that creature". */
    private static final String STUDIED_ATTACKS = "fighter-studied-attacks";
    private static final String SECOND_WIND = "fighter-second-wind";
    private static final String ACTION_SURGE = "fighter-action-surge";
    /** Seed: "You gain proficiency in Wisdom and Charisma saving throws." */
    private static final String SLIPPERY_MIND = "rogue-slippery-mind";
    /** Seed: "proficiency in all saving throws", and "you can expend 1 Focus Point to reroll" one that failed. */
    private static final String DISCIPLINED_SURVIVOR = "monk-disciplined-survivor";
    /** Seed: "Taking damage can't break your Concentration on Hunter's Mark." */
    private static final String RELENTLESS_HUNTER = "ranger-relentless-hunter";
    /** Seed: "You have Advantage on attack rolls against the creature currently marked by your Hunter's Mark." */
    private static final String PRECISE_HUNTER = "ranger-precise-hunter";
    /** The Berserker's level 3 feature: extra dice with a hit of each turn on which it attacks recklessly in a Rage. */
    private static final String FRENZY = "berserker-frenzy";
    /** Seed: "you can decide to attack recklessly". */
    private static final String RECKLESS_ATTACK = "barbarian-reckless-attack";
    /** Seed: "your Rage is so fierce that it now lasts for 10 minutes without you needing to do anything to extend it". */
    private static final String PERSISTENT_RAGE = "barbarian-persistent-rage";
    /** Seed, Hunter's Prey: "Colossus Slayer. Your tenacity can wear down even the most resilient foes." */
    private static final String HUNTERS_PREY = "hunter-hunters-prey";
    private static final String HUNTER = "hunter";
    /** Seed: "You and your allies in the aura gain a bonus to saving throws equal to your Charisma modifier". */
    private static final String AURA_OF_PROTECTION = "paladin-aura-of-protection";
    /** Seed: "you can expend 1 Focus Point to attempt a stunning strike". */
    private static final String STUNNING_STRIKE = "monk-stunning-strike";
    /** Seed: "You have Immunity to the Charmed and Frightened conditions while your Rage is active." */
    private static final String MINDLESS_RAGE = "berserker-mindless-rage";
    private static final String BERSERKER = "path-of-the-berserker";
    /** Seed: "Your instincts are so honed that you have Advantage on Initiative rolls." */
    private static final String FERAL_INSTINCT = "barbarian-feral-instinct";
    /** Seed: "you have Advantage on Initiative rolls and Strength (Athletics) checks." */
    private static final String REMARKABLE_ATHLETE = "champion-remarkable-athlete";
    /** Seed: "You and your allies have Immunity to the Frightened condition while in your Aura of Protection." */
    private static final String AURA_OF_COURAGE = "paladin-aura-of-courage";
    /** Seed: "You and your allies have Immunity to the Charmed condition while in your Aura of Protection." */
    private static final String AURA_OF_DEVOTION = "devotion-aura-of-devotion";
    /** Seed: "Whenever you deal damage with your Unarmed Strike, it can deal your choice of Force damage or its normal damage type." */
    private static final String EMPOWERED_STRIKES = "monk-empowered-strikes";
    /** Seed: "you can remove one of the following conditions from yourself at the end of each of your turns". */
    private static final String SELF_RESTORATION = "monk-self-restoration";
    /** Seed: "Your speed increases by 10 feet while you aren't wearing Heavy armor." */
    private static final String FAST_MOVEMENT = "barbarian-fast-movement";
    /** Seed: "Your Speed increases by 10 feet while you aren't wearing Heavy armor." */
    private static final String ROVING = "ranger-roving";
    /** What Fast Movement and Roving add to a Speed. */
    private static final int OUT_OF_HEAVY_ARMOR_SPEED_FT = 10;
    /** The paladin feature that gives every hit with a Melee weapon more damage ({@link #RADIANT_STRIKE}). */
    private static final String RADIANT_STRIKES = "paladin-radiant-strikes";
    /** Seed: "When you hit a target with an attack roll using a Melee weapon or an Unarmed Strike, the target takes an extra 1d8 Radiant damage." */
    private static final ExtraDamage RADIANT_STRIKE = new ExtraDamage(Dice.of(1, 8), DamageType.RADIANT);
    /** The paladin feature that makes one Divine Smite a day free: "you can cast it without expending a spell slot". */
    private static final String PALADINS_SMITE = "paladin-paladins-smite";

    /** The order in which a Champion takes its second style: the first that it does not have and that does something. */
    private static final List<FightingStyle> ADDITIONAL_STYLE_ORDER =
            List.of(FightingStyle.DEFENSE, FightingStyle.GREAT_WEAPON, FightingStyle.ARCHERY);

    private CharacterCompiler() {}

    /** Fixed Hit Points by class: max die at level 1, then (die/2 + 1) + Con each later level, at least 1 per level. */
    public static int maxHitPoints(int hitDieSides, int level, int conMod) {
        if (level < 1) {
            throw new IllegalArgumentException("level must be >= 1, got " + level);
        }
        int fixed = hitDieSides / 2 + 1;
        int hp = hitDieSides + conMod; // level 1: full die
        for (int l = 2; l <= level; l++) {
            hp += Math.max(1, fixed + conMod);
        }
        return Math.max(1, hp);
    }

    /**
     * The Fighting Styles in effect: those of named style feats, then the build's own, then from the level the seed gives
     * a Champion "another Fighting Style feat" one more; each only if it does something for the weapon and armor. A
     * style the hero has already is not had twice: the build's own gives way to the next that helps. The Champion's
     * second style is not a choice of the build: with the three styles that do something there is at most one left
     * that fits its weapon, and Defense fits every build in armor.
     */
    public static Set<FightingStyle> fightingStyles(BuildSpec spec) {
        Set<FightingStyle> styles = EnumSet.noneOf(FightingStyle.class);
        spec.featGrants().styles().stream().filter(style -> doesSomething(style, spec)).forEach(styles::add);
        if (spec.fightingStyle() != null && doesSomething(spec.fightingStyle(), spec) && !styles.add(spec.fightingStyle())) {
            nextStyle(styles, spec.weapon(), spec.twoHanded(), spec.armor() != null).ifPresent(styles::add);
        }
        ClassLevel of = spec.classLevel();
        if (hasSecondFightingStyle(of.classInfo(), of.subclass(), of.level())) {
            nextStyle(styles, spec.weapon(), spec.twoHanded(), spec.armor() != null).ifPresent(styles::add);
        }
        return styles;
    }

    /** Whether a hero of this class and subclass has a second Fighting Style at the level: the Champion's, from the level the seed gives. */
    public static boolean hasSecondFightingStyle(ClassInfo classInfo, String subclass, int level) {
        return new ClassLevel(classInfo, subclass, level).has(CHAMPION, ADDITIONAL_FIGHTING_STYLE);
    }

    /**
     * The first style that does something for a build and is not among {@code held}, in the order a Champion takes
     * its second style (Defense, Great Weapon Fighting, Archery); empty when none is left.
     */
    public static Optional<FightingStyle> nextStyle(Set<FightingStyle> held, WeaponInfo weapon, boolean twoHanded, boolean armored) {
        return ADDITIONAL_STYLE_ORDER.stream()
                .filter(style -> !held.contains(style) && style.doesSomethingFor(weapon, twoHanded, armored))
                .findFirst();
    }

    private static boolean doesSomething(FightingStyle style, BuildSpec spec) {
        return style.doesSomethingFor(spec.weapon(), spec.twoHanded(), spec.armor() != null);
    }

    /** Armor Class from armor, Unarmored Defense, a shield and the Defense fighting style. */
    public static int armorClass(BuildSpec spec) {
        int dexMod = spec.abilities().modifier(Ability.DEX);
        int ac;
        if (spec.armor() != null) {
            ac = spec.armor().baseAc() + spec.armor().dexBonus(dexMod);
        } else if (spec.unarmoredDefense() == UnarmoredDefense.BARBARIAN) {
            ac = 10 + dexMod + spec.abilities().modifier(Ability.CON);
        } else if (spec.unarmoredDefense() == UnarmoredDefense.MONK) {
            ac = 10 + dexMod + spec.abilities().modifier(Ability.WIS);
        } else {
            ac = 10 + dexMod;
        }
        if (spec.shield()) {
            ac += 2;
        }
        // Defense requires wearing armor (Unarmored Defense does not count).
        if (fightingStyles(spec).contains(FightingStyle.DEFENSE)) {
            ac += 1;
        }
        return ac + spec.items().protection().armorClass(spec.armor() != null, spec.shield());
    }

    /**
     * Walking Speed in feet: 30, less 10 in armor that asks for more Strength than the wearer has. The seed gives the
     * Strength each armor asks for (13 for chain mail, 15 for splint and plate) but holds no text for what falling
     * short does; the reduction by 10 feet is the 2024 rule as this project's owner states it, not read from the seed.
     */
    public static int speedFt(ArmorInfo armor, AbilityScores abilities) {
        boolean tooHeavy = armor != null && armor.isTooHeavyFor(abilities.get(Ability.STR));
        return tooHeavy ? BASE_SPEED_FT - TOO_HEAVY_ARMOR_SPEED_PENALTY_FT : BASE_SPEED_FT;
    }

    /**
     * The build's Speed: that of its armor ({@link #speedFt(ArmorInfo, AbilityScores)}) and what its class adds. Unarmored
     * Movement adds what the monk's table gives for its level "while you aren't wearing armor or wielding a Shield"; Fast
     * Movement and Roving add 10 feet out of Heavy armor.
     */
    public static int speedFt(BuildSpec spec) {
        int speedFt = speedFt(spec.armor(), spec.abilities());
        if (spec.armor() == null && !spec.shield()) {
            speedFt += spec.progression().unarmoredMovementFt();
        }
        boolean inHeavyArmor = spec.armor() != null && spec.armor().category() == ArmorInfo.Category.HEAVY;
        boolean fast = spec.classLevel().has(FAST_MOVEMENT) || spec.classLevel().has(ROVING);
        return fast && !inHeavyArmor ? speedFt + OUT_OF_HEAVY_ARMOR_SPEED_FT : speedFt;
    }

    /** The ability used for the main weapon's attack and damage (Str, Dex, or the better for Finesse). */
    public static Ability weaponAbility(BuildSpec spec) {
        return weaponAbility(spec, spec.weapon());
    }

    /**
     * The ability used for a weapon's attack and damage. It goes by the weapon and not by how it is used. The seed of a weapon
     * that is thrown: "If the weapon is a Melee weapon, use the same ability modifier for the attack and damage rolls that you
     * use for a melee attack with that weapon."
     */
    private static Ability weaponAbility(BuildSpec spec, WeaponInfo weapon) {
        if (weapon.range() == AttackKind.RANGED) {
            return Ability.DEX;
        }
        if (weapon.has(WeaponProperty.FINESSE)) {
            return spec.abilities().modifier(Ability.STR) >= spec.abilities().modifier(Ability.DEX) ? Ability.STR : Ability.DEX;
        }
        return Ability.STR;
    }

    /**
     * The attack with the build's main weapon (to-hit, damage, crit range). The proficiency bonus is added only for a weapon
     * the class is proficient with.
     */
    public static AttackProfile weaponAttack(BuildSpec spec) {
        return attackWith(spec, spec.weapon(), AttackProfile.Hold.IN_HAND, spec.items().weapons().main());
    }

    /** The attacks of a build: the one with its main weapon, then the one with the weapon it carries beside that, if any. */
    public static List<AttackProfile> weaponAttacks(BuildSpec spec) {
        AttackProfile main = weaponAttack(spec);
        SecondWeapon second = spec.secondWeapon();
        if (second == null) {
            return List.of(main);
        }
        AttackProfile.Hold hold = second.thrown() ? AttackProfile.Hold.THROWN : AttackProfile.Hold.STOWED;
        return List.of(main, attackWith(spec, second.weapon(), hold, spec.items().weapons().second()));
    }

    /**
     * The attack with one weapon. A weapon that is thrown makes a ranged attack at the weapon's two ranges, and stays a
     * Melee weapon: it uses the ability of a melee attack, and Archery ("attack rolls you make with Ranged weapons") does
     * nothing for it. Only the main weapon is ever held in two hands for its versatile dice.
     *
     * @param magic what the magic of the weapon adds to the attack roll and to the damage
     */
    private static AttackProfile attackWith(BuildSpec spec, WeaponInfo weapon, AttackProfile.Hold hold, int magic) {
        int pb = CoreRules.proficiencyBonus(spec.level());
        Ability ability = weaponAbility(spec, weapon);
        int abilityMod = spec.abilities().modifier(ability);

        int toHit = magic + abilityMod + (spec.classInfo().training().isProficientWith(weapon) ? pb : 0);
        if (weapon.range() == AttackKind.RANGED && fightingStyles(spec).contains(FightingStyle.ARCHERY)) {
            toHit += 2;
        }

        boolean useVersatile = hold == AttackProfile.Hold.IN_HAND && spec.twoHanded()
                && weapon.versatileDiceCount() != null && weapon.versatileDiceSides() != null;
        int count = useVersatile ? weapon.versatileDiceCount() : weapon.diceCount();
        int sides = useVersatile ? weapon.versatileDiceSides() : weapon.diceSides();
        Dice damage = Dice.of(count, sides, abilityMod + magic + spec.items().damageWith(weapon));

        int critRange = critRange(spec);

        AttackKind kind = hold == AttackProfile.Hold.THROWN ? AttackKind.RANGED : weapon.range();
        boolean radiant = weapon.range() == AttackKind.MELEE && spec.classLevel().has(RADIANT_STRIKES);
        boolean empowered = WeaponInfo.UNARMED_STRIKE.equals(weapon.name()) && spec.classLevel().has(EMPOWERED_STRIKES);
        boolean melee = kind == AttackKind.MELEE;
        Integer reach = melee ? meleeReachFt(weapon) : null;
        Mastery mastery = Masteries.property(spec, weapon);
        return new AttackProfile(
                weapon.name(), kind, reach,
                melee ? null : weapon.rangeNormalFt(),
                melee ? null : weapon.rangeLongFt(),
                toHit, damage, weapon.damageType(), radiant ? List.of(RADIANT_STRIKE) : List.of(), critRange, weapon.has(WeaponProperty.FINESSE), List.of(),
                null, List.of(), new AttackProfile.Wielding(ability, hold, empowered ? DamageType.FORCE : null, magic, mastery,
                        Masteries.instead(spec, mastery)), null);
    }

    /**
     * The lowest d20 face that is a critical hit: 20, or for a Champion 19 from the level of Improved Critical and 18
     * from the level of Superior Critical, both levels as the seed gives them.
     */
    private static int critRange(BuildSpec spec) {
        ClassLevel of = spec.classLevel();
        if (of.has(CHAMPION, SUPERIOR_CRITICAL)) {
            return 18;
        }
        return of.has(CHAMPION, IMPROVED_CRITICAL) ? 19 : AttackProfile.DEFAULT_CRIT_RANGE;
    }

    private static int meleeReachFt(WeaponInfo weapon) {
        return weapon.has(WeaponProperty.REACH) ? 10 : 5;
    }

    /** The features and resource pools a build has. Features are factories so each combatant owns its instances. */
    public record BuiltFeatures(List<FeatureFactory> features, List<ResourceSpec> resources) {}

    /** Collects what a class grants while its features are being attached, in order. */
    private static final class Granted {
        final List<FeatureFactory> features = new ArrayList<>();
        final List<ResourceSpec> resources = new ArrayList<>();
    }

    /** Attach the class, subclass and level features this build has, in a fixed order (it affects roll order). */
    public static BuiltFeatures buildFeatures(BuildSpec spec) {
        Granted granted = new Granted();
        switch (spec.classInfo().slug()) {
            case "barbarian" -> grantBarbarian(spec, granted);
            case "fighter" -> grantFighter(spec, granted);
            case "rogue" -> grantRogue(spec, granted);
            case "ranger" -> grantRanger(spec, granted);
            case "paladin" -> grantPaladin(spec, granted);
            case "monk" -> grantMonk(spec, granted);
            default -> {
                // the other classes' abilities come from their spellcasting, not from features built here
            }
        }
        if (fightingStyles(spec).contains(FightingStyle.GREAT_WEAPON)) {
            granted.features.add(GreatWeaponFightingFeature::new);
        }
        granted.features.addAll(spec.featGrants().features());
        return new BuiltFeatures(granted.features, granted.resources);
    }

    private static void grantBarbarian(BuildSpec spec, Granted granted) {
        ClassLevel of = spec.classLevel();
        BuildProgression p = spec.progression();
        if (p.rageUses() > 0) {
            granted.resources.add(new ResourceSpec(ResourceIds.RAGE, p.rageUses(), Recharge.of(1), Recharge.FULL));
            int bonus = p.rageDamageBonus();
            boolean persistent = of.has(PERSISTENT_RAGE);
            boolean mindless = of.has(BERSERKER, MINDLESS_RAGE);
            granted.features.add(() -> new RageFeature(bonus, persistent, mindless));
        }
        if (of.has(RECKLESS_ATTACK)) {
            granted.features.add(RecklessAttackFeature::new);
        }
        if (of.has(BERSERKER, FRENZY)) {
            int dice = p.rageDamageBonus();
            granted.features.add(() -> new FrenzyFeature(dice));
        }
        if (of.has(DANGER_SENSE)) {
            granted.features.add(DangerSenseFeature::new);
        }
        if (of.has(FERAL_INSTINCT)) {
            granted.features.add(() -> new AdvantageOnInitiativeFeature("feral-instinct"));
        }
        if (of.has(RELENTLESS_RAGE)) {
            granted.resources.add(new ResourceSpec(
                    ResourceIds.RELENTLESS_RAGE, ResourceIds.RELENTLESS_RAGE_USES, Recharge.FULL, Recharge.FULL));
            granted.features.add(() -> new RelentlessRageFeature(of.level()));
        }
    }

    /**
     * A Champion's Remarkable Athlete, Indomitable and Studied Attacks. The seed of the second: "twice before a Long Rest starting at level 13 and three times before a
     * Long Rest starting at level 17". The seed has these two levels in that text only, not as features or table columns.
     */
    private static void grantFighter(BuildSpec spec, Granted granted) {
        ClassLevel of = spec.classLevel();
        if (of.has(CHAMPION, REMARKABLE_ATHLETE)) {
            granted.features.add(() -> new AdvantageOnInitiativeFeature("remarkable-athlete"));
        }
        if (of.has(INDOMITABLE)) {
            int uses = Tiers.pick(of.level(), 1, Tiers.from(13, 2), Tiers.from(17, 3));
            granted.resources.add(ResourceSpec.longRest(ResourceIds.INDOMITABLE, uses));
            granted.features.add(() -> new IndomitableFeature(of.level()));
        }
        if (of.has(STUDIED_ATTACKS)) {
            granted.features.add(StudiedAttacksFeature::new);
        }
        grantFighterUses(spec, granted);
    }

    /** The pools of Second Wind, which a Short Rest gives one use of, and of Action Surge, which it gives all of. */
    private static void grantFighterUses(BuildSpec spec, Granted granted) {
        ClassLevel of = spec.classLevel();
        if (spec.habits().secondWind() && of.has(SECOND_WIND)) {
            int uses = Tiers.pick(of.level(), 2, Tiers.from(4, 3), Tiers.from(10, 4));
            granted.resources.add(new ResourceSpec(ResourceIds.SECOND_WIND, uses, Recharge.of(1), Recharge.FULL));
        }
        if (spec.habits().actionSurge() && of.has(ACTION_SURGE)) {
            int uses = Tiers.pick(of.level(), 1, Tiers.from(17, 2));
            granted.resources.add(new ResourceSpec(ResourceIds.ACTION_SURGE, uses, Recharge.FULL, Recharge.FULL));
        }
    }

    private static void grantRogue(BuildSpec spec, Granted granted) {
        ClassLevel of = spec.classLevel();
        int dice = spec.progression().sneakAttackDice();
        if (dice > 0) {
            granted.features.add(() -> new SneakAttackFeature(dice));
        }
        if (of.has(STEADY_AIM)) {
            granted.features.add(SteadyAimFeature::new);
        }
        if (of.has(CUNNING_ACTION)) {
            granted.features.add(() -> new CunningActionFeature(true));
        }
        if (of.has(UNCANNY_DODGE)) {
            granted.features.add(UncannyDodgeFeature::new);
        }
        if (of.has(ROGUE_EVASION)) {
            granted.features.add(EvasionFeature::new);
        }
    }

    /** Favored Enemy grants free Hunter's Mark casts, as many as the ranger's table says; later features ride on the mark. */
    private static void grantRanger(BuildSpec spec, Granted granted) {
        ClassLevel of = spec.classLevel();
        int marks = spec.progression().favoredEnemyUses();
        granted.resources.add(new ResourceSpec(ResourceIds.HUNTERS_MARK, marks, null, Recharge.FULL));
        if (of.has(HUNTER, HUNTERS_PREY)) {
            granted.features.add(ColossusSlayerFeature::new);
        }
        if (of.has(RELENTLESS_HUNTER)) {
            granted.features.add(RelentlessHunterFeature::new);
        }
        if (of.has(PRECISE_HUNTER)) {
            granted.features.add(PreciseHunterFeature::new);
        }
        // Like Divine Smite a spell cast on a hit, so that it comes as a feature; only to one who has it and a slot for it.
        SpellcastingSpec casting = spec.spellcasting();
        if (casting != null && !casting.slots().isEmpty() && casting.spells().contains(SpellCatalog.ENSNARING_STRIKE)) {
            granted.features.add(EnsnaringStrikeFeature::new);
        }
    }

    private static void grantPaladin(BuildSpec spec, Granted granted) {
        ClassLevel of = spec.classLevel();
        // Divine Smite (a spell cast on a melee hit, for the Bonus Action and a slot) comes with Paladin's Smite, which
        // has it always prepared and gives one cast a day that expends no slot. At level 1 the two spells a paladin
        // prepares are those of CasterPackages.paladinSpellcasting.
        if (of.has(PALADINS_SMITE) && spec.spellcasting() != null && !spec.spellcasting().slots().isEmpty()) {
            granted.features.add(DivineSmiteFeature::new);
            granted.resources.add(ResourceSpec.longRest(ResourceIds.FREE_DIVINE_SMITE, 1));
        }
        // Lay on Hands (a Bonus Action to spend). The seed, in its text only: "five times your Paladin level".
        granted.resources.add(new ResourceSpec(ResourceIds.LAY_ON_HANDS, 5 * of.level(), null, Recharge.FULL));
        if (of.has(AURA_OF_PROTECTION)) {
            Set<Condition> keepsOff = auraKeepsOff(of);
            granted.features.add(() -> new AuraOfProtectionFeature(keepsOff));
        }
    }

    /** The conditions that the paladin's aura keeps from whoever is in it: Charmed, by its oath, and Frightened. */
    private static Set<Condition> auraKeepsOff(ClassLevel of) {
        Set<Condition> all = EnumSet.noneOf(Condition.class);
        if (of.has("oath-of-devotion", AURA_OF_DEVOTION)) {
            all.add(Condition.CHARMED);
        }
        if (of.has(AURA_OF_COURAGE)) {
            all.add(Condition.FRIGHTENED);
        }
        return all;
    }

    /**
     * Martial Arts (free bonus unarmed strike; Flurry of Blows makes two strikes, three from the level of Heightened
     * Focus) and, with Monk's Focus, Focus Points (the seed's Focus Points column gives as many as the monk has levels)
     * that fuel Stunning Strike. Uncanny Metabolism (level 2, once a day: at Initiative all expended Focus Points back, and Hit
     * Points with them) is not played: with a Short Rest before every fight of a day no point is expended when Initiative
     * is rolled.
     */
    private static void grantMonk(BuildSpec spec, Granted granted) {
        ClassLevel of = spec.classLevel();
        int flurryStrikes = of.has(HEIGHTENED_FOCUS) ? 3 : 2;
        granted.features.add(() -> new MartialArtsFeature(flurryStrikes));
        if (of.has(MONKS_FOCUS)) {
            granted.resources.add(new ResourceSpec(ResourceIds.FOCUS, of.level(), Recharge.FULL, Recharge.FULL));
            granted.features.add(() -> new CunningActionFeature(true));
        }
        if (of.has(STUNNING_STRIKE)) {
            granted.features.add(StunningStrikeFeature::new);
        }
        if (of.has(DEFLECT_ATTACKS)) {
            boolean anyType = of.has(DEFLECT_ENERGY);
            granted.features.add(() -> new DeflectAttacksFeature(of.level(), anyType));
        }
        if (of.has(MONK_EVASION)) {
            granted.features.add(EvasionFeature::new);
        }
        if (of.has(SELF_RESTORATION)) {
            granted.features.add(SelfRestorationFeature::new);
        }
        if (of.has(DISCIPLINED_SURVIVOR)) {
            granted.features.add(DisciplinedSurvivorFeature::new);
        }
    }

    /** The saves the build is proficient in: those of its class, and what Slippery Mind and Disciplined Survivor add. */
    private static Set<Ability> saveProficiencies(BuildSpec spec) {
        if (spec.classLevel().has(DISCIPLINED_SURVIVOR)) {
            return EnumSet.allOf(Ability.class);
        }
        Set<Ability> saves = EnumSet.noneOf(Ability.class);
        saves.addAll(ClassInfo.saveSet(spec.classInfo()));
        if (spec.classLevel().has(SLIPPERY_MIND)) {
            saves.addAll(List.of(Ability.WIS, Ability.CHA));
        }
        return saves;
    }

    /** Compile a build into a {@link Combatant} placed on the board. */
    public static Combatant compile(BuildSpec spec) {
        int conMod = spec.abilities().modifier(Ability.CON);
        BuiltFeatures built = buildFeatures(spec);
        CombatantSpec.Builder b = CombatantSpec.builder(
                        spec.id() != null ? spec.id() : spec.classInfo().slug(),
                        spec.name(), spec.side(), spec.level(), spec.abilities(), armorClass(spec),
                        maxHitPoints(spec.classInfo().hitDieSides(), spec.level(), conMod))
                .saveProficiencies(saveProficiencies(spec))
                .attacks(weaponAttacks(spec))
                .features(built.features())
                .wornBonuses(spec.items().worn())
                .resources(built.resources())
                .extraAttacks(spec.progression().extraAttacks())
                .speedFt(speedFt(spec))
                .position(spec.position());
        if (spec.spellcasting() != null) {
            b.spellcasting(HabitCasting.of(spec.spellcasting(), spec.habits(), new HabitCasting.Carried(spec.classInfo().slug(),
                    spec.weapon(), spec.shield() || spec.items().protection().shield())));
        }
        return new Combatant(b.build());
    }
}
