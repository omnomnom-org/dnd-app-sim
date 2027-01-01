package org.omnomnom.dnd.sim.domain.content.build;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.omnomnom.dnd.sim.domain.combat.AttackKind;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.FeatureFactory;
import org.omnomnom.dnd.sim.domain.combat.HeroHabits;
import org.omnomnom.dnd.sim.domain.combat.spell.Spell;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellcastingSpec;
import org.omnomnom.dnd.sim.domain.content.BuildProgression;
import org.omnomnom.dnd.sim.domain.content.ClassInfo;
import org.omnomnom.dnd.sim.domain.content.ClassTraining;
import org.omnomnom.dnd.sim.domain.content.ContentSource;
import org.omnomnom.dnd.sim.domain.content.equipment.ArmorInfo;
import org.omnomnom.dnd.sim.domain.content.equipment.Gear;
import org.omnomnom.dnd.sim.domain.content.equipment.WeaponInfo;
import org.omnomnom.dnd.sim.domain.content.equipment.WeaponProperty;
import org.omnomnom.dnd.sim.domain.content.feature.AlertFeature;
import org.omnomnom.dnd.sim.domain.content.feature.SavageAttackerFeature;
import org.omnomnom.dnd.sim.domain.content.species.SpeciesChoice;
import org.omnomnom.dnd.sim.domain.content.species.SpeciesRules;
import org.omnomnom.dnd.sim.domain.content.spell.SpellCatalog;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.core.Picks;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.grid.Cell;

/**
 * What a hero of one class is built from at one level, resolved from the content source once and immutable afterwards
 * (safe to share across threads): the class data, its fixed subclass, its table values, and for a caster its spell and
 * gear package. It is the one way a hero is assembled: the builds an optimizer evolves and the reference party's
 * fillers both come from {@link #martial} and {@link #caster}, so both get the same scores, the same class numbers and
 * the same legality.
 */
public final class ClassKit {

    private static final int UNARMORED_ARMOR_CLASS = 10;
    private static final String BARBARIAN = "barbarian";
    private static final String MONK = "monk";
    private static final String PALADIN = "paladin";
    private static final String RANGER = "ranger";
    private static final String FIGHTING_STYLE_FEATURE = "-fighting-style";

    /** The SRD subclass each class takes at level 3. */
    private static final Map<String, String> SUBCLASS = Map.ofEntries(
            Map.entry("fighter", "champion"),
            Map.entry(BARBARIAN, "path-of-the-berserker"),
            Map.entry("rogue", "thief"),
            Map.entry(RANGER, "hunter"),
            Map.entry(PALADIN, "oath-of-devotion"),
            Map.entry(MONK, "warrior-of-the-open-hand"),
            Map.entry("wizard", "evoker"),
            Map.entry("cleric", "life-domain"),
            Map.entry("bard", "college-of-lore"),
            Map.entry("sorcerer", "draconic-sorcery"),
            Map.entry("warlock", "fiend-patron"),
            Map.entry("druid", "circle-of-the-land"));

    /** What a hero of the class casts: a caster's package or a martial class's short list, and what is always prepared. */
    private record Magic(CasterPackage casterPackage, SpellcastingSpec gishSpellcasting, Set<String> alwaysPrepared) {

        /** The same with the spells a person chose; the very same if it chose none. */
        Magic chosen(SpellRules rules, SpellPicks picks) {
            if (picks == null || picks.choosesNothing()) {
                return this;
            }
            SpellRules.Played played = rules.played(picks);
            CasterPackage pkg = casterPackage == null ? null : casterPackage.with(played);
            SpellcastingSpec gish = gishSpellcasting == null ? null : new SpellcastingSpec(gishSpellcasting.ability(),
                    gishSpellcasting.slots(), played.cantrips(), played.spells(), gishSpellcasting.shortRestSlots());
            return new Magic(pkg, gish, alwaysPrepared);
        }
    }

