package org.omnomnom.dnd.sim.domain.opt.genome;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import org.omnomnom.dnd.sim.domain.combat.AttackKind;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.content.ClassTraining;
import org.omnomnom.dnd.sim.domain.content.build.AbilityProgression;
import org.omnomnom.dnd.sim.domain.content.build.BuildSpec;
import org.omnomnom.dnd.sim.domain.content.build.CasterBuildSpec;
import org.omnomnom.dnd.sim.domain.content.build.CasterCompiler;
import org.omnomnom.dnd.sim.domain.content.build.CharacterCompiler;
import org.omnomnom.dnd.sim.domain.content.build.FightingStyle;
import org.omnomnom.dnd.sim.domain.content.build.UnarmoredDefense;
import org.omnomnom.dnd.sim.domain.content.equipment.WeaponInfo;
import org.omnomnom.dnd.sim.domain.content.equipment.WeaponProperty;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.rng.LabeledRandom;
import org.omnomnom.dnd.sim.domain.rng.Rng;

/**
 * Genome operators: random generation, repair, mutation, uniform crossover, and compiling a genome into a combatant.
 * Every operator draws from one labeled stream in a fixed order, so a seeded run is reproducible and matches the
 * TypeScript sim draw for draw.
 */
public final class Genomes {

    private Genomes() {}

    /** The 2024 standard array, assigned to the six abilities by a permutation. */
    private static final int[] STANDARD_ARRAY = {15, 14, 13, 12, 10, 8};

    /**
     * The styles a genome may draw. Two-Weapon Fighting is left out until a build can fight with two weapons: it would
     * do nothing, and a style that does nothing misleads the search.
     */
    private static final List<FightingStyle> SELECTABLE_STYLES =
            List.of(FightingStyle.ARCHERY, FightingStyle.DEFENSE, FightingStyle.GREAT_WEAPON);

    /** What the seed's "Fighting Style" feature of a class is called after the class's slug. */
    private static final String FIGHTING_STYLE_FEATURE = "-fighting-style";

    /**
     * The six ability scores a build starts from under an assignment permutation (str, dex, con, int, wis, cha order):
     * the standard array, before the background and the increases a hero gains with levels.
     */
    public static AbilityScores abilitiesFrom(List<Integer> assignment) {
        int[] a = new int[6];
        for (int i = 0; i < 6; i++) {
            a[i] = STANDARD_ARRAY[assignment.get(i)];
        }
        return AbilityScores.of(a[0], a[1], a[2], a[3], a[4], a[5]);
    }

    /**
     * The ability scores of the hero a genome compiles to at the catalog's level: the assigned standard array, raised
     * by a background and by an Ability Score Improvement at each level its class grants a feat.
     */
    public static AbilityScores abilitiesAt(Genome g, MartialCatalog catalog) {
        return AbilityProgression.at(
                abilitiesFrom(g.abilityAssignment()), catalog.classByName(g.classSlug()).featLevels(), catalog.level());
    }

    private static <T> T pick(List<T> list, Rng rng) {
        return list.get((int) Math.floor(rng.next() * list.size()));
    }

    private static List<Integer> shuffle(List<Integer> in, Rng rng) {
        List<Integer> a = new ArrayList<>(in);
        for (int i = a.size() - 1; i > 0; i--) {
            int j = (int) Math.floor(rng.next() * (i + 1));
            Integer t = a.get(i);
            a.set(i, a.get(j));
            a.set(j, t);
        }
        return a;
    }

    /** A random legal genome. {@code classes} restricts the class pool; null or empty means every class. */
    public static Genome randomGenome(MartialCatalog catalog, LabeledRandom random, String label, List<BuildClass> classes) {
        Rng rng = random.stream(label);
        BuildClass classSlug = pick(classPool(classes), rng);
        List<Integer> assignment = shuffle(List.of(0, 1, 2, 3, 4, 5), rng);
        WeaponInfo weapon = pick(catalog.weapons(), rng);
        FightingStyle style = hasFightingStyle(classSlug, catalog) ? pick(SELECTABLE_STYLES, rng) : null;
        Genome g = new Genome(classSlug, assignment, weapon.name(), null, false,
                weapon.properties().contains(WeaponProperty.TWO_HANDED), style);
        return repair(g, catalog);
    }

