package org.omnomnom.dnd.sim.domain.content.build;

import java.util.ArrayList;
import java.util.List;
import org.omnomnom.dnd.sim.domain.combat.AttackKind;
import org.omnomnom.dnd.sim.domain.combat.AttackProfile;
import org.omnomnom.dnd.sim.domain.combat.FeatureFactory;
import org.omnomnom.dnd.sim.domain.combat.Recharge;
import org.omnomnom.dnd.sim.domain.combat.ResourceIds;
import org.omnomnom.dnd.sim.domain.combat.ResourceSpec;
import org.omnomnom.dnd.sim.domain.combat.spell.Spell;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellcastingSpec;
import org.omnomnom.dnd.sim.domain.content.ContentSource;
import org.omnomnom.dnd.sim.domain.content.equipment.Gear;
import org.omnomnom.dnd.sim.domain.content.feature.DarkOnesBlessingFeature;
import org.omnomnom.dnd.sim.domain.content.feature.WildShapeFeature;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.CoreRules;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.dice.Dice;

/**
 * The fixed spell and gear package of each caster class at a level, and the paladin's short spell list. Every spell is
 * on its class's list in the seed (a test holds them to it), and a package holds only spells the class has a slot for
 * at the level.
 */
final class CasterPackages {

    private CasterPackages() {}

    /** What a package is before its gear and slots are resolved from the content source. */
    private static final class Draft {
        Ability ability;
        List<Spell> cantrips;
        List<Spell> spells;
        String weaponName;
        String armorName;
        boolean shield;
        int extraHp;
        Ability unarmoredAc;
        boolean shortRestSlots;
        final List<ResourceSpec> resources = new ArrayList<>();
        final List<FeatureFactory> features = new ArrayList<>();
    }

    /** The package of a caster class at a level, or null for a class that is not built from one. */
    static CasterPackage of(ContentSource source, String classSlug, int level) {
        Draft d = new Draft();
        switch (classSlug) {
            case "wizard" -> wizard(d);
            case "cleric" -> cleric(d);
            case "bard" -> bard(d);
            case "sorcerer" -> sorcerer(d, level);
            case "warlock" -> warlock(d);
            case "druid" -> druid(d, level);
            default -> {
                return null;
            }
        }
        boolean mageArmor = source.spellList(classSlug).contains(MageArmor.SPELL_ID);
        List<SpellcastingSpec.Slot> slots = source.spellSlots(classSlug, level);
        return new CasterPackage(
                d.ability, d.cantrips, castableWith(slots, d.spells), source.weapon(d.weaponName),
                d.armorName == null ? null : source.armor(d.armorName), d.shield, slots, d.resources, d.features, d.extraHp, d.unarmoredAc,
                d.shortRestSlots, mageArmor);
    }

    /** The paladin is a gish: slots plus a buff and a heal. Divine Smite is a feature, not a spell here. */
    static SpellcastingSpec paladinSpellcasting(ContentSource source, String classSlug, int level) {
        List<SpellcastingSpec.Slot> slots = source.spellSlots(classSlug, level);
        return new SpellcastingSpec(Ability.CHA, slots, List.of(),
                castableWith(slots, List.of(SpellCatalog.BLESS, SpellCatalog.CURE_WOUNDS)), false);
    }

    /** The spells of a list a caster has a slot for at its level: a spell above its highest slot is not prepared. */
    private static List<Spell> castableWith(List<SpellcastingSpec.Slot> slots, List<Spell> spells) {
        int highest = slots.stream().mapToInt(SpellcastingSpec.Slot::level).max().orElse(0);
        return spells.stream().filter(spell -> spell.level() <= highest).toList();
    }

    private static void wizard(Draft d) {
        d.ability = Ability.INT;
        d.cantrips = List.of(SpellCatalog.FIRE_BOLT, SpellCatalog.RAY_OF_FROST);
        d.spells = List.of(SpellCatalog.BURNING_HANDS, SpellCatalog.SCORCHING_RAY, SpellCatalog.FIREBALL,
                SpellCatalog.HOLD_PERSON, SpellCatalog.HYPNOTIC_PATTERN);
        d.weaponName = Gear.DAGGER;
        d.armorName = null; // no armor training: Mage Armor instead
    }

