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
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.core.CoreRules;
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
     * The Fighting Styles in effect: the build's own, if it does something for its weapon and armor, and from the
     * level the seed gives a Champion "another Fighting Style feat" the first further style that does something. The
     * second style is not a choice of the build: with the three styles that do something there is at most one left
     * that fits its weapon, and Defense fits every build in armor.
     */
    public static Set<FightingStyle> fightingStyles(BuildSpec spec) {
        Set<FightingStyle> styles = EnumSet.noneOf(FightingStyle.class);
        if (spec.fightingStyle() != null && doesSomething(spec.fightingStyle(), spec)) {
            styles.add(spec.fightingStyle());
        }
        if (hasSecondFightingStyle(spec.classInfo(), spec.subclass(), spec.level())) {
            nextStyle(styles, spec.weapon(), spec.twoHanded(), spec.armor() != null).ifPresent(styles::add);
        }
        return styles;
    }

    /** Whether a hero of this class and subclass has a second Fighting Style at the level: the Champion's, from the level the seed gives. */
    public static boolean hasSecondFightingStyle(ClassInfo classInfo, String subclass, int level) {
        return CHAMPION.equals(subclass) && classInfo.hasFeature(ADDITIONAL_FIGHTING_STYLE, level);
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
        return ac;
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
        boolean fast = spec.classInfo().hasFeature(FAST_MOVEMENT, spec.level()) || spec.classInfo().hasFeature(ROVING, spec.level());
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
        return attackWith(spec, spec.weapon(), AttackProfile.Hold.IN_HAND);
    }

    /** The attacks of a build: the one with its main weapon, then the one with the weapon it carries beside that, if any. */
    public static List<AttackProfile> weaponAttacks(BuildSpec spec) {
        AttackProfile main = weaponAttack(spec);
        SecondWeapon second = spec.secondWeapon();
        if (second == null) {
            return List.of(main);
        }
        return List.of(main, attackWith(spec, second.weapon(), second.thrown() ? AttackProfile.Hold.THROWN : AttackProfile.Hold.STOWED));
    }

    /**
     * The attack with one weapon. A weapon that is thrown makes a ranged attack at the weapon's two ranges, and stays a
     * Melee weapon: it uses the ability of a melee attack, and Archery ("attack rolls you make with Ranged weapons") does
     * nothing for it. Only the main weapon is ever held in two hands for its versatile dice.
     */
    private static AttackProfile attackWith(BuildSpec spec, WeaponInfo weapon, AttackProfile.Hold hold) {
        int pb = CoreRules.proficiencyBonus(spec.level());
        Ability ability = weaponAbility(spec, weapon);
        int abilityMod = spec.abilities().modifier(ability);

        int toHit = abilityMod + (spec.classInfo().training().isProficientWith(weapon) ? pb : 0);
        if (weapon.range() == AttackKind.RANGED && fightingStyles(spec).contains(FightingStyle.ARCHERY)) {
            toHit += 2;
        }

        boolean useVersatile = hold == AttackProfile.Hold.IN_HAND && spec.twoHanded()
                && weapon.versatileDiceCount() != null && weapon.versatileDiceSides() != null;
        int count = useVersatile ? weapon.versatileDiceCount() : weapon.diceCount();
        int sides = useVersatile ? weapon.versatileDiceSides() : weapon.diceSides();
        Dice damage = Dice.of(count, sides, abilityMod);

        int critRange = critRange(spec);

        AttackKind kind = hold == AttackProfile.Hold.THROWN ? AttackKind.RANGED : weapon.range();
        boolean radiant = weapon.range() == AttackKind.MELEE && spec.classInfo().hasFeature(RADIANT_STRIKES, spec.level());
        boolean empowered = WeaponInfo.UNARMED_STRIKE.equals(weapon.name()) && spec.classInfo().hasFeature(EMPOWERED_STRIKES, spec.level());
        boolean melee = kind == AttackKind.MELEE;
        Integer reach = melee ? meleeReachFt(weapon) : null;
        return new AttackProfile(
                weapon.name(), kind, reach,
                melee ? null : weapon.rangeNormalFt(),
                melee ? null : weapon.rangeLongFt(),
                toHit, damage, weapon.damageType(), radiant ? List.of(RADIANT_STRIKE) : List.of(), critRange, weapon.has(WeaponProperty.FINESSE), List.of(),
                null, List.of(), new AttackProfile.Wielding(ability, hold, empowered ? DamageType.FORCE : null), null);
    }

    /**
     * The lowest d20 face that is a critical hit: 20, or for a Champion 19 from the level of Improved Critical and 18
     * from the level of Superior Critical, both levels as the seed gives them.
     */
    private static int critRange(BuildSpec spec) {
        if (!CHAMPION.equals(spec.subclass())) {
            return AttackProfile.DEFAULT_CRIT_RANGE;
        }
        if (spec.classInfo().hasFeature(SUPERIOR_CRITICAL, spec.level())) {
            return 18;
        }
        return spec.classInfo().hasFeature(IMPROVED_CRITICAL, spec.level()) ? 19 : AttackProfile.DEFAULT_CRIT_RANGE;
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
        return new BuiltFeatures(granted.features, granted.resources);
    }

    /** Whether the build is of that subclass and has that feature of it. */
    private static boolean has(BuildSpec spec, String subclass, String feature) {
        return subclass.equals(spec.subclass()) && spec.classInfo().hasFeature(feature, spec.level());
    }

    private static void grantBarbarian(BuildSpec spec, Granted granted) {
        BuildProgression p = spec.progression();
        if (p.rageUses() > 0) {
            granted.resources.add(new ResourceSpec(ResourceIds.RAGE, p.rageUses(), Recharge.of(1), Recharge.FULL));
            int bonus = p.rageDamageBonus();
            boolean persistent = spec.level() >= 15; // Persistent Rage
            boolean mindless = has(spec, BERSERKER, MINDLESS_RAGE);
            granted.features.add(() -> new RageFeature(bonus, persistent, mindless));
        }
        if (spec.level() >= 2) {
            granted.features.add(RecklessAttackFeature::new); // Reckless Attack at level 2
        }
        if (has(spec, BERSERKER, FRENZY)) {
            int dice = p.rageDamageBonus();
            granted.features.add(() -> new FrenzyFeature(dice));
        }
        if (spec.classInfo().hasFeature(DANGER_SENSE, spec.level())) {
            granted.features.add(DangerSenseFeature::new);
        }
        if (spec.classInfo().hasFeature(FERAL_INSTINCT, spec.level())) {
            granted.features.add(() -> new AdvantageOnInitiativeFeature("feral-instinct"));
        }
        if (spec.classInfo().hasFeature(RELENTLESS_RAGE, spec.level())) {
            granted.resources.add(new ResourceSpec(
                    ResourceIds.RELENTLESS_RAGE, ResourceIds.RELENTLESS_RAGE_USES, Recharge.FULL, Recharge.FULL));
            granted.features.add(() -> new RelentlessRageFeature(spec.level()));
        }
    }

    /**
     * A Champion's Remarkable Athlete, Indomitable and Studied Attacks. The seed of the second: "twice before a Long Rest starting at level 13 and three times before a
     * Long Rest starting at level 17".
     */
    private static void grantFighter(BuildSpec spec, Granted granted) {
        if (has(spec, CHAMPION, REMARKABLE_ATHLETE)) {
            granted.features.add(() -> new AdvantageOnInitiativeFeature("remarkable-athlete"));
        }
        if (spec.classInfo().hasFeature(INDOMITABLE, spec.level())) {
            int uses = Tiers.pick(spec.level(), 1, Tiers.from(13, 2), Tiers.from(17, 3));
            granted.resources.add(ResourceSpec.longRest(ResourceIds.INDOMITABLE, uses));
            granted.features.add(() -> new IndomitableFeature(spec.level()));
        }
        if (spec.classInfo().hasFeature(STUDIED_ATTACKS, spec.level())) {
            granted.features.add(StudiedAttacksFeature::new);
        }
    }

    private static void grantRogue(BuildSpec spec, Granted granted) {
        int dice = spec.progression().sneakAttackDice();
        if (dice > 0) {
            granted.features.add(() -> new SneakAttackFeature(dice));
        }
        if (spec.classInfo().hasFeature(STEADY_AIM, spec.level())) {
            granted.features.add(SteadyAimFeature::new);
        }
        if (spec.classInfo().hasFeature(CUNNING_ACTION, spec.level())) {
            granted.features.add(() -> new CunningActionFeature(true));
        }
        if (spec.classInfo().hasFeature(UNCANNY_DODGE, spec.level())) {
            granted.features.add(UncannyDodgeFeature::new);
        }
        if (spec.classInfo().hasFeature(ROGUE_EVASION, spec.level())) {
            granted.features.add(EvasionFeature::new);
        }
    }

    /** Favored Enemy grants free Hunter's Mark casts (uses = proficiency bonus); two later features ride on the mark. */
    private static void grantRanger(BuildSpec spec, Granted granted) {
        granted.resources.add(new ResourceSpec(ResourceIds.HUNTERS_MARK, CoreRules.proficiencyBonus(spec.level()), null, Recharge.FULL));
        // Hunter subclass (level 3): Hunter's Prey - Colossus Slayer.
        if ("hunter".equals(spec.subclass()) && spec.level() >= 3) {
            granted.features.add(ColossusSlayerFeature::new);
        }
        if (spec.classInfo().hasFeature(RELENTLESS_HUNTER, spec.level())) {
            granted.features.add(RelentlessHunterFeature::new);
        }
        if (spec.classInfo().hasFeature(PRECISE_HUNTER, spec.level())) {
            granted.features.add(PreciseHunterFeature::new);
        }
    }

    private static void grantPaladin(BuildSpec spec, Granted granted) {
        // Divine Smite (a spell cast on a melee hit, for the Bonus Action and a slot) once it has slots, and from the
        // level of Paladin's Smite the one cast a day that expends no slot.
        if (spec.spellcasting() != null && !spec.spellcasting().slots().isEmpty()) {
            granted.features.add(DivineSmiteFeature::new);
            if (spec.classInfo().hasFeature(PALADINS_SMITE, spec.level())) {
                granted.resources.add(ResourceSpec.longRest(ResourceIds.FREE_DIVINE_SMITE, 1));
            }
        }
        // Lay on Hands: a healing pool of 5 HP per level (a Bonus Action to spend).
        granted.resources.add(new ResourceSpec(ResourceIds.LAY_ON_HANDS, 5 * spec.level(), null, Recharge.FULL));
        // Aura of Protection comes online at level 6.
        if (spec.level() >= 6) {
            Set<Condition> keepsOff = auraKeepsOff(spec);
            granted.features.add(() -> new AuraOfProtectionFeature(keepsOff));
        }
    }

    /** The conditions that the paladin's aura keeps from whoever is in it: Charmed, by its oath, and Frightened. */
    private static Set<Condition> auraKeepsOff(BuildSpec spec) {
        Set<Condition> all = EnumSet.noneOf(Condition.class);
        if (has(spec, "oath-of-devotion", AURA_OF_DEVOTION)) {
            all.add(Condition.CHARMED);
        }
        if (spec.classInfo().hasFeature(AURA_OF_COURAGE, spec.level())) {
            all.add(Condition.FRIGHTENED);
        }
        return all;
    }

    /**
     * Martial Arts (free bonus unarmed strike; Flurry of Blows makes two strikes, three from the level of Heightened
     * Focus) and, from level 2, Focus Points fuelling Stunning Strike (available once the monk can make two attacks,
     * at 5). Uncanny Metabolism (level 2, once a day: at Initiative all expended Focus Points back, and Hit Points with them) is
     * not played: with a Short Rest before every fight of a day no point is expended when Initiative is rolled.
     */
    private static void grantMonk(BuildSpec spec, Granted granted) {
        int flurryStrikes = spec.classInfo().hasFeature(HEIGHTENED_FOCUS, spec.level()) ? 3 : 2;
        granted.features.add(() -> new MartialArtsFeature(flurryStrikes));
        if (spec.level() >= 2) {
            granted.resources.add(new ResourceSpec(ResourceIds.FOCUS, spec.level(), Recharge.FULL, Recharge.FULL));
        }
        if (spec.classInfo().hasFeature(MONKS_FOCUS, spec.level())) {
            granted.features.add(() -> new CunningActionFeature(true));
        }
        if (spec.level() >= 5) {
            granted.features.add(StunningStrikeFeature::new);
        }
        if (spec.classInfo().hasFeature(DEFLECT_ATTACKS, spec.level())) {
            boolean anyType = spec.classInfo().hasFeature(DEFLECT_ENERGY, spec.level());
            granted.features.add(() -> new DeflectAttacksFeature(spec.level(), anyType));
        }
        if (spec.classInfo().hasFeature(MONK_EVASION, spec.level())) {
            granted.features.add(EvasionFeature::new);
        }
        if (spec.classInfo().hasFeature(SELF_RESTORATION, spec.level())) {
            granted.features.add(SelfRestorationFeature::new);
        }
        if (spec.classInfo().hasFeature(DISCIPLINED_SURVIVOR, spec.level())) {
            granted.features.add(DisciplinedSurvivorFeature::new);
        }
    }

    /** The saves the build is proficient in: those of its class, and what Slippery Mind and Disciplined Survivor add. */
    private static Set<Ability> saveProficiencies(BuildSpec spec) {
        if (spec.classInfo().hasFeature(DISCIPLINED_SURVIVOR, spec.level())) {
            return EnumSet.allOf(Ability.class);
        }
        Set<Ability> saves = EnumSet.noneOf(Ability.class);
        saves.addAll(ClassInfo.saveSet(spec.classInfo()));
        if (spec.classInfo().hasFeature(SLIPPERY_MIND, spec.level())) {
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
                .resources(built.resources())
                .extraAttacks(spec.progression().extraAttacks())
                .speedFt(speedFt(spec))
                .position(spec.position());
        if (spec.spellcasting() != null) {
            b.spellcasting(spec.spellcasting());
        }
        return new Combatant(b.build());
    }
}