    /**
     * Make a genome legal for its class, the same way every time. A weapon the class is not proficient with gives way to
     * the first weapon of the same kind (melee or ranged) in the catalog that it is proficient with. Armor the class is
     * not trained for gives way to the class's default armor; a barbarian (Unarmored Defense) and a class trained for no
     * armor wear none. A shield is dropped by a class not trained for shields. A two-handed weapon cannot be paired
     * with a shield; a versatile weapon is two-handed only without a shield. A class that has the Fighting Style
     * feature at the catalog's level keeps a style that does something for its weapon and armor and otherwise takes
     * Defense; a class without the feature has no style. Casters keep their fixed package, so their genome is
     * returned unchanged.
     */
    public static Genome repair(Genome g, MartialCatalog catalog) {
        if (g.classSlug().isCaster()) {
            return g;
        }
        ClassTraining training = catalog.classByName(g.classSlug()).training();
        WeaponInfo weapon = proficientWeapon(catalog.weaponByName(g.weaponName()), training, catalog);
        boolean isTwoHandedWeapon = weapon.properties().contains(WeaponProperty.TWO_HANDED);
        boolean isVersatile = weapon.versatileDiceCount() != null;

        boolean shield = g.shield() && training.canUseShield();
        boolean twoHanded = g.twoHanded();
        if (isTwoHandedWeapon) {
            shield = false;
            twoHanded = true;
        } else if (!isVersatile) {
            twoHanded = false;
        } else if (shield) {
            twoHanded = false; // versatile: two-handed only makes sense without a shield
        }

        String armorName = legalArmor(g, training, catalog);
        FightingStyle style = legalStyle(g, weapon, twoHanded, armorName != null, catalog);
        return new Genome(g.classSlug(), g.abilityAssignment(), weapon.name(), armorName, shield, twoHanded, style);
    }

    /** The weapon itself if the class is proficient with it, else the catalog's first of its kind that the class is. */
    private static WeaponInfo proficientWeapon(WeaponInfo weapon, ClassTraining training, MartialCatalog catalog) {
        if (training.isProficientWith(weapon)) {
            return weapon;
        }
        List<WeaponInfo> proficient = catalog.weapons().stream().filter(training::isProficientWith).toList();
        return proficient.stream().filter(w -> w.range() == weapon.range()).findFirst()
                .or(() -> proficient.stream().findFirst())
                .orElseThrow(() -> new IllegalStateException("no weapon in the catalog the class is proficient with"));
    }

    /** The genome's armor if its class may wear it, else the class's default armor; null for a build that wears none. */
    private static String legalArmor(Genome g, ClassTraining training, MartialCatalog catalog) {
        if (g.classSlug() == BuildClass.BARBARIAN) {
            return null; // Unarmored Defense
        }
        if (g.armorName() != null && training.canWear(catalog.armorByName(g.armorName()))) {
            return g.armorName();
        }
        String fallback = catalog.defaultArmorFor(g.classSlug());
        return fallback != null && training.canWear(catalog.armorByName(fallback)) ? fallback : null;
    }

    /** Whether the class has the Fighting Style feature at the catalog's level (per the seed: fighter 1, paladin and ranger 2). */
    private static boolean hasFightingStyle(BuildClass c, MartialCatalog catalog) {
        return catalog.classByName(c).hasFeature(c.code() + FIGHTING_STYLE_FEATURE, catalog.level());
    }