    /** What a class casts as a standard hero has it, and the rules of choosing otherwise. */
    private record Spellcraft(Magic standard, SpellRules rules) {}

    /** What the class table gives at the level, and the habits the hero is built with. */
    private record Table(BuildProgression progression, HeroHabits habits) {}

    private final ClassInfo classInfo;
    private final int level;
    private final Table table;
    private final Spellcraft spellcraft;
    private final Magic magic;
    private final List<ArmorInfo> armors;
    private final SecondWeapons secondWeapons;
    private final HeroChoices choices;
    private final HeroItems items;

    private ClassKit(ClassInfo classInfo, int level, Table table, Spellcraft spellcraft, List<ArmorInfo> armors,
            SecondWeapons secondWeapons, HeroChoices choices) {
        this.classInfo = classInfo;
        this.level = level;
        this.table = table;
        this.spellcraft = spellcraft;
        this.magic = spellcraft.standard().chosen(spellcraft.rules(), choices.spells());
        this.armors = List.copyOf(armors);
        this.secondWeapons = secondWeapons;
        this.choices = choices;
        this.items = HeroItems.of(choices.items());
    }

    /** Resolve the kit of a class at a hero level. Throws if the class is unknown. */
    public static ClassKit load(ContentSource source, String classSlug, int level) {
        return load(source, classSlug, level, HeroHabits.STANDARD);
    }

    /**
     * The same with these habits instead of the standard ones: for tests and measurements, as nothing a person asks for
     * reaches it.
     */
    public static ClassKit load(ContentSource source, String classSlug, int level, HeroHabits habits) {
        ClassInfo classInfo = source.classInfo(classSlug);
        ClassLevel of = new ClassLevel(classInfo, SUBCLASS.get(classSlug), level);
        CasterPackage casterPackage = CasterPackages.of(source, of, habits);
        BuildProgression progression = casterPackage == null ? source.progression(classSlug, level) : BuildProgression.NONE;
        SpellcastingSpec gish = switch (classSlug) {
            case PALADIN -> CasterPackages.paladinSpellcasting(source, classSlug, level);
            case RANGER -> CasterPackages.rangerSpellcasting(source, classSlug, level, habits);
            default -> null;
        };
        List<ArmorInfo> armors = ArmorChoice.CATALOG.stream().map(source::armor).toList();
        Magic magic = new Magic(casterPackage, gish, CasterPackages.alwaysPreparedSpells(source, of, habits));
        Spellcraft spellcraft = new Spellcraft(magic, SpellRules.of(source, of, casterPackage, gish, habits));
        return new ClassKit(classInfo, level, new Table(progression, habits), spellcraft, armors,
                SecondWeapons.load(source, classSlug), new HeroChoices(null));
    }

    /** The same kit for one hero a person put together: everything a hero of the class has, but for what it chose. */
    public ClassKit with(HeroChoices own) {
        return new ClassKit(classInfo, level, table, spellcraft, armors, secondWeapons, own);
    }

    /**
     * The class's data as it is for this hero: with the bows among its weapons where an item gives proficiency with them.
     */
    public ClassInfo classInfo() {
        return items.knowsBows() ? withBows(classInfo) : classInfo;
    }

    private static ClassInfo withBows(ClassInfo plain) {
        ClassTraining training = plain.training();
        Set<String> weapons = new HashSet<>(training.weapons());
        weapons.add(Gear.LONGBOW);
        weapons.add(Gear.SHORTBOW);
        return new ClassInfo(plain.slug(), plain.hitDieSides(), plain.saveProficiencies(), plain.featLevels(),
                new ClassTraining(training.armor(), training.weaponCategories(), weapons), plain.featureLevels());
    }

    /** Whether a hero of this kit has Shield among its spells. */
    public boolean holdsShield() {
        return casterPackage() != null
                && casterPackage().spells().stream().map(Spell::id).anyMatch(SpellCatalog.SHIELD.id()::equals);
    }

    /** Whether a hero of the class may carry a second weapon it does not throw, and so hold two magic weapons. */
    public boolean keepsSecondWeapon() {
        return secondWeapons.kept();
    }

