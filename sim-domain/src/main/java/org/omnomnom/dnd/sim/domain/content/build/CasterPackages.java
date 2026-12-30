package org.omnomnom.dnd.sim.domain.content.build;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.omnomnom.dnd.sim.domain.combat.CombatantSpec;
import org.omnomnom.dnd.sim.domain.combat.FeatureFactory;
import org.omnomnom.dnd.sim.domain.combat.Recharge;
import org.omnomnom.dnd.sim.domain.combat.ResourceIds;
import org.omnomnom.dnd.sim.domain.combat.ResourceSpec;
import org.omnomnom.dnd.sim.domain.combat.spell.Spell;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellcastingSpec;
import org.omnomnom.dnd.sim.domain.content.ClassInfo;
import org.omnomnom.dnd.sim.domain.content.ContentSource;
import org.omnomnom.dnd.sim.domain.content.equipment.Gear;
import org.omnomnom.dnd.sim.domain.content.feature.CountercharmFeature;
import org.omnomnom.dnd.sim.domain.content.feature.DarkOnesBlessingFeature;
import org.omnomnom.dnd.sim.domain.content.feature.NaturesWardFeature;
import org.omnomnom.dnd.sim.domain.content.feature.SculptSpellsFeature;
import org.omnomnom.dnd.sim.domain.content.feature.SlotRecoveryFeature;
import org.omnomnom.dnd.sim.domain.content.feature.SorcerousRestorationFeature;
import org.omnomnom.dnd.sim.domain.content.feature.WildShapeFeature;
import org.omnomnom.dnd.sim.domain.content.spell.SpellCatalog;
import org.omnomnom.dnd.sim.domain.core.Ability;

/**
 * The fixed spell and gear package of each caster class at a level, and the paladin's short spell list. Every spell is
 * on its class's list in the seed or is one the seed's text gives the class's subclass (the Fiend patron's
 * always-prepared spells, the College of Lore's Magical Discoveries); a test holds them to it. A package holds only
 * spells the class has a slot for at the level.
 */
final class CasterPackages {

    /** The seed's feature that holds the Fiend patron's table of always-prepared spells. */
    private static final String FIEND_SPELLS = "fiend-patron-fiend-spells";
    /** The spells of that table the engine plays (for the sorcerer and the wizard). */
    private static final List<Spell> FIEND_SPELLS_PLAYED =
            List.of(SpellCatalog.BURNING_HANDS, SpellCatalog.SCORCHING_RAY, SpellCatalog.FIREBALL);
    /** The seed's College of Lore feature: "You learn two spells of your choice" from the cleric, druid or wizard list. */
    private static final String MAGICAL_DISCOVERIES = "lore-magical-discoveries";
    private static final String ARCANE_RECOVERY = "wizard-arcane-recovery";
    private static final String SCULPT_SPELLS = "evoker-sculpt-spells";
    private static final String NATURAL_RECOVERY = "land-natural-recovery";
    /** Seed: "You are immune to the Poisoned condition". */
    private static final String NATURES_WARD = "land-natures-ward";
    /** Seed: "you can take a Reaction to cause the save to be rerolled, and the new roll has Advantage." */
    private static final String COUNTERCHARM = "bard-countercharm";
    private static final String SORCEROUS_RESTORATION = "sorcerer-sorcerous-restoration";
    private static final List<Spell> MAGICAL_DISCOVERIES_TAKEN = List.of(SpellCatalog.BLESS, SpellCatalog.HASTE);
    private static final String SPELL_TABLE_HEADER = "Level | Spells";

    private CasterPackages() {}

    /** What a package is before its gear and slots are resolved from the content source. */
    private static final class Draft {
        Ability ability;
        List<Spell> cantrips;
        List<Spell> spells;
        String weaponName;
        boolean shield;
        int extraHp;
        Ability unarmoredAc;
        boolean shortRestSlots;
        final List<ResourceSpec> resources = new ArrayList<>();
        final List<FeatureFactory> features = new ArrayList<>();
    }