    /**
     * The genome's style if its class has the feature and the style does something for the build; else Defense (the
     * style the seed recommends, which helps any build in armor), or failing that the first style that does something.
     */
    private static FightingStyle legalStyle(Genome g, WeaponInfo weapon, boolean twoHanded, boolean armored, MartialCatalog catalog) {
        if (!hasFightingStyle(g.classSlug(), catalog)) {
            return null;
        }
        FightingStyle pick = g.fightingStyle();
        if (pick != null && pick.doesSomethingFor(weapon, twoHanded, armored)) {
            return pick;
        }
        if (FightingStyle.DEFENSE.doesSomethingFor(weapon, twoHanded, armored)) {
            return FightingStyle.DEFENSE;
        }
        return SELECTABLE_STYLES.stream().filter(style -> style.doesSomethingFor(weapon, twoHanded, armored)).findFirst().orElse(null);
    }

    /** The class pool a random pick draws from: the restriction if there is one, else every class. */
    private static List<BuildClass> classPool(List<BuildClass> classes) {
        return classes == null || classes.isEmpty() ? BuildClass.ALL_CLASSES : classes;
    }

    /** Mutate one gene at random, returning a repaired genome. */
    public static Genome mutate(Genome g, MartialCatalog catalog, LabeledRandom random, String label, List<BuildClass> classes) {
        Rng rng = random.stream(label);
        List<BuildClass> pool = classPool(classes);
        int choice = (int) Math.floor(rng.next() * 6);
        Genome next = switch (choice) {
            case 0 -> new Genome(pick(pool, rng), g.abilityAssignment(), g.weaponName(), g.armorName(), g.shield(), g.twoHanded(), g.fightingStyle());
            case 1 -> {
                // Swap two ability assignments.
                int a = (int) Math.floor(rng.next() * 6);
                int b = (int) Math.floor(rng.next() * 6);
                List<Integer> assignment = new ArrayList<>(g.abilityAssignment());
                Integer t = assignment.get(a);
                assignment.set(a, assignment.get(b));
                assignment.set(b, t);
                yield new Genome(g.classSlug(), assignment, g.weaponName(), g.armorName(), g.shield(), g.twoHanded(), g.fightingStyle());
            }
            case 2 -> new Genome(g.classSlug(), g.abilityAssignment(), pick(catalog.weapons(), rng).name(), g.armorName(), g.shield(),
                    g.twoHanded(), g.fightingStyle());
            case 3 -> new Genome(g.classSlug(), g.abilityAssignment(), g.weaponName(), g.armorName(), !g.shield(), g.twoHanded(), g.fightingStyle());
            case 4 -> new Genome(g.classSlug(), g.abilityAssignment(), g.weaponName(), g.armorName(), g.shield(), !g.twoHanded(), g.fightingStyle());
            default -> new Genome(g.classSlug(), g.abilityAssignment(), g.weaponName(), g.armorName(), g.shield(), g.twoHanded(),
                    pick(SELECTABLE_STYLES, rng));
        };
        return repair(next, catalog);
    }

    /** Uniform crossover of two genomes, gene by gene, then repair. */
    public static Genome crossover(Genome a, Genome b, MartialCatalog catalog, LabeledRandom random, String label) {
        Rng rng = random.stream(label);
        // Evaluation order matters: one draw per gene, in field order.
        BuildClass classSlug = rng.next() < 0.5 ? a.classSlug() : b.classSlug();
        List<Integer> assignment = rng.next() < 0.5 ? a.abilityAssignment() : b.abilityAssignment();
        String weapon = rng.next() < 0.5 ? a.weaponName() : b.weaponName();
        String armor = rng.next() < 0.5 ? a.armorName() : b.armorName();
        boolean shield = rng.next() < 0.5 ? a.shield() : b.shield();
        boolean twoHanded = rng.next() < 0.5 ? a.twoHanded() : b.twoHanded();
        FightingStyle style = rng.next() < 0.5 ? a.fightingStyle() : b.fightingStyle();
        return repair(new Genome(classSlug, assignment, weapon, armor, shield, twoHanded, style), catalog);
    }