    /** What a hero of the class and level has of a magic item. */
    public ItemRules itemRules() {
        SpeciesChoice named = choices.species();
        ItemRefusals.OfSpecies species = named == null
                ? new ItemRefusals.OfSpecies(Set.of(), false)
                : new ItemRefusals.OfSpecies(Set.of(named.species()),
                        new SpeciesRules(classInfo.slug(), level, isCaster(), holdsShield()).castsASpell(named));
        ClassLevel of = new ClassLevel(classInfo, subclass(), level);
        return new ItemRules(of, isCaster(), spellRules(), choices.feats(), species);
    }

    /**
     * A hero of this kit as far as what its items do depends on it.
     *
     * @param base the scores at creation, before the background and the increases of the levels
     * @param held what it would hold and wear with no item
     */
    public Wearing wearing(AbilityScores base, Held held) {
        AbilityScores own = grown(base);
        AbilityScores raised = choices.sheetScores() == null ? items.raised(own) : own;
        AbilityScores worn = items.set(raised);
        ArmorInfo bare = held.armor() != null ? held.armor() : ruleArmor(own);
        ArmorInfo without = held.armor() != null ? held.armor() : ruleArmor(worn);
        ArmorInfo armor = held.armor() != null ? held.armor() : armorFor(base);
        boolean shield = held.shield() || items.protection().shield();
        WeaponInfo weapon = weaponOf(held);
        return new Wearing(
                new Wearing.Arms(weapon, held.twoHanded(), secondBeside(weapon, shield)),
                new Wearing.Worn(bare, without, armor, held.armor() != null, shield, held.shieldDeclined()),
                new Wearing.Scores(own, raised, worn),
                hasSpellAttack(),
                choices.sheetScores() != null);
    }

    /**
     * What a hero would hold and wear with no item.
     *
     * @param weapon the main weapon of a martial hero; not looked at for a caster and a monk, whose weapon is given
     * @param armor the armor the person named; null for what the rule gives
     * @param shield it carries a shield of its own
     * @param shieldDeclined the person said it carries none
     */
    public record Held(WeaponInfo weapon, boolean twoHanded, ArmorInfo armor, boolean shield, boolean shieldDeclined) {}

    private WeaponInfo weaponOf(Held held) {
        if (isCaster()) {
            return magic.casterPackage().weapon();
        }
        return MONK.equals(classInfo.slug()) ? monkUnarmedStrike() : held.weapon();
    }

    private SecondWeapon secondBeside(WeaponInfo weapon, boolean shield) {
        if (isCaster()) {
            return null;
        }
        return MONK.equals(classInfo.slug()) ? monkSecondWeapon() : secondWeapons.beside(weapon, shield);
    }

    /** What the items add to the hero: nothing to hit with spells for one who holds no spell with an attack roll. */
    private HeroItems carried() {
        return hasSpellAttack() ? items : items.withoutSpellAttack();
    }

    private boolean hasSpellAttack() {
        return holdsSpellAttack(magic.casterPackage(), magic.gishSpellcasting());
    }

    /** Whether a spell that the package or the class's own casting holds rolls to hit; both may be null. */
    static boolean holdsSpellAttack(CasterPackage pkg, SpellcastingSpec gish) {
        return held(pkg, gish).anyMatch(ItemRules::rollsToHit);
    }

    /** The ids of the cantrips and spells that its class gives a hero of this kit: not those that its species adds. */
    public Set<String> classSpells() {
        return held(magic.casterPackage(), magic.gishSpellcasting()).map(Spell::id).collect(Collectors.toSet());
    }

    private static Stream<Spell> held(CasterPackage pkg, SpellcastingSpec gish) {
        if (pkg != null) {
            return Stream.concat(pkg.cantrips().stream(), pkg.everySpell().stream());
        }
        return gish == null ? Stream.empty() : Stream.concat(gish.cantrips().stream(), gish.spells().stream());
    }