    private static void cleric(Draft d) {
        d.ability = Ability.WIS;
        d.cantrips = List.of(SpellCatalog.SACRED_FLAME);
        d.spells = List.of(SpellCatalog.CURE_WOUNDS, SpellCatalog.HEALING_WORD, SpellCatalog.GUIDING_BOLT);
        d.weaponName = Gear.MACE;
        d.armorName = Gear.SCALE_MAIL; // medium armor + shield
        d.shield = true;
    }

    private static void bard(Draft d) {
        d.ability = Ability.CHA;
        // The bard list holds no buff the engine plays (Bless and Haste are not on it): it heals and controls.
        d.cantrips = List.of(SpellCatalog.STARRY_WISP);
        d.spells = List.of(SpellCatalog.CURE_WOUNDS, SpellCatalog.HEALING_WORD, SpellCatalog.HOLD_PERSON,
                SpellCatalog.HYPNOTIC_PATTERN);
        // A bard is proficient with simple weapons only. A light crossbow keeps it at range before level 5, while one
        // die of its cantrip is worth no more than a weapon.
        d.weaponName = Gear.LIGHT_CROSSBOW;
        d.armorName = Gear.LEATHER_ARMOR;
    }

    /** A Draconic blaster and controller. */
    private static void sorcerer(Draft d, int level) {
        d.ability = Ability.CHA;
        d.cantrips = List.of(SpellCatalog.FIRE_BOLT);
        d.spells = List.of(SpellCatalog.BURNING_HANDS, SpellCatalog.SCORCHING_RAY, SpellCatalog.FIREBALL,
                SpellCatalog.HOLD_PERSON);
        d.weaponName = Gear.DAGGER;
        d.armorName = null; // Draconic Resilience grants unarmored AC instead
        d.resources.add(new ResourceSpec(ResourceIds.SORCERY, level, null, Recharge.FULL)); // Sorcery Points = level
        d.extraHp = level; // Draconic Resilience: +1 per level
        d.unarmoredAc = Ability.CHA; // 10 + Dex + Cha when unarmored
    }

    private static void warlock(Draft d) {
        d.ability = Ability.CHA;
        d.cantrips = List.of(SpellCatalog.ELDRITCH_BLAST); // the workhorse, with Agonizing Blast
        // Pact Magic slots: Hold Person takes hold of Humanoids only, so Mind Spike and Hypnotic Pattern are what the
        // slots go to against anything else.
        d.spells = List.of(SpellCatalog.HOLD_PERSON, SpellCatalog.MIND_SPIKE, SpellCatalog.HYPNOTIC_PATTERN);
        d.weaponName = Gear.DAGGER;
        d.armorName = Gear.LEATHER_ARMOR;
        d.shortRestSlots = true; // Pact Magic recharges on a short rest
        d.features.add(DarkOnesBlessingFeature::new);
    }

    /** A versatile healer and area caster. */
    private static void druid(Draft d, int level) {
        d.ability = Ability.WIS;
        d.cantrips = List.of(SpellCatalog.PRODUCE_FLAME);
        d.spells = List.of(SpellCatalog.CURE_WOUNDS, SpellCatalog.MOONBEAM);
        d.weaponName = Gear.MACE;
        d.armorName = Gear.LEATHER_ARMOR; // nonmetal light armor
        // A representative mid-tier beast form: its HP (as temp HP), AC and bite.
        AttackProfile bite = AttackProfile.builder("Bite", AttackKind.MELEE, 2 + CoreRules.proficiencyBonus(level),
                Dice.of(2, 6, 2), DamageType.PIERCING).reachFt(5).build();
        WildShapeFeature.BeastForm form = new WildShapeFeature.BeastForm(2 * level, 13, bite);
        d.features.add(() -> new WildShapeFeature(form));
        d.resources.add(new ResourceSpec(ResourceIds.WILD_SHAPE, 2, Recharge.FULL, Recharge.FULL));
    }
}
