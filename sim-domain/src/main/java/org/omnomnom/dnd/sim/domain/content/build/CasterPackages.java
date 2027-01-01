package org.omnomnom.dnd.sim.domain.content.build;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.omnomnom.dnd.sim.domain.combat.CombatantSpec;
import org.omnomnom.dnd.sim.domain.combat.FeatureFactory;
import org.omnomnom.dnd.sim.domain.combat.Recharge;
import org.omnomnom.dnd.sim.domain.combat.HeroHabits;
import org.omnomnom.dnd.sim.domain.combat.ResourceIds;
import org.omnomnom.dnd.sim.domain.combat.ResourceSpec;
import org.omnomnom.dnd.sim.domain.combat.spell.Spell;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellcastingSpec;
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
 * The fixed spell and gear package of each caster class at a level, and the short spell lists of the paladin and the
 * ranger. Every spell is on its class's list in the seed or is one the seed's text gives the class's subclass (the Fiend
 * patron's always-prepared spells, the College of Lore's Magical Discoveries, the Circle Spells of a druid's land); a
 * test holds them to it. A package holds only spells the class has a slot for at the level.
 */
final class CasterPackages {

    /** The seed's feature that holds the Fiend patron's table of always-prepared spells. */
    private static final String FIEND_SPELLS = "fiend-patron-fiend-spells";
    private static final String CIRCLE_SPELLS = "land-circle-of-the-land-spells";
    private static final String OATH_SPELLS = "devotion-oath-of-devotion-spells";
    private static final String LIFE_DOMAIN = "life-domain";
    private static final String LIFE_DOMAIN_SPELLS = "life-domain-spells";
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
    /** Seed: "This wellspring is represented by Sorcery Points". Its table's Sorcery Points column gives as many as the level. */
    private static final String FONT_OF_MAGIC = "sorcerer-font-of-magic";
    /** Seed: "Your Hit Point maximum increases by 3, and it increases by 1 whenever you gain another Sorcerer level." */
    private static final String DRACONIC_RESILIENCE = "draconic-sorcery-draconic-resilience";
    /** Seed: "you gain Temporary Hit Points equal to your Charisma modifier plus your Warlock level". */
    private static final String DARK_ONES_BLESSING = "fiend-patron-dark-ones-blessing";
    /** Seed: "you shape-shift into a Beast form that you have learned for this feature". */
    private static final String WILD_SHAPE = "druid-wild-shape";
    /**
     * The warlock level from which it can have Agonizing Blast. The seed has no invocations; the SRD 5.2.1 gives the
     * invocation's prerequisite as "Level 2+ Warlock, a Warlock Cantrip That Deals Damage".
     */
    private static final int AGONIZING_BLAST_LEVEL = 2;
    private static final String CLERIC = "cleric";
    private static final String WARLOCK = "warlock";
    private static final String DRUID = "druid";
    private static final String EVOKER = "evoker";
    private static final String COLLEGE_OF_LORE = "college-of-lore";
    private static final String DRACONIC_SORCERY = "draconic-sorcery";
    private static final String FIEND_PATRON = "fiend-patron";
    private static final String CIRCLE_OF_THE_LAND = "circle-of-the-land";
    static final List<Spell> MAGICAL_DISCOVERIES_TAKEN = List.of(SpellCatalog.BLESS, SpellCatalog.HASTE);
    private static final String SPELL_TABLE_HEADER = "Level | Spells";
    /** A warlock's standard Mystic Arcanum: one spell of each level of spell the class can have one of. */
    private static final List<Spell> ARCANA = List.of(
            SpellCatalog.CIRCLE_OF_DEATH, SpellCatalog.FINGER_OF_DEATH, SpellCatalog.BEFUDDLEMENT, SpellCatalog.WEIRD);

    private CasterPackages() {}

