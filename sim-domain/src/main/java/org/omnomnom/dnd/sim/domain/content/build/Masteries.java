package org.omnomnom.dnd.sim.domain.content.build;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.IntUnaryOperator;
import java.util.function.Predicate;
import java.util.stream.Stream;
import org.omnomnom.dnd.sim.domain.combat.AttackKind;
import org.omnomnom.dnd.sim.domain.combat.Mastery;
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

        boolean allows(BuildSpec spec, WeaponInfo weapon) {
            return allowed.test(weapon) && (beyondProficiency || spec.classInfo().training().isProficientWith(weapon));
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
        return GRANTS.stream()
                .filter(grant -> spec.classLevel().has(grant.feature()))
                .findFirst()
                .map(grant -> {
                    if (spec.masteries() != null) {
                        return spec.masteries();
                    }
                    return spec.habits().weaponMastery() ? standard(spec, grant) : Set.<String>of();
                })
                .orElse(Set.of());
    }

    /** The mastery property of a weapon that the hero carries, if it can use it; else null. */
    static Mastery property(BuildSpec spec, WeaponInfo weapon) {
        boolean learned = of(spec).contains(weapon.name())
                && GRANTS.stream().anyMatch(grant -> spec.classLevel().has(grant.feature()) && grant.allows(spec, weapon));
        return learned ? weapon.mastery() : null;
    }

    /** What the hero may use in the place of that property, for one attack: nothing without Tactical Master. */
    static Set<Mastery> instead(BuildSpec spec, Mastery own) {
        return own != null && spec.classLevel().has(TACTICAL_MASTER) ? OF_TACTICAL_MASTER : Set.of();
    }

    private static Set<String> standard(BuildSpec spec, Grant grant) {
        SecondWeapon second = spec.secondWeapon();
        Stream<WeaponInfo> carried = Stream.concat(Stream.of(spec.weapon()), Stream.ofNullable(second).map(SecondWeapon::weapon));
        Set<String> names = new LinkedHashSet<>();
        Stream.concat(carried.filter(weapon -> grant.allows(spec, weapon)).map(WeaponInfo::name), grant.row().stream())
                .distinct()
                .limit(grant.kinds().applyAsInt(spec.classLevel().level()))
                .forEach(names::add);
        return names;
    }
}
