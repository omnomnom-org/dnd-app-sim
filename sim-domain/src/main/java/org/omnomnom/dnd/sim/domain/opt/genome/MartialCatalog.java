package org.omnomnom.dnd.sim.domain.opt.genome;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellcastingSpec;
import org.omnomnom.dnd.sim.domain.content.BuildProgression;
import org.omnomnom.dnd.sim.domain.content.ClassInfo;
import org.omnomnom.dnd.sim.domain.content.ContentSource;
import org.omnomnom.dnd.sim.domain.content.build.CasterPackage;
import org.omnomnom.dnd.sim.domain.content.build.ClassKit;
import org.omnomnom.dnd.sim.domain.content.equipment.ArmorInfo;
import org.omnomnom.dnd.sim.domain.content.equipment.Gear;
import org.omnomnom.dnd.sim.domain.content.equipment.WeaponInfo;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterCatalog;
import org.omnomnom.dnd.sim.domain.scenario.Scenario;
import org.omnomnom.dnd.sim.domain.scenario.ScenarioLibrary;

/**
 * The options a {@link Genome} draws from, resolved from the content source once at a given level and immutable
 * afterwards (safe to share across threads): the eight weapons, six armors, the kit each class is built from (class
 * data, caster packages, the Paladin's gish spells) and the scenario library the builds are scored against.
 */
public final class MartialCatalog {

    private static final List<String> WEAPON_NAMES =
            List.of(Gear.GREATAXE, Gear.GREATSWORD, Gear.LONGSWORD, Gear.RAPIER, Gear.SHORTSWORD, Gear.HANDAXE, Gear.LONGBOW, Gear.SHORTBOW);
    private static final List<String> ARMOR_NAMES = List.of(
            Gear.STUDDED_LEATHER_ARMOR, Gear.CHAIN_SHIRT, Gear.BREASTPLATE, Gear.CHAIN_MAIL, Gear.SPLINT_ARMOR, Gear.PLATE_ARMOR);

    /**
     * The armor a martial wears when its genome names none it may wear: the heaviest its class is trained for among the
     * catalog's armors for fighter and paladin (equipment has no price here), light armor for rogue and ranger. Barbarian
     * and monk fight unarmored and have no entry.
     */
    private static final Map<BuildClass, String> DEFAULT_ARMOR = new EnumMap<>(BuildClass.class);

    static {
        DEFAULT_ARMOR.put(BuildClass.FIGHTER, Gear.PLATE_ARMOR);
        DEFAULT_ARMOR.put(BuildClass.ROGUE, Gear.STUDDED_LEATHER_ARMOR);
        DEFAULT_ARMOR.put(BuildClass.RANGER, Gear.STUDDED_LEATHER_ARMOR);
        DEFAULT_ARMOR.put(BuildClass.PALADIN, Gear.PLATE_ARMOR);
    }

    private final int level;
    private final List<WeaponInfo> weapons;
    private final List<ArmorInfo> armors;
    private final Map<BuildClass, ClassKit> kits;
    private final List<Scenario> scenarios;

    private MartialCatalog(int level, List<WeaponInfo> weapons, List<ArmorInfo> armors, Map<BuildClass, ClassKit> kits,
            List<Scenario> scenarios) {
        this.level = level;
        this.weapons = List.copyOf(weapons);
        this.armors = List.copyOf(armors);
        this.kits = Map.copyOf(kits);
        this.scenarios = List.copyOf(scenarios);
    }

    /** Resolve the catalog for a hero level (3, 5, 11 or 17 are the supported checkpoints). */
    public static MartialCatalog load(ContentSource source, MonsterCatalog monsters, int level) {
        List<WeaponInfo> weapons = WEAPON_NAMES.stream().map(source::weapon).toList();
        List<ArmorInfo> armors = ARMOR_NAMES.stream().map(source::armor).toList();
        Map<BuildClass, ClassKit> kits = new EnumMap<>(BuildClass.class);
        for (BuildClass c : BuildClass.ALL_CLASSES) {
            ClassKit kit = ClassKit.load(source, c.code(), level);
            if (kit.isCaster() != c.isCaster()) {
                throw new IllegalStateException("the kit of " + c.code() + " and the class disagree on whether it is a caster");
            }
            kits.put(c, kit);
        }
        List<Scenario> scenarios = ScenarioLibrary.load(monsters, source.xpByChallengeRating(), level);
        return new MartialCatalog(level, weapons, armors, kits, scenarios);
    }

    public int level() {
        return level;
    }

    public List<WeaponInfo> weapons() {
        return weapons;
    }

    public List<ArmorInfo> armors() {
        return armors;
    }

    public WeaponInfo weaponByName(String name) {
        return weapons.stream().filter(w -> w.name().equals(name)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("weapon not in catalog: " + name));
    }

    public ArmorInfo armorByName(String name) {
        return armors.stream().filter(a -> a.name().equals(name)).findFirst()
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

    /** The armor a martial of this class wears when its genome names none it may wear; null for a class that wears none. */
    public String defaultArmorFor(BuildClass martial) {
        return DEFAULT_ARMOR.get(martial);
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

    /** Slots plus a short spell list for a gish (the Paladin), else null. */
    public SpellcastingSpec gishSpellcastingFor(BuildClass c) {
        return kitFor(c).gishSpellcasting();
    }

    /** The scenario library a build is evaluated against. */
    public List<Scenario> scenarios() {
        return scenarios;
    }
}