    public int level() {
        return level;
    }

    /** The habits the kit builds its heroes with. */
    public HeroHabits habits() {
        return table.habits();
    }

    /** The SRD subclass a hero of the class takes. */
    public String subclass() {
        return SUBCLASS.get(classInfo.slug());
    }

    /** The class table's values at the level; all zero for a caster, whose abilities come from its package. */
    public BuildProgression progression() {
        return table.progression();
    }

    /** Whether heroes of the class are built from a fixed spell and gear package. */
    public boolean isCaster() {
        return magic.casterPackage() != null;
    }

    /** The caster's package; null for a martial class. */
    public CasterPackage casterPackage() {
        return magic.casterPackage();
    }

    /**
     * The short spell list of a martial class that has one, else null: the Paladin's with its slots, the Ranger's with
     * slots only where the kit's habits give them.
     */
    public SpellcastingSpec gishSpellcasting() {
        return magic.gishSpellcasting();
    }

    /** What a hero of the class may choose among its spells at this level. */
    public SpellRules spellRules() {
        return spellcraft.rules();
    }

    /**
     * The ids of the spells the class or its fixed subclass has always prepared at the kit's level, among those the
     * simulator knows: a hero may hold such a spell beside the ones it prepares.
     */
    public Set<String> alwaysPrepared() {
        return magic.alwaysPrepared();
    }

    /** Whether this hero of the kit spent a level 1 slot on Mage Armor before its first fight. */
    public boolean castMageArmor(Combatant hero) {
        return isCaster() && hero.slotCount(1) < magic.casterPackage().slots().stream()
                .filter(slot -> slot.level() == 1)
                .mapToInt(SpellcastingSpec.Slot::count)
                .sum();
    }

    /** Whether the class has the Fighting Style feature at the kit's level (per the seed: fighter 1, paladin and ranger 2). */
    public boolean hasFightingStyle() {
        return classInfo.hasFeature(classInfo.slug() + FIGHTING_STYLE_FEATURE, level);
    }

    /** What a person may name as the weapon masteries of a hero of this kit. */
    public MasteryRules masteryRules() {
        return new MasteryRules(new ClassLevel(classInfo(), subclass(), level));
    }

    /** What a hero of this kit may choose among feats. */
    public FeatRules featRules() {
        return new FeatRules(classInfo, level);
    }

    /** The Fighting Styles the hero has from named style feats, which are beside the one of its build. */
    public Set<FightingStyle> featStyles() {
        Set<FightingStyle> styles = EnumSet.noneOf(FightingStyle.class);
        choices.feats().feats().forEach(choice -> choice.feat().style().ifPresent(styles::add));
        return styles;
    }

    /**
     * What the named feats give a hero of this kit beside scores: the styles of its style feats, and what Alert and Savage
     * Attacker do in a fight. The other feats do nothing there, or are not played yet.
     */
    private FeatGrants featGrants() {
        FeatChoices named = choices.feats();
        if (FeatChoices.NONE.equals(named)) {
            return FeatGrants.NONE;
        }
        List<FeatureFactory> features = new ArrayList<>();
        if (named.background() != null) {
            boolean swaps = named.feats().stream()
                    .filter(choice -> choice.from() == FeatChoice.Source.BACKGROUND)
                    .allMatch(FeatChoice::swaps);
            feature(named.background().background().feat(), swaps).ifPresent(features::add);
        }
        named.feats().stream()
                .filter(choice -> choice.from() != FeatChoice.Source.BACKGROUND)
                .forEach(choice -> feature(choice.feat(), choice.swaps()).ifPresent(features::add));
        return new FeatGrants(featStyles(), features);
    }

    private static Optional<FeatureFactory> feature(Feat feat, boolean swaps) {
        return switch (feat) {
            case ALERT -> Optional.of(() -> new AlertFeature(swaps));
            case SAVAGE_ATTACKER -> Optional.of(SavageAttackerFeature::new);
            default -> Optional.empty();
        };
    }