    /** What a package is before its gear and slots are resolved from the content source. */
    private static final class Draft {
        Ability ability;
        List<Spell> cantrips;
        List<Spell> spells;
        List<FreeCast> freeCasts = List.of();
        String weaponName;
        boolean shield;
        int extraHp;
        Ability unarmoredAc;
        boolean shortRestSlots;
        final List<ResourceSpec> resources = new ArrayList<>();
        final List<FeatureFactory> features = new ArrayList<>();
        /** The caster prepares no Mage Armor at this level, though its class's list has it. */
        boolean withoutMageArmor;
    }

    /** The package of a caster class at its level in it, or null for a class that is not built from one. */
    static CasterPackage of(ContentSource source, ClassLevel of, HeroHabits habits) {
        String classSlug = of.classInfo().slug();
        Draft d = new Draft();
        switch (classSlug) {
            case "wizard" -> wizard(d, of);
            case CLERIC -> cleric(d);
            case "bard" -> bard(d, of);
            case "sorcerer" -> sorcerer(d, of);
            case WARLOCK -> warlock(d, of, alwaysPrepared(source.featureText(FIEND_SPELLS)));
            case DRUID -> {
                druid(d);
                // Wild Shape comes before the circle's features: the order of a hero's features affects roll order.
                if (of.has(WILD_SHAPE)) {
                    wildShape(d, BeastForms.bestFor(source, of.level()), of.level(),
                            source.progression(classSlug, of.level()).wildShapeUses());
                }
                circleOfTheLand(d, of);
                if (habits.circleSpells() && of.has(CIRCLE_SPELLS)) {
                    landSpells(d, of);
                }
            }
            default -> {
                return null;
            }
        }
        if (habits.higherSpells()) {
            d.spells = Stream.concat(d.spells.stream(), higherSpells(of).stream()).toList();
            d.freeCasts = arcana(of);
        }
        boolean mageArmor = !d.withoutMageArmor && source.spellList(classSlug).contains(MageArmor.SPELL_ID);
        List<SpellcastingSpec.Slot> slots = source.spellSlots(classSlug, of.level());
        return new CasterPackage(
                d.ability, d.cantrips, castableWith(slots, d.spells), source.weapon(d.weaponName), d.shield, slots, d.resources,
                d.freeCasts, d.features, d.extraHp, d.unarmoredAc, d.shortRestSlots, mageArmor);
    }

    /**
     * What the higher spells add to the standard list of a class, for the class to hold once it has a slot for it. A warlock's
     * Mystic Arcanum stands apart ({@link #arcana}).
     */
    private static List<Spell> higherSpells(ClassLevel of) {
        return switch (of.classInfo().slug()) {
            case "wizard" -> List.of(SpellCatalog.VITRIOLIC_SPHERE, SpellCatalog.CONE_OF_COLD, SpellCatalog.DISINTEGRATE,
                    SpellCatalog.SUNBURST, SpellCatalog.METEOR_SWARM, SpellCatalog.MIND_SPIKE);
            case "sorcerer" -> List.of(SpellCatalog.VITRIOLIC_SPHERE, SpellCatalog.CONE_OF_COLD, SpellCatalog.DISINTEGRATE,
                    SpellCatalog.FIRE_STORM, SpellCatalog.SUNBURST, SpellCatalog.METEOR_SWARM);
            case CLERIC -> List.of(SpellCatalog.MASS_HEALING_WORD, SpellCatalog.FLAME_STRIKE, SpellCatalog.MASS_CURE_WOUNDS,
                    SpellCatalog.HEAL, SpellCatalog.FIRE_STORM, SpellCatalog.SUNBURST, SpellCatalog.MASS_HEAL);
            case "bard" -> bardsHigherSpells(of);
            case DRUID -> List.of(SpellCatalog.ICE_STORM, SpellCatalog.CONE_OF_COLD, SpellCatalog.MASS_CURE_WOUNDS,
                    SpellCatalog.HEAL, SpellCatalog.FIRE_STORM, SpellCatalog.SUNBURST);
            case WARLOCK -> List.of(SpellCatalog.HOLD_MONSTER);
            case "paladin" -> of.has(OATH_SPELLS) ? List.of(SpellCatalog.FLAME_STRIKE) : List.of();
            case "ranger" -> List.of(SpellCatalog.CURE_WOUNDS, SpellCatalog.ENSNARING_STRIKE);
            default -> List.of();
        };
    }