    /** The package of a caster class at a level, or null for a class that is not built from one. */
    static CasterPackage of(ContentSource source, ClassInfo classInfo, int level) {
        String classSlug = classInfo.slug();
        Draft d = new Draft();
        switch (classSlug) {
            case "wizard" -> {
                wizard(d, classInfo.hasFeature(SCULPT_SPELLS, level));
                recoversSlots(d, classInfo.hasFeature(ARCANE_RECOVERY, level), level);
            }
            case "cleric" -> cleric(d);
            case "bard" -> {
                bard(d, classInfo.hasFeature(MAGICAL_DISCOVERIES, level));
                if (classInfo.hasFeature(COUNTERCHARM, level)) {
                    d.features.add(CountercharmFeature::new);
                }
            }
            case "sorcerer" -> sorcerer(d, classInfo.hasFeature(SORCEROUS_RESTORATION, level), level);
            case "warlock" -> warlock(d, alwaysPrepared(source.featureText(FIEND_SPELLS)), level);
            case "druid" -> {
                druid(d, BeastForms.bestFor(source, level), source.progression(classSlug, level).wildShapeUses());
                recoversSlots(d, classInfo.hasFeature(NATURAL_RECOVERY, level), level);
                if (classInfo.hasFeature(NATURES_WARD, level)) {
                    d.features.add(NaturesWardFeature::new);
                }
            }
            default -> {
                return null;
            }
        }
        boolean mageArmor = source.spellList(classSlug).contains(MageArmor.SPELL_ID);
        List<SpellcastingSpec.Slot> slots = source.spellSlots(classSlug, level);
        return new CasterPackage(
                d.ability, d.cantrips, castableWith(slots, d.spells), source.weapon(d.weaponName), d.shield, slots, d.resources,
                d.features, d.extraHp, d.unarmoredAc, d.shortRestSlots, mageArmor);
    }

    /**
     * The spells a subclass's table of always-prepared spells names, each with the class level it is prepared from. The
     * seed holds the table as text: a header that ends "Level | Spells", then one line a level, "3 | Burning Hands,
     * Command, Scorching Ray, Suggestion". Text in any other form is refused rather than guessed at.
     */
    static Map<String, Integer> alwaysPrepared(String featureText) {
        int header = featureText.indexOf(SPELL_TABLE_HEADER);
        if (header < 0) {
            throw new IllegalStateException("no table of always-prepared spells in: " + featureText);
        }
        Map<String, Integer> out = new LinkedHashMap<>();
        for (String row : featureText.substring(header + SPELL_TABLE_HEADER.length()).strip().split("\n")) {
            int bar = row.indexOf('|');
            String level = bar < 0 ? "" : row.substring(0, bar).strip();
            if (level.isEmpty() || !level.chars().allMatch(Character::isDigit)) {
                throw new IllegalStateException("not a row of a table of always-prepared spells: '" + row + "'");
            }
            for (String name : row.substring(bar + 1).split(",")) {
                out.put(name.strip(), Integer.parseInt(level));
            }
        }
        return out;
    }

    /** The paladin is a gish: slots plus a buff and a heal. Divine Smite is a feature, not a spell here. */
    static SpellcastingSpec paladinSpellcasting(ContentSource source, String classSlug, int level) {
        List<SpellcastingSpec.Slot> slots = source.spellSlots(classSlug, level);
        return new SpellcastingSpec(Ability.CHA, slots, List.of(),
                castableWith(slots, List.of(SpellCatalog.BLESS, SpellCatalog.CURE_WOUNDS)), false);
    }

    /**
     * The ranger always has Hunter's Mark prepared (the seed, Favored Enemy: "You always have the Hunter's Mark spell
     * prepared."). Its own spell slots are not modelled, so it casts the spell with the free uses of that feature alone.
     */
    static SpellcastingSpec rangerSpellcasting() {
        return new SpellcastingSpec(Ability.WIS, List.of(), List.of(), List.of(SpellCatalog.HUNTERS_MARK), false);
    }

    /** The spells of a list a caster has a slot for at its level: a spell above its highest slot is not prepared. */
    private static List<Spell> castableWith(List<SpellcastingSpec.Slot> slots, List<Spell> spells) {
        int highest = slots.stream().mapToInt(SpellcastingSpec.Slot::level).max().orElse(0);
        return spells.stream().filter(spell -> spell.level() <= highest).toList();
    }

    /** Arcane Recovery or Natural Recovery, for a caster that has it at its level: once a day, slots back at a Short Rest. */
    private static void recoversSlots(Draft d, boolean hasIt, int level) {
        if (hasIt) {
            d.resources.add(ResourceSpec.longRest(ResourceIds.SLOT_RECOVERY, 1));
            d.features.add(() -> new SlotRecoveryFeature(level));
        }
    }

    private static void wizard(Draft d, boolean sculptsSpells) {
        d.ability = Ability.INT;
        d.cantrips = List.of(SpellCatalog.FIRE_BOLT, SpellCatalog.RAY_OF_FROST);
        d.spells = List.of(SpellCatalog.BURNING_HANDS, SpellCatalog.SCORCHING_RAY, SpellCatalog.FIREBALL,
                SpellCatalog.HOLD_PERSON, SpellCatalog.HYPNOTIC_PATTERN, SpellCatalog.SHIELD);
        d.weaponName = Gear.DAGGER;
        if (sculptsSpells) {
            d.features.add(FeatureFactory.shared(new SculptSpellsFeature(SpellCatalog.EVOCATIONS_WITH_AN_AREA)));
        }
    }