    /**
     * The one style a build of this class is recorded with once the style it names no longer changes the hero; empty
     * while the choice still matters. From the level of the Champion's second Fighting Style a fighter has every style
     * that does something for it, whichever it names: Defense in its armor, and Great Weapon Fighting or Archery by
     * its weapon (the two never fit one weapon, so there are never more than two). Such a build is recorded with the
     * first of them in the order the second style is taken, so that one hero has one genome.
     *
     * @param twoHanded the build holds a versatile weapon in two hands (a Two-Handed weapon always is)
     * @param armored the build wears armor
     */
    public Optional<FightingStyle> settledStyle(WeaponInfo weapon, boolean twoHanded, boolean armored) {
        if (!CharacterCompiler.hasSecondFightingStyle(classInfo, subclass(), level)) {
            return Optional.empty();
        }
        return CharacterCompiler.nextStyle(featStyles(), weapon, twoHanded, armored);
    }

    /**
     * The scores of a hero of this class at this level, from the scores it was created with; those of its sheet, whatever
     * it was created with, for a hero a person gave a sheet ({@link HeroChoices}). A person's own scores at creation
     * take the place of {@code base}. Its items come last: what a manual or a tome adds (a sheet has that already), then
     * what a belt or another item sets.
     */
    public AbilityScores scores(AbilityScores base) {
        AbilityScores own = grown(base);
        return items.set(choices.sheetScores() == null ? items.raised(own) : own);
    }

    /** The scores without any item. */
    private AbilityScores grown(AbilityScores base) {
        if (choices.sheetScores() != null) {
            return choices.sheetScores();
        }
        AbilityScores grown = choices.baseScores() == null && FeatChoices.NONE.equals(choices.feats())
                ? AbilityProgression.at(base, classInfo.featLevels(), level)
                : AbilityProgression.walk(base, choices, classInfo, level).scores();
        return AbilityProgression.withClassFeatures(grown, classInfo, level);
    }

    /**
     * The armor a hero of this class with these starting scores wears at this level when nobody chose one for it: the
     * best the class is trained for, the level can pay for and the hero is strong enough for (see {@link ArmorChoice}).
     * Null for a hero that goes unarmored: a barbarian (Unarmored Defense), and a class trained for no armor.
     *
     * <p>An item that is the hero's armor is worn instead. Mithral is worn only where it lets the hero wear an armor that
     * gives more than the one it would wear without: it never costs Armor Class.
     */
    public ArmorInfo armorFor(AbilityScores base) {
        List<String> ownArmor = items.protection().ownArmor();
        AbilityScores scores = scores(base);
        if (!ownArmor.isEmpty()) {
            return itemArmor(ownArmor, scores);
        }
        ArmorInfo plain = ruleArmor(scores);
        if (items.protection().anyStrength() && !BARBARIAN.equals(classInfo.slug())) {
            ArmorInfo mithral = mithralArmor(scores);
            if (mithral != null && armorClass(mithral, scores) > armorClass(plain, scores)) {
                return mithral;
            }
        }
        return plain;
    }

    /** The best Medium or Heavy armor the hero could have made of mithral, which asks for no Strength. */
    private ArmorInfo mithralArmor(AbilityScores scores) {
        List<ArmorInfo> heavier = armors.stream()
                .filter(armor -> armor.category() == ArmorInfo.Category.MEDIUM || armor.category() == ArmorInfo.Category.HEAVY)
                .toList();
        return ArmorChoice.best(heavier, classInfo.training(), scores, level, false);
    }

    /** The Armor Class that the armor alone gives at these scores; of none, that of a bare body. */
    private static int armorClass(ArmorInfo armor, AbilityScores scores) {
        int dex = scores.modifier(Ability.DEX);
        return armor == null ? UNARMORED_ARMOR_CLASS + dex : armor.baseAc() + armor.dexBonus(dex);
    }