    /** Power Word Kill is the bard's only once Words of Creation has it always prepared. */
    private static List<Spell> bardsHigherSpells(ClassLevel of) {
        List<Spell> spells = new ArrayList<>(List.of(SpellCatalog.MASS_HEALING_WORD, SpellCatalog.MASS_CURE_WOUNDS,
                SpellCatalog.HOLD_MONSTER, SpellCatalog.BEFUDDLEMENT, SpellCatalog.POWER_WORD_HEAL));
        if (of.has(SpellRules.WORDS_OF_CREATION)) {
            spells.add(SpellCatalog.POWER_WORD_KILL);
        }
        return spells;
    }

    /** The standard Mystic Arcana a warlock of the level has; none for anybody else. */
    private static List<FreeCast> arcana(ClassLevel of) {
        if (!of.has(SpellRules.MYSTIC_ARCANUM)) {
            return List.of();
        }
        List<Integer> levels = SpellRules.arcanumLevels(of.level());
        return ARCANA.stream()
                .filter(spell -> levels.contains(spell.level()))
                .map(spell -> new FreeCast(spell, SpellRules.MYSTIC_ARCANUM))
                .toList();
    }

    /**
     * The ids of the spells, among those the simulator knows, that a class or its fixed subclass has always prepared at
     * its level: Life Domain Spells, Fiend Spells, the two Magical Discoveries, Favored Enemy and Circle Spells. With the
     * higher spells, also those of that list that a feature has always prepared.
     */
    static Set<String> alwaysPreparedSpells(ContentSource source, ClassLevel of, HeroHabits habits) {
        List<Spell> always = switch (of.classInfo().slug()) {
            case CLERIC -> of.has(LIFE_DOMAIN, LIFE_DOMAIN_SPELLS)
                    ? List.of(SpellCatalog.BLESS, SpellCatalog.CURE_WOUNDS) : List.of();
            case WARLOCK -> fiendSpellsAt(alwaysPrepared(source.featureText(FIEND_SPELLS)), of.level());
            case "bard" -> of.has(COLLEGE_OF_LORE, MAGICAL_DISCOVERIES) ? MAGICAL_DISCOVERIES_TAKEN : List.of();
            case "ranger" -> List.of(SpellCatalog.HUNTERS_MARK);
            case DRUID -> habits.circleSpells() && of.has(CIRCLE_SPELLS) ? aridLand(of) : List.of();
            default -> List.of();
        };
        List<String> prepared = AlwaysPrepared.of(of.classInfo().slug(), of.level());
        Stream<Spell> higher = habits.higherSpells()
                ? higherSpells(of).stream().filter(spell -> prepared.contains(spell.id()))
                : Stream.empty();
        return Stream.concat(always.stream(), higher).map(Spell::id).collect(Collectors.toUnmodifiableSet());
    }