    private static void cleric(Draft d) {
        d.ability = Ability.WIS;
        d.cantrips = List.of(SpellCatalog.SACRED_FLAME);
        d.spells = List.of(SpellCatalog.CURE_WOUNDS, SpellCatalog.HEALING_WORD, SpellCatalog.GUIDING_BOLT);
        d.weaponName = Gear.MACE;
        d.shield = true;
    }

    /**
     * The College of Lore bard. Its own list holds no buff the engine plays, so it heals and controls. From the level
     * of Magical Discoveries the seed lets it learn "two spells of your choice" from "the Cleric, Druid, or Wizard
     * spell list": it takes Bless (cleric) and Haste (wizard).
     */
    private static void bard(Draft d, boolean hasMagicalDiscoveries) {
        d.ability = Ability.CHA;
        d.cantrips = List.of(SpellCatalog.STARRY_WISP, SpellCatalog.VICIOUS_MOCKERY); // the seed: "two cantrips of your choice"
        List<Spell> spells = new ArrayList<>(List.of(SpellCatalog.CURE_WOUNDS, SpellCatalog.HEALING_WORD, SpellCatalog.HOLD_PERSON,
                SpellCatalog.HYPNOTIC_PATTERN));
        if (hasMagicalDiscoveries) {
            spells.addAll(MAGICAL_DISCOVERIES_TAKEN);
        }
        d.spells = spells;
        // A bard is proficient with simple weapons only. A light crossbow keeps it at range before level 5, while one
        // die of its cantrip is worth no more than a weapon.
        d.weaponName = Gear.LIGHT_CROSSBOW;
    }

    /** A Draconic blaster and controller. */
    private static void sorcerer(Draft d, boolean hasSorcerousRestoration, int level) {
        d.ability = Ability.CHA;
        d.cantrips = List.of(SpellCatalog.FIRE_BOLT);
        d.spells = List.of(SpellCatalog.BURNING_HANDS, SpellCatalog.SCORCHING_RAY, SpellCatalog.FIREBALL,
                SpellCatalog.HOLD_PERSON, SpellCatalog.SHIELD);
        d.weaponName = Gear.DAGGER;
        d.resources.add(new ResourceSpec(ResourceIds.SORCERY, level, null, Recharge.FULL)); // Sorcery Points = level
        if (hasSorcerousRestoration) {
            d.resources.add(ResourceSpec.longRest(ResourceIds.SORCEROUS_RESTORATION, 1));
            d.features.add(() -> new SorcerousRestorationFeature(level));
        }
        d.extraHp = level; // Draconic Resilience: +1 per level
        d.unarmoredAc = Ability.CHA; // 10 + Dex + Cha when unarmored
    }

    /**
     * The Fiend patron's warlock. Of Magical Cunning (level 2, a rite of 1 minute, once a day: half the Pact Magic slots back) it
     * has nothing here: in a day with a Short Rest before every fight all of them are back already. Hold Person takes hold of Humanoids only, so Mind Spike and Hypnotic Pattern (both on
     * the warlock list) are what Pact Magic goes to against anything else, and Hex where its attacks make more of the slot
     * over the fight. Its patron's spells are always prepared from
     * the warlock level the seed's Fiend Spells table gives each: those of them the engine plays are added.
     *
     * @param fiendSpells the spell names of that table, each with its level
     */
    private static void warlock(Draft d, Map<String, Integer> fiendSpells, int level) {
        d.ability = Ability.CHA;
        d.cantrips = List.of(SpellCatalog.ELDRITCH_BLAST); // the workhorse, with Agonizing Blast
        List<Spell> spells = new ArrayList<>(List.of(SpellCatalog.HOLD_PERSON, SpellCatalog.MIND_SPIKE, SpellCatalog.HYPNOTIC_PATTERN,
                SpellCatalog.HEX));
        for (Spell played : FIEND_SPELLS_PLAYED) {
            Integer from = fiendSpells.get(played.name());
            if (from != null && from <= level) {
                spells.add(played);
            }
        }
        d.spells = spells;
        d.weaponName = Gear.DAGGER;
        d.shortRestSlots = true; // Pact Magic recharges on a short rest
        d.features.add(DarkOnesBlessingFeature::new);
    }

    /** A versatile healer and area caster. */
    private static void druid(Draft d, CombatantSpec beast, int wildShapeUses) {
        d.ability = Ability.WIS;
        d.cantrips = List.of(SpellCatalog.PRODUCE_FLAME);
        d.spells = List.of(SpellCatalog.CURE_WOUNDS, SpellCatalog.MOONBEAM);
        d.weaponName = Gear.MACE;
        d.features.add(() -> new WildShapeFeature(beast));
        // The seed: "You regain one expended use when you finish a Short Rest, and you regain all expended uses when you
        // finish a Long Rest."
        d.resources.add(new ResourceSpec(ResourceIds.WILD_SHAPE, wildShapeUses, Recharge.of(1), Recharge.FULL));
    }
}