    private ArmorInfo ruleArmor(AbilityScores scores) {
        return BARBARIAN.equals(classInfo.slug()) ? null : ArmorChoice.best(armors, classInfo.training(), scores, level);
    }

    /** The armor an item is, of those it may be made as: the best that does not slow the hero, whatever it is trained for. */
    private ArmorInfo itemArmor(List<String> names, AbilityScores scores) {
        int dexMod = scores.modifier(Ability.DEX);
        List<ArmorInfo> made = armors.stream().filter(armor -> names.contains(armor.name())).toList();
        List<ArmorInfo> light = made.stream().filter(armor -> !armor.isTooHeavyFor(scores.str())).toList();
        return Picks.firstMax(light.isEmpty() ? made : light, armor -> armor.baseAc() + armor.dexBonus(dexMod)).orElseThrow();
    }

    /**
     * A martial hero of the class. A monk fights unarmored with its Unarmed Strike whatever loadout it is handed. For
     * every other class the loadout must be one the class may use: armor and a shield it is trained for, and a weapon
     * it is proficient with. Beside its weapon it carries the one that goes with it ({@link SecondWeapons}).
     *
     * @param base the scores at creation, before the background and the increases of the levels
     * @throws IllegalArgumentException if the class is a caster, or may not use the loadout
     */
    public Combatant martial(String id, String name, Side side, Cell position, AbilityScores base, Loadout loadout) {
        if (isCaster()) {
            throw new IllegalArgumentException(classInfo.slug() + " is built from its caster package");
        }
        if (MONK.equals(classInfo.slug())) {
            return ofItsSpecies(CharacterCompiler.compile(BuildSpec.builder(name, classInfo, level, scores(base), monkUnarmedStrike())
                    .id(id).side(side).subclass(subclass())
                    .secondWeapon(monkSecondWeapon())
                    .unarmoredDefense(UnarmoredDefense.MONK)
                    .progression(table.progression())
                    .habits(table.habits())
                    .position(position)
                    .featGrants(featGrants())
                    .items(carried())
                    .build()), monkUnarmedStrike(), false);
        }
        requireLegal(loadout);
        return ofItsSpecies(
                CharacterCompiler.compile(martialSpec(id, name, side, position, base, loadout)), loadout.weapon(), loadout.shield());
    }

    /**
     * The Fighting Styles a hero of the kit who fights with its own weapon has with this loadout, those of its named style
     * feats among them; not for a caster or a monk.
     */
    public Set<FightingStyle> stylesInUse(AbilityScores base, Loadout loadout) {
        return CharacterCompiler.fightingStyles(martialSpec("styles", "styles", Side.PARTY, new Cell(0, 0), base, loadout));
    }

    private BuildSpec martialSpec(String id, String name, Side side, Cell position, AbilityScores base, Loadout loadout) {
        BuildSpec.Builder spec = BuildSpec.builder(name, classInfo(), level, scores(base), loadout.weapon())
                .id(id).side(side).subclass(subclass())
                .secondWeapon(secondWeapons.beside(loadout.weapon(), loadout.shield()))
                .twoHanded(loadout.twoHanded())
                .shield(loadout.shield())
                .progression(table.progression())
                .habits(table.habits())
                .position(position)
                .featGrants(featGrants())
                .items(carried())
                .learned(choices.masteries());
        if (loadout.armor() != null) {
            spec.armor(asWorn(loadout.armor()));
        }
        if (loadout.style() != null && hasFightingStyle()) {
            spec.fightingStyle(loadout.style());
        }
        if (BARBARIAN.equals(classInfo.slug())) {
            spec.unarmoredDefense(UnarmoredDefense.BARBARIAN);
        }
        if (magic.gishSpellcasting() != null) {
            spec.spellcasting(magic.gishSpellcasting());
        }
        return spec.build();
    }