    /** The spells of the Fiend Spells table the simulator plays that a warlock of the level has. */
    private static List<Spell> fiendSpellsAt(Map<String, Integer> fiendSpells, int level) {
        return FIEND_SPELLS_PLAYED.stream()
                .filter(spell -> fiendSpells.containsKey(spell.name()) && fiendSpells.get(spell.name()) <= level)
                .toList();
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
    static SpellcastingSpec paladinSpellcasting(ContentSource source, ClassLevel of, HeroHabits habits) {
        List<SpellcastingSpec.Slot> slots = source.spellSlots(of.classInfo().slug(), of.level());
        Stream<Spell> higher = habits.higherSpells() ? higherSpells(of).stream() : Stream.empty();
        List<Spell> spells = Stream.concat(Stream.of(SpellCatalog.BLESS, SpellCatalog.CURE_WOUNDS), higher).toList();
        return new SpellcastingSpec(Ability.CHA, slots, List.of(), castableWith(slots, spells), false);
    }

    /**
     * The ranger always has Hunter's Mark prepared (the seed, Favored Enemy: "You always have the Hunter's Mark spell
     * prepared."). It casts the spell with the free uses of that feature, and with its own slots where its habits give it
     * them; else its slots are not modelled.
     */
    static SpellcastingSpec rangerSpellcasting(ContentSource source, ClassLevel of, HeroHabits habits) {
        List<SpellcastingSpec.Slot> slots =
                habits.rangerSlots() ? source.spellSlots(of.classInfo().slug(), of.level()) : List.of();
        // Without slots nothing beside Hunter's Mark, which the free uses pay for, is left of the higher spells.
        List<Spell> higher = habits.higherSpells() ? castableWith(slots, higherSpells(of)) : List.of();
        List<Spell> spells = Stream.concat(Stream.of(SpellCatalog.HUNTERS_MARK), higher.stream()).toList();
        return new SpellcastingSpec(Ability.WIS, slots, List.of(), spells, false);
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

    private static void wizard(Draft d, ClassLevel of) {
        d.ability = Ability.INT;
        d.cantrips = List.of(SpellCatalog.FIRE_BOLT, SpellCatalog.RAY_OF_FROST);
        d.spells = List.of(SpellCatalog.BURNING_HANDS, SpellCatalog.SCORCHING_RAY, SpellCatalog.FIREBALL,
                SpellCatalog.HOLD_PERSON, SpellCatalog.HYPNOTIC_PATTERN, SpellCatalog.SHIELD);
        d.weaponName = Gear.DAGGER;
        if (of.has(EVOKER, SCULPT_SPELLS)) {
            d.features.add(FeatureFactory.shared(new SculptSpellsFeature(SpellCatalog.EVOCATIONS_WITH_AN_AREA)));
        }
        recoversSlots(d, of.has(ARCANE_RECOVERY), of.level());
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
    private static void bard(Draft d, ClassLevel of) {
        d.ability = Ability.CHA;
        d.cantrips = List.of(SpellCatalog.STARRY_WISP, SpellCatalog.VICIOUS_MOCKERY); // the seed: "two cantrips of your choice"
        List<Spell> spells = new ArrayList<>(List.of(SpellCatalog.CURE_WOUNDS, SpellCatalog.HEALING_WORD, SpellCatalog.HOLD_PERSON,
                SpellCatalog.HYPNOTIC_PATTERN));
        if (of.has(COLLEGE_OF_LORE, MAGICAL_DISCOVERIES)) {
            spells.addAll(MAGICAL_DISCOVERIES_TAKEN);
        }
        d.spells = spells;
        // A bard is proficient with simple weapons only. A light crossbow keeps it at range before level 5, while one
        // die of its cantrip is worth no more than a weapon.
        d.weaponName = Gear.LIGHT_CROSSBOW;
        if (of.has(COUNTERCHARM)) {
            d.features.add(CountercharmFeature::new);
        }
    }

    /** A Draconic blaster and controller. */
    private static void sorcerer(Draft d, ClassLevel of) {
        int level = of.level();
        d.ability = Ability.CHA;
        d.cantrips = List.of(SpellCatalog.FIRE_BOLT);
        d.spells = List.of(SpellCatalog.BURNING_HANDS, SpellCatalog.SCORCHING_RAY, SpellCatalog.FIREBALL,
                SpellCatalog.HOLD_PERSON, SpellCatalog.SHIELD);
        d.weaponName = Gear.DAGGER;
        // At level 1 the class table lets a sorcerer prepare two spells: Burning Hands and Shield. A sorcerer with Shield
        // wins more fights there than one with Mage Armor instead (docs/hero-builds.md, Levels).
        d.withoutMageArmor = level == 1;
        if (of.has(FONT_OF_MAGIC)) {
            d.resources.add(new ResourceSpec(ResourceIds.SORCERY, level, null, Recharge.FULL));
        }
        if (of.has(SORCEROUS_RESTORATION)) {
            d.resources.add(ResourceSpec.longRest(ResourceIds.SORCEROUS_RESTORATION, 1));
            d.features.add(() -> new SorcerousRestorationFeature(level));
        }
        if (of.has(DRACONIC_SORCERY, DRACONIC_RESILIENCE)) {
            d.extraHp = level; // 3 at level 3 and 1 more at each later level
            d.unarmoredAc = Ability.CHA; // 10 + Dex + Cha when unarmored
        }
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
    private static void warlock(Draft d, ClassLevel of, Map<String, Integer> fiendSpells) {
        d.ability = Ability.CHA;
        // The workhorse, with Agonizing Blast once the warlock can have it.
        d.cantrips = List.of(of.level() >= AGONIZING_BLAST_LEVEL
                ? SpellCatalog.ELDRITCH_BLAST : SpellCatalog.ELDRITCH_BLAST_WITHOUT_INVOCATION);
        List<Spell> spells = new ArrayList<>(List.of(SpellCatalog.HOLD_PERSON, SpellCatalog.MIND_SPIKE, SpellCatalog.HYPNOTIC_PATTERN,
                SpellCatalog.HEX));
        spells.addAll(fiendSpellsAt(fiendSpells, of.level()));
        d.spells = spells;
        d.weaponName = Gear.DAGGER;
        d.shortRestSlots = true; // Pact Magic recharges on a short rest
        if (of.has(FIEND_PATRON, DARK_ONES_BLESSING)) {
            int level = of.level();
            d.features.add(() -> new DarkOnesBlessingFeature(level));
        }
    }

    /** A versatile healer and area caster. */
    private static void druid(Draft d) {
        d.ability = Ability.WIS;
        d.cantrips = List.of(SpellCatalog.PRODUCE_FLAME);
        d.spells = List.of(SpellCatalog.CURE_WOUNDS, SpellCatalog.MOONBEAM);
        d.weaponName = Gear.MACE;
    }

    private static void circleOfTheLand(Draft d, ClassLevel of) {
        recoversSlots(d, of.has(CIRCLE_OF_THE_LAND, NATURAL_RECOVERY), of.level());
        if (of.has(CIRCLE_OF_THE_LAND, NATURES_WARD)) {
            d.features.add(NaturesWardFeature::new);
        }
    }

    /** Those of the Arid land's Circle Spells that the engine plays. */
    private static List<Spell> aridLand(ClassLevel of) {
        return AlwaysPrepared.aridLand(of.classInfo().slug(), of.level()).stream()
                .filter(SpellCatalog.all()::containsKey)
                .map(SpellCatalog::byId)
                .toList();
    }

    /** The druid has them beside what it prepares. */
    private static void landSpells(Draft d, ClassLevel of) {
        List<Spell> land = aridLand(of);
        d.cantrips = Stream.concat(d.cantrips.stream(), land.stream().filter(spell -> spell.level() == 0)).toList();
        d.spells = Stream.concat(d.spells.stream(), land.stream().filter(spell -> spell.level() > 0)).toList();
    }

    /** Wild Shape, for a druid that has it, into the Beast it takes the form of. */
    private static void wildShape(Draft d, CombatantSpec beast, int druidLevel, int uses) {
        d.features.add(() -> new WildShapeFeature(beast, druidLevel));
        // The seed: "You regain one expended use when you finish a Short Rest, and you regain all expended uses when you
        // finish a Long Rest."
        d.resources.add(new ResourceSpec(ResourceIds.WILD_SHAPE, uses, Recharge.of(1), Recharge.FULL));
    }
}
