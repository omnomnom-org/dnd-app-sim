package org.omnomnom.dnd.sim.domain.opt.genome;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.content.ClassTraining;
import org.omnomnom.dnd.sim.domain.content.build.ClassKit;
import org.omnomnom.dnd.sim.domain.content.build.FightingStyle;
import org.omnomnom.dnd.sim.domain.content.build.Loadout;
import org.omnomnom.dnd.sim.domain.content.equipment.ArmorInfo;
import org.omnomnom.dnd.sim.domain.content.equipment.WeaponInfo;
import org.omnomnom.dnd.sim.domain.content.equipment.WeaponProperty;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.rng.LabeledRandom;
import org.omnomnom.dnd.sim.domain.rng.Rng;

/**
 * Genome operators: random generation, repair, mutation, uniform crossover, and compiling a genome into a combatant.
 * Every operator draws from one labeled stream in a fixed order, so a seeded run is reproducible. The draws are those
 * of the TypeScript sim but for the fighting style: a style is drawn among the three that can do something, and for
 * every class that has the feature, where the TypeScript sim drew among four and for the fighter alone.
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
        return catalog.kitFor(g.classSlug()).scores(abilitiesFrom(g.abilityAssignment()));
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
        return refit(g, catalog);
    }

    /**
     * Repair a genome an operator made, with its armor left to the rule: armor is not a gene. Every random, mutated or
     * crossed genome wears what {@link ClassKit#armorFor} gives its class, its scores and the catalog's level.
     */
    private static Genome refit(Genome g, MartialCatalog catalog) {
        return repair(new Genome(g.classSlug(), g.abilityAssignment(), g.weaponName(), null, g.shield(), g.twoHanded(), g.fightingStyle()),
                catalog);
    }

    /**
     * Make a genome legal for its class, the same way every time. A weapon the class is not proficient with gives way to
     * the first weapon of the same kind (melee or ranged) in the catalog that it is proficient with. Armor the class may
     * wear is kept: it is the choice of whoever handed the genome in. A genome that names no armor, or armor its class
     * is not trained for, gets the armor the rule gives its class, scores and level ({@link ClassKit#armorFor}); a
     * barbarian (Unarmored Defense) and a class trained for no armor wear none. A shield is dropped by a class not
     * trained for shields. A two-handed weapon cannot be paired
     * with a shield; a versatile weapon is two-handed only without a shield. A class that has the Fighting Style
     * feature at the catalog's level keeps a style that does something for its weapon and armor and otherwise takes
     * Defense; a class without the feature has no style. From the level of the Champion's second Fighting Style a
     * fighter has every style that does something for it whichever it names, so its style is set to the one value
     * such builds are recorded with: two genomes that are one hero would otherwise have two keys. Casters keep their
     * fixed package, so their genome is returned unchanged.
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

    /** The genome's armor if its class may wear it, else the armor the rule gives the build; null for a build that wears none. */
    private static String legalArmor(Genome g, ClassTraining training, MartialCatalog catalog) {
        if (g.classSlug() == BuildClass.BARBARIAN) {
            return null; // Unarmored Defense
        }
        if (g.armorName() != null && training.canWear(catalog.armorByName(g.armorName()))) {
            return g.armorName();
        }
        ArmorInfo best = catalog.kitFor(g.classSlug()).armorFor(abilitiesFrom(g.abilityAssignment()));
        return best == null ? null : best.name();
    }

    /** Whether the class has the Fighting Style feature at the catalog's level (per the seed: fighter 1, paladin and ranger 2). */
    private static boolean hasFightingStyle(BuildClass c, MartialCatalog catalog) {
        return catalog.kitFor(c).hasFightingStyle();
    }

    /**
     * The genome's style if its class has the feature and the style does something for the build; else Defense (the
     * style the seed recommends, which helps any build in armor), or failing that the first style that does something.
     * Where the style a build names no longer changes the hero (a Champion with its second style), the genome takes
     * the one style such builds are recorded with ({@link ClassKit#settledStyle}): one hero, one key. A style the hero
     * already has from a feat is passed over; if none is left that helps, the genome has none.
     */
    private static FightingStyle legalStyle(Genome g, WeaponInfo weapon, boolean twoHanded, boolean armored, MartialCatalog catalog) {
        if (!hasFightingStyle(g.classSlug(), catalog)) {
            return null;
        }
        Optional<FightingStyle> settled = catalog.kitFor(g.classSlug()).settledStyle(weapon, twoHanded, armored);
        if (settled.isPresent()) {
            return settled.get();
        }
        FightingStyle pick = g.fightingStyle();
        Set<FightingStyle> held = catalog.kitFor(g.classSlug()).featStyles();
        if (pick != null && !held.contains(pick) && pick.doesSomethingFor(weapon, twoHanded, armored)) {
            return pick;
        }
        if (!held.contains(FightingStyle.DEFENSE) && FightingStyle.DEFENSE.doesSomethingFor(weapon, twoHanded, armored)) {
            return FightingStyle.DEFENSE;
        }
        return SELECTABLE_STYLES.stream()
                .filter(style -> !held.contains(style) && style.doesSomethingFor(weapon, twoHanded, armored))
                .findFirst().orElse(null);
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
        return refit(next, catalog);
    }

    /**
     * Uniform crossover of two genomes, gene by gene, then repair. Armor is not inherited (it follows from the child's
     * class and scores); the draw the armor gene had is still made, so that the genes after it draw what they drew
     * before.
     */
    public static Genome crossover(Genome a, Genome b, MartialCatalog catalog, LabeledRandom random, String label) {
        Rng rng = random.stream(label);
        // Evaluation order matters: one draw per gene, in field order.
        BuildClass classSlug = rng.next() < 0.5 ? a.classSlug() : b.classSlug();
        List<Integer> assignment = rng.next() < 0.5 ? a.abilityAssignment() : b.abilityAssignment();
        String weapon = rng.next() < 0.5 ? a.weaponName() : b.weaponName();
        rng.next();
        boolean shield = rng.next() < 0.5 ? a.shield() : b.shield();
        boolean twoHanded = rng.next() < 0.5 ? a.twoHanded() : b.twoHanded();
        FightingStyle style = rng.next() < 0.5 ? a.fightingStyle() : b.fightingStyle();
        return refit(new Genome(classSlug, assignment, weapon, null, shield, twoHanded, style), catalog);
    }

    /**
     * Compile a genome into a party-side combatant with the given id, from the kit of its class: the same assembly the
     * reference party's fillers go through. The genome is repaired first, so a genome from anywhere (a stored report, a
     * caller that skipped {@link #repair}) still compiles to a hero its class allows. A caster is built from its
     * class's package and a monk fights with its Unarmed Strike, so their gear genes are not looked at.
     */
    public static Combatant build(Genome genome, MartialCatalog catalog, String id) {
        Genome g = repair(genome, catalog);
        ClassKit kit = catalog.kitFor(g.classSlug());
        String name = g.classSlug().code() + " hero";
        AbilityScores base = abilitiesFrom(g.abilityAssignment());
        Cell origin = new Cell(0, 0);
        if (kit.isCaster()) {
            return kit.caster(id, name, Side.PARTY, origin, base);
        }
        return kit.martial(id, name, Side.PARTY, origin, base, loadout(g, catalog));
    }

    /** The Fighting Styles in effect for the hero of a genome; only for a class that fights with its own weapon. */
    public static Set<FightingStyle> stylesInUse(Genome genome, MartialCatalog catalog) {
        Genome g = repair(genome, catalog);
        return catalog.kitFor(g.classSlug()).stylesInUse(abilitiesFrom(g.abilityAssignment()), loadout(g, catalog));
    }

    private static Loadout loadout(Genome g, MartialCatalog catalog) {
        return new Loadout(catalog.weaponByName(g.weaponName()), g.twoHanded(),
                g.armorName() == null ? null : catalog.armorByName(g.armorName()), g.shield(), g.fightingStyle());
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
