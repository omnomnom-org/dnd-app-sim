package org.omnomnom.dnd.sim.domain.content.build;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.IntUnaryOperator;
import java.util.function.Predicate;
import java.util.stream.Stream;
import org.omnomnom.dnd.sim.domain.combat.AttackKind;
import org.omnomnom.dnd.sim.domain.combat.Mastery;
import org.omnomnom.dnd.sim.domain.content.ClassInfo;
import org.omnomnom.dnd.sim.domain.content.ContentSource;
import org.omnomnom.dnd.sim.domain.content.equipment.Gear;
import org.omnomnom.dnd.sim.domain.content.equipment.WeaponInfo;
import org.omnomnom.dnd.sim.domain.core.Tiers;

/**
 * Who can use the mastery property of which weapon. A class with Weapon Mastery has learned a number of kinds of weapons: a
 * fighter the number of its table among Simple and Martial weapons, a barbarian the number of its table among Simple and Martial
 * Melee ones, a paladin, a ranger and a rogue two that they are proficient with. Which two or more the standard hero has learned:
 * the main weapon, the second one, and then a fixed row of its class until the number is full.
 */
final class Masteries {

    private static final String TACTICAL_MASTER = "fighter-tactical-master";

    /** The properties that Tactical Master may put in the place of a weapon's own. */
    private static final Set<Mastery> OF_TACTICAL_MASTER = Set.of(Mastery.PUSH, Mastery.SAP, Mastery.SLOW);

    /**
     * The Weapon Mastery of one class.
     *
     * @param feature its feature in the seed
     * @param kinds how many kinds of weapons at a level of the class
     * @param beyondProficiency whether a kind may be one that the class is not proficient with
     * @param allowed which weapons may be a kind, beside proficiency
     * @param row the weapons the standard hero learns after those it carries
     */
    private record Grant(String feature, IntUnaryOperator kinds, boolean beyondProficiency, Predicate<WeaponInfo> allowed,
            List<String> row) {

        static Grant proficient(String feature, String first, String second) {
            return new Grant(feature, level -> 2, false, weapon -> true, List.of(first, second));
        }

        boolean allows(ClassInfo of, WeaponInfo weapon) {
            return allowed.test(weapon) && proficientIfNeedBe(of, weapon);
        }

        boolean proficientIfNeedBe(ClassInfo of, WeaponInfo weapon) {
            return beyondProficiency || of.training().isProficientWith(weapon);
        }
    }

    private static final List<Grant> GRANTS = List.of(
            new Grant("fighter-weapon-mastery", level -> Tiers.pick(level, 3, Tiers.from(4, 4), Tiers.from(10, 5), Tiers.from(16, 6)),
                    true, weapon -> true,
                    List.of(Gear.GREATSWORD, Gear.LONGSWORD, Gear.LONGBOW, Gear.JAVELIN, Gear.SHORTSWORD, Gear.GREATAXE)),
            new Grant("barbarian-weapon-mastery", level -> Tiers.pick(level, 2, Tiers.from(4, 3), Tiers.from(10, 4)),
                    true, weapon -> weapon.range() == AttackKind.MELEE,
                    List.of(Gear.GREATAXE, Gear.HANDAXE, Gear.GREATSWORD, Gear.LONGSWORD)),
            Grant.proficient("paladin-weapon-mastery", Gear.LONGSWORD, Gear.JAVELIN),
            Grant.proficient("ranger-weapon-mastery", Gear.LONGBOW, Gear.SHORTSWORD),
            Grant.proficient("rogue-weapon-mastery", Gear.RAPIER, Gear.SHORTBOW));

    private Masteries() {}

    /**
     * The names of the weapons whose property the hero uses: those that its build names, and where it names none, the standard
     * ones if its habits give it Weapon Mastery. None for a class that has no Weapon Mastery.
     */
    static Set<String> of(BuildSpec spec) {
        return grant(spec.classLevel())
                .map(grant -> {
                    if (spec.masteries() != null) {
                        return spec.masteries();
                    }
                    return spec.habits().weaponMastery() ? standard(spec, grant) : Set.<String>of();
                })
                .orElse(Set.of());
    }

    private static Optional<Grant> grant(ClassLevel of) {
        return GRANTS.stream().filter(grant -> of.has(grant.feature())).findFirst();
    }

    /** The kinds that a build names: each is the name of a weapon, and none stands twice. */
    static Set<String> named(ContentSource source, List<String> names) {
        Set<String> kinds = new LinkedHashSet<>();
        for (String name : names) {
            if (name == null) {
                throw new IllegalArgumentException("a weapon mastery is named null, which is no weapon: " + names);
            }
            if (!kinds.add(source.weapon(name).name())) {
                throw new IllegalArgumentException("a weapon mastery is named twice: " + name);
            }
        }
        return kinds;
    }

    /** How many kinds of weapons the class has learned at this level; none for a class without Weapon Mastery. */
    static int learned(ClassLevel of) {
        return grant(of).map(grant -> grant.kinds().applyAsInt(of.level())).orElse(0);
    }

    /** Why a weapon cannot be one of the kinds of a class that has Weapon Mastery; empty if it can. */
    static Optional<String> barred(ClassLevel of, WeaponInfo weapon) {
        return grant(of).filter(grant -> !grant.allows(of.classInfo(), weapon))
                .map(grant -> {
                    String who = "a " + of.classInfo().slug();
                    return grant.proficientIfNeedBe(of.classInfo(), weapon)
                            ? who + " masters Melee weapons only; the " + weapon.name() + " is a Ranged one"
                            : who + " is not proficient with the " + weapon.name();
                });
    }

    /** Those kinds, if the class has learned as many at this level. */
    static Set<String> within(ClassLevel of, Set<String> named) {
        int learned = learned(of);
        if (named.size() > learned) {
            throw new IllegalArgumentException("a " + of.classInfo().slug() + " of level " + of.level() + " has " + learned
                    + " weapon masteries, " + named.size() + " named: " + named.stream().sorted().toList());
        }
        return Set.copyOf(named);
    }

    /** The mastery property of a weapon that the hero carries, if it can use it; else null. */
    static Mastery property(BuildSpec spec, WeaponInfo weapon) {
        boolean learned = of(spec).contains(weapon.name())
                && grant(spec.classLevel()).filter(grant -> grant.allows(spec.classInfo(), weapon)).isPresent();
        return learned ? weapon.mastery() : null;
    }

    /**
     * What the hero may use in the place of that property, for one attack: nothing without Tactical Master, and nothing
     * while its habits give it no Weapon Mastery of their own, whatever weapons were named for it.
     */
    static Set<Mastery> instead(BuildSpec spec, Mastery own) {
        boolean may = own != null && spec.habits().weaponMastery() && spec.classLevel().has(TACTICAL_MASTER);
        return may ? OF_TACTICAL_MASTER : Set.of();
    }

    private static Set<String> standard(BuildSpec spec, Grant grant) {
        SecondWeapon second = spec.secondWeapon();
        Stream<WeaponInfo> carried = Stream.concat(Stream.of(spec.weapon()), Stream.ofNullable(second).map(SecondWeapon::weapon));
        Set<String> names = new LinkedHashSet<>();
        Stream.concat(carried.filter(weapon -> grant.allows(spec.classInfo(), weapon)).map(WeaponInfo::name), grant.row().stream())
                .distinct()
                .limit(grant.kinds().applyAsInt(spec.classLevel().level()))
                .forEach(names::add);
        return names;
    }
}
