package org.omnomnom.dnd.sim.domain.opt.genome;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import org.omnomnom.dnd.sim.domain.combat.HeroHabits;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellcastingSpec;
import org.omnomnom.dnd.sim.domain.content.BuildProgression;
import org.omnomnom.dnd.sim.domain.content.ClassInfo;
import org.omnomnom.dnd.sim.domain.content.ContentSource;
import org.omnomnom.dnd.sim.domain.content.build.ArmorChoice;
import org.omnomnom.dnd.sim.domain.content.build.CasterPackage;
import org.omnomnom.dnd.sim.domain.content.build.ClassKit;
import org.omnomnom.dnd.sim.domain.content.FeatureFidelity;
import org.omnomnom.dnd.sim.domain.content.equipment.ArmorInfo;
import org.omnomnom.dnd.sim.domain.content.equipment.Gear;
import org.omnomnom.dnd.sim.domain.content.equipment.WeaponInfo;
import org.omnomnom.dnd.sim.domain.content.item.ItemShelf;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterCatalog;
import org.omnomnom.dnd.sim.domain.scenario.Scenario;
import org.omnomnom.dnd.sim.domain.scenario.ScenarioLibrary;

/**
 * The options a {@link Genome} draws from, resolved from the content source once at a given level and immutable
 * afterwards (safe to share across threads): the eight weapons, eight armors, the kit each class is built from (class
 * data, caster packages, the Paladin's gish spells) and the scenario library the builds are scored against.
 */
public final class MartialCatalog {

    private static final List<String> WEAPON_NAMES =
            List.of(Gear.GREATAXE, Gear.GREATSWORD, Gear.LONGSWORD, Gear.RAPIER, Gear.SHORTSWORD, Gear.HANDAXE, Gear.LONGBOW, Gear.SHORTBOW);

    /**
     * The gear of the catalog: the weapons and armors a build draws from, and every weapon of the reference data by its
     * name, which a person may name without anybody here carrying it.
     */
    private record Armory(List<WeaponInfo> weapons, List<ArmorInfo> armors, Map<String, WeaponInfo> known) {

        private Armory {
            weapons = List.copyOf(weapons);
            armors = List.copyOf(armors);
            known = Map.copyOf(known);
        }
    }

    private final int level;
    private final Armory armory;
    private final Map<BuildClass, ClassKit> kits;
    private final List<Scenario> scenarios;
    private final List<Scenario> dayScenarios;
    private final List<FeatureFidelity> featureFidelity;
    private final ItemShelf items;

    private MartialCatalog(int level, Armory armory, Map<BuildClass, ClassKit> kits, List<Scenario> scenarios,
            List<Scenario> dayScenarios, List<FeatureFidelity> featureFidelity, ItemShelf items) {
        this.level = level;
        this.armory = armory;
        this.kits = Map.copyOf(kits);
        this.scenarios = List.copyOf(scenarios);
        this.dayScenarios = List.copyOf(dayScenarios);
        this.featureFidelity = List.copyOf(featureFidelity);
        this.items = items;
    }

    /** Resolve the catalog for a hero level (3, 5, 11 or 17 are the supported checkpoints). */
    public static MartialCatalog load(ContentSource source, MonsterCatalog monsters, int level) {
        return load(source, monsters, level, HeroHabits.STANDARD);
    }

    /**
     * The same with these habits instead of the standard ones: for tests and measurements, as nothing a person asks for
     * reaches it.
     */
    public static MartialCatalog load(ContentSource source, MonsterCatalog monsters, int level, HeroHabits habits) {
        List<WeaponInfo> weapons = WEAPON_NAMES.stream().map(source::weapon).toList();
        List<ArmorInfo> armors = ArmorChoice.CATALOG.stream().map(source::armor).toList();
        Map<BuildClass, ClassKit> kits = new EnumMap<>(BuildClass.class);
        for (BuildClass c : BuildClass.ALL_CLASSES) {
            ClassKit kit = ClassKit.load(source, c.code(), level, habits);
            if (kit.isCaster() != c.isCaster()) {
                throw new IllegalStateException("the kit of " + c.code() + " and the class disagree on whether it is a caster");
            }
            kits.put(c, kit);
        }
        List<Scenario> scenarios = ScenarioLibrary.load(monsters, source.xpByChallengeRating(), level);
        List<Scenario> day = ScenarioLibrary.day(monsters, source.xpByChallengeRating(), level);
        Armory armory = new Armory(weapons, armors,
                source.weapons().stream().collect(Collectors.toMap(WeaponInfo::name, weapon -> weapon)));
        return new MartialCatalog(level, armory, kits, scenarios, day, source.featureFidelity(), new ItemShelf(source.items()));
    }

    /** This catalog with the kit of one class exchanged: what a hero a person put together is built from. */
    public MartialCatalog with(BuildClass c, ClassKit kit) {
        Map<BuildClass, ClassKit> own = new EnumMap<>(kits);
        own.put(c, kit);
        return new MartialCatalog(level, armory, own, scenarios, dayScenarios, featureFidelity, items);
    }

    public int level() {
        return level;
    }

    /** How much of each class feature the simulator plays, whatever the level. */
    public List<FeatureFidelity> featureFidelity() {
        return featureFidelity;
    }

    /** Every magic item, whatever the level. */
    public ItemShelf items() {
        return items;
    }

    public List<WeaponInfo> weapons() {
        return armory.weapons();
    }

    public List<ArmorInfo> armors() {
        return armory.armors();
    }

    /** Any weapon of the reference data, whether or not a hero here carries it; empty if there is none of that name. */
    public Optional<WeaponInfo> knownWeapon(String name) {
        return Optional.ofNullable(armory.known().get(name));
    }

    public WeaponInfo weaponByName(String name) {
        return armory.weapons().stream().filter(w -> w.name().equals(name)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("weapon not in catalog: " + name));
    }

    public ArmorInfo armorByName(String name) {
        return armory.armors().stream().filter(a -> a.name().equals(name)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("armor not in catalog: " + name));
    }

    /** What heroes of a class are built from at the catalog's level; fillers of the reference party use the same kind of kit. */
    public ClassKit kitFor(BuildClass c) {
        return kits.get(c);
    }

    public ClassInfo classByName(BuildClass c) {
        return kitFor(c).classInfo();
    }

    public String subclassFor(BuildClass c) {
        return kitFor(c).subclass();
    }

    /** The class table's values at the catalog's level; all zero for a caster. */
    public BuildProgression progressionFor(BuildClass c) {
        return kitFor(c).progression();
    }

    public CasterPackage casterPackageFor(BuildClass caster) {
        CasterPackage p = kitFor(caster).casterPackage();
        if (p == null) {
            throw new IllegalArgumentException("caster package not in catalog: " + caster.code());
        }
        return p;
    }

    /** The short spell list of a martial class that has one ({@link ClassKit#gishSpellcasting}), else null. */
    public SpellcastingSpec gishSpellcastingFor(BuildClass c) {
        return kitFor(c).gishSpellcasting();
    }

    /** The scenario library a build is evaluated against. */
    public List<Scenario> scenarios() {
        return scenarios;
    }

    /** The fights of an adventuring day at the catalog's level: one of each shape, at Easy where the rule can make it there. */
    public List<Scenario> dayScenarios() {
        return dayScenarios;
    }
}