    /**
     * The Monk's unarmed strike: one Martial Arts die, the die of the monk's level in the seed's class table, with
     * Dexterity or Strength, whichever is better (finesse).
     */
    static WeaponInfo monkUnarmedStrike(int martialArtsDie) {
        Set<WeaponProperty> props = EnumSet.of(WeaponProperty.FINESSE);
        return new WeaponInfo("Unarmed Strike", WeaponInfo.Category.SIMPLE, AttackKind.MELEE, 1, martialArtsDie, DamageType.BLUDGEONING,
                props, null, null, null, null);
    }

    /**
     * Compile a genome into a party-side combatant with the given id. The genome is repaired first, so a genome from
     * anywhere (a stored report, a caller that skipped {@link #repair}) still compiles to a hero its class allows.
     */
    public static Combatant build(Genome genome, MartialCatalog catalog, String id) {
        Genome g = repair(genome, catalog);
        AbilityScores abilities = abilitiesAt(g, catalog);
        int level = catalog.level();
        BuildClass c = g.classSlug();
        String name = c.code() + " hero";

        if (c.isCaster()) {
            CasterPackage pkg = catalog.casterPackageFor(c);
            return CasterCompiler.compile(CasterBuildSpec.builder(name, catalog.classByName(c), level, abilities, pkg.weapon(), pkg.spellAbility())
                    .id(id).side(Side.PARTY).subclass(catalog.subclassFor(c))
                    .armor(pkg.armor()).shield(pkg.shield())
                    .cantrips(pkg.cantrips()).spells(pkg.spells()).slots(pkg.slots())
                    .resources(pkg.resources()).features(pkg.features())
                    .shortRestSlots(pkg.shortRestSlots()).extraHp(pkg.extraHp())
                    .unarmoredAcAbility(pkg.unarmoredAcAbility())
                    .mageArmor(pkg.mageArmor())
                    .build());
        }

        // The Monk fights unarmored (Unarmored Defense) with its unarmed strike, so the evolved weapon, armor and style
        // are ignored in favor of the monk kit.
        if (c == BuildClass.MONK) {
            return CharacterCompiler.compile(BuildSpec.builder("monk hero", catalog.classByName(c), level, abilities,
                            monkUnarmedStrike(catalog.progressionFor(c).martialArtsDie()))
                    .id(id).side(Side.PARTY).subclass(catalog.subclassFor(c))
                    .unarmoredDefense(UnarmoredDefense.MONK)
                    .progression(catalog.progressionFor(c))
                    .build());
        }

        BuildSpec.Builder spec = BuildSpec.builder(name, catalog.classByName(c), level, abilities, catalog.weaponByName(g.weaponName()))
                .id(id).side(Side.PARTY).subclass(catalog.subclassFor(c))
                .twoHanded(g.twoHanded())
                .shield(g.shield())
                .progression(catalog.progressionFor(c));
        if (g.armorName() != null) {
            spec.armor(catalog.armorByName(g.armorName()));
        }
        if (g.fightingStyle() != null) {
            spec.fightingStyle(g.fightingStyle());
        }
        if (c == BuildClass.BARBARIAN) {
            spec.unarmoredDefense(UnarmoredDefense.BARBARIAN);
        }
        // A gish (Paladin) also carries spell slots and a short spell list.
        if (catalog.gishSpellcastingFor(c) != null) {
            spec.spellcasting(catalog.gishSpellcastingFor(c));
        }
        return CharacterCompiler.compile(spec.build());
    }

    /** A stable string key for a genome (for caching and de-duplication). */
    public static String key(Genome g) {
        // Casters use a fixed gear/spell package, so only class and abilities vary.
        StringBuilder assignment = new StringBuilder();
        g.abilityAssignment().forEach(assignment::append);
        if (g.classSlug().isCaster()) {
            return g.classSlug().code() + "|" + assignment;
        }
        return String.join("|",
                g.classSlug().code(),
                assignment,
                g.weaponName(),
                g.armorName() != null ? g.armorName() : "-",
                g.shield() ? "S" : "-",
                g.twoHanded() ? "2H" : "1H",
                g.fightingStyle() != null ? g.fightingStyle().code() : "-");
    }
}