    /**
     * A caster hero of the class, from its package and in the armor {@link #armorFor} gives it.
     *
     * @param base the scores at creation, before the background and the increases of the levels
     * @throws IllegalArgumentException if the class is not a caster
     */
    public Combatant caster(String id, String name, Side side, Cell position, AbilityScores base) {
        if (!isCaster()) {
            throw new IllegalArgumentException(classInfo.slug() + " has no caster package");
        }
        CasterPackage pkg = magic.casterPackage();
        CasterBuildSpec.Builder spec = CasterBuildSpec.builder(name, classInfo, level, scores(base), pkg.weapon(), pkg.spellAbility());
        return ofItsSpecies(CasterCompiler.compile(spec
                .id(id).side(side).subclass(subclass())
                .armor(asWorn(armorFor(base))).shield(pkg.shield() || items.protection().shield())
                .items(carried())
                .cantrips(pkg.cantrips()).spells(pkg.everySpell()).slots(pkg.slots())
                .resources(pkg.everyResource()).features(Stream.concat(pkg.features().stream(), featGrants().features().stream()).toList())
                .shortRestSlots(pkg.shortRestSlots()).extraHp(pkg.extraHp())
                .unarmoredAcAbility(pkg.unarmoredAcAbility())
                .mageArmor(pkg.mageArmor())
                .habits(table.habits())
                .position(position)
                .build()), pkg.weapon(), pkg.shield());
    }

    /** The compiled hero with the traits of the species that was named for it, if one was. */
    private Combatant ofItsSpecies(Combatant hero, WeaponInfo weapon, boolean ownShield) {
        if (choices.species() == null) {
            return hero;
        }
        HabitCasting.Carried carried =
                new HabitCasting.Carried(classInfo.slug(), weapon, ownShield || carried().protection().shield());
        return new Combatant(SpeciesLayer.lay(hero.spec(), choices.species(), table.habits(), carried));
    }

    /** The armor as the hero wears it: without its Strength requirement where an item takes that away. */
    public ArmorInfo asWorn(ArmorInfo armor) {
        return armor != null && items.protection().anyStrength() ? armor.withoutStrengthRequirement() : armor;
    }

    private void requireLegal(Loadout loadout) {
        if (loadout.armor() != null && !classInfo.training().canWear(loadout.armor())
                && !items.protection().ownArmor().contains(loadout.armor().name())) {
            throw illegal("armor", loadout.armor().name());
        }
        if (loadout.shield() && !classInfo.training().canUseShield()) {
            throw illegal("a shield", "Shield");
        }
        if (!classInfo().training().isProficientWith(loadout.weapon())) {
            throw illegal("a weapon", loadout.weapon().name());
        }
    }

    private IllegalArgumentException illegal(String what, String name) {
        return new IllegalArgumentException("a " + classInfo.slug() + " may not use " + what + " it is not trained with: " + name);
    }

    /**
     * The Monk's unarmed strike: one Martial Arts die, the die of the monk's level in the seed's class table, with
     * Dexterity or Strength, whichever is better (finesse).
     */
    private WeaponInfo monkUnarmedStrike() {
        return new WeaponInfo(WeaponInfo.UNARMED_STRIKE, WeaponInfo.Category.SIMPLE, AttackKind.MELEE, 1,
                table.progression().martialArtsDie(), DamageType.BLUDGEONING, EnumSet.of(WeaponProperty.FINESSE), null, null, null, null);
    }

    private SecondWeapon monkSecondWeapon() {
        return new SecondWeapon(asMonkWeapon(secondWeapons.besideMelee()), true);
    }

    /**
     * A Monk weapon with the Martial Arts die. The seed: "You can roll 1d6 in place of the normal damage of your Unarmed Strike
     * or Monk weapons", which are the "Simple Melee weapons" and the Martial ones with the Light property. A dagger deals less.
     */
    private WeaponInfo asMonkWeapon(WeaponInfo weapon) {
        return new WeaponInfo(weapon.name(), weapon.category(), weapon.range(), 1, table.progression().martialArtsDie(),
                weapon.damageType(), weapon.properties(), null, null, weapon.rangeNormalFt(), weapon.rangeLongFt());
    }
}
