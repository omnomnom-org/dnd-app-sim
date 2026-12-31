package org.omnomnom.dnd.sim.application.encounter;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.omnomnom.dnd.sim.application.error.SimException.FieldError;
import org.omnomnom.dnd.sim.application.error.UnprocessableException;
import org.omnomnom.dnd.sim.application.evaluation.GenomeInput;
import org.omnomnom.dnd.sim.domain.content.ClassTraining;
import org.omnomnom.dnd.sim.domain.content.build.ClassKit;
import org.omnomnom.dnd.sim.domain.content.equipment.WeaponInfo;
import org.omnomnom.dnd.sim.domain.content.equipment.WeaponProperty;
import org.omnomnom.dnd.sim.domain.opt.genome.BuildClass;
import org.omnomnom.dnd.sim.domain.opt.genome.Genome;
import org.omnomnom.dnd.sim.domain.opt.genome.MartialCatalog;

/**
 * The gear and style of a hero somebody put together. What the person named is played as named or refused; what was left
 * out is taken from a build and yields to what was named.
 */
final class HeroGear {

    private static final String NOT_FITTING = "gear-does-not-fit";
    private static final String NOT_USED = "gear-not-used";

    /** How many errors one refusal of a party's gear names. */
    private static final int MOST_NAMED = 10;

    private HeroGear() {}

    /**
     * The genome asked for: the person's fields, and the build's for the rest. Armor is in no build.
     *
     * @param shieldItem whether a magic item named puts a shield on the arm, which counts like asking for one
     */
    static Genome wanted(GenomeInput given, Genome build, boolean shieldItem) {
        // A shield the person did not ask for gives way to a grip the person did ask for.
        boolean shield = given.shield() != null
                ? given.shield()
                : shieldItem || build.shield() && !Boolean.TRUE.equals(given.twoHanded());
        return new Genome(
                build.classSlug(),
                given.abilityAssignment() != null ? given.abilityAssignment() : build.abilityAssignment(),
                given.weaponName() != null ? given.weaponName() : build.weaponName(),
                given.armorName(),
                shield,
                given.twoHanded() != null ? given.twoHanded() : build.twoHanded(),
                given.fightingStyle() != null ? given.fightingStyle() : build.fightingStyle());
    }

    /**
     * Refuse gear a hero of the class would be handed and not use: that of a caster and of the monk is not looked at by
     * the simulator.
     */
    static void requireGearCounts(GenomeInput given, String scope) {
        BuildClass c = given.classSlug();
        if (!c.isCaster() && c != BuildClass.MONK) {
            return;
        }
        String why = c == BuildClass.MONK ? "a monk fights unarmored with its Unarmed Strike" : "a " + c.code() + " fights with the gear of its package";
        List<String> named = new ArrayList<>();
        addIf(named, given.weaponName(), "weaponName");
        addIf(named, given.armorName(), "armorName");
        addIf(named, given.shield(), "shield");
        addIf(named, given.twoHanded(), "twoHanded");
        addIf(named, given.fightingStyle(), "fightingStyle");
        refuse(NOT_USED, named.stream()
                .map(field -> new FieldError(scope + "." + field, why + "; leave " + field + " out", NOT_USED))
                .toList());
    }

    private static void addIf(List<String> named, Object value, String field) {
        if (value != null) {
            named.add(field);
        }
    }

    /**
     * Refuse a hero whose named gear or style the rules would change. A weapon that changed decides what else would, so
     * grip, shield and style are looked at only with the weapon the person named.
     *
     * @param played what the rules made of the genome asked for
     * @param catalog the hero's own catalog
     */
    static void requireAsGiven(GenomeInput given, Genome played, MartialCatalog catalog, String scope) {
        ClassKit kit = catalog.kitFor(given.classSlug());
        List<FieldError> errors = new ArrayList<>();
        boolean sameWeapon = given.weaponName() == null || given.weaponName().equals(played.weaponName());
        if (!sameWeapon) {
            errors.add(misfit(scope, "weaponName", "a " + given.classSlug().code() + " is not proficient with the "
                    + given.weaponName() + "; name another weapon or leave weaponName out"));
        }
        if (given.armorName() != null && !Objects.equals(given.armorName(), played.armorName())) {
            errors.add(misfit(scope, "armorName", armorWhy(given)));
        }
        if (sameWeapon) {
            WeaponInfo weapon = catalog.weaponByName(played.weaponName());
            checkShield(errors, given, played, kit.classInfo().training(), scope);
            checkGrip(errors, given, played, weapon, scope);
            checkStyle(errors, given, played, kit, weapon, scope);
        }
        refuse(NOT_FITTING, errors);
    }

    private static String armorWhy(GenomeInput given) {
        if (given.classSlug() == BuildClass.BARBARIAN) {
            return "a barbarian fights unarmored (Unarmored Defense); leave armorName out";
        }
        return "a " + given.classSlug().code() + " is not trained for " + given.armorName() + "; leave armorName out or name another";
    }

    private static void checkShield(List<FieldError> errors, GenomeInput given, Genome played, ClassTraining training, String scope) {
        if (given.shield() == null || given.shield() == played.shield()) {
            return;
        }
        errors.add(misfit(scope, "shield", training.canUseShield()
                ? "the " + played.weaponName() + " takes both hands; name a weapon for one hand or leave shield out"
                : "a " + given.classSlug().code() + " is not trained to use a shield; leave shield out"));
    }

    private static void checkGrip(List<FieldError> errors, GenomeInput given, Genome played, WeaponInfo weapon, String scope) {
        if (given.twoHanded() == null || given.twoHanded() == played.twoHanded()) {
            return;
        }
        String why;
        if (!given.twoHanded()) {
            why = "the " + weapon.name() + " takes both hands; name a weapon for one hand or leave twoHanded out";
        } else if (weapon.versatileDiceCount() == null && !weapon.properties().contains(WeaponProperty.TWO_HANDED)) {
            why = "the " + weapon.name() + " is held in one hand; leave twoHanded out";
        } else {
            why = "a shield takes one hand; leave twoHanded or shield out";
        }
        errors.add(misfit(scope, "twoHanded", why));
    }

    /** From the Champion's second style on every style that helps is had, whichever is named: nothing to refuse. */
    private static void checkStyle(List<FieldError> errors, GenomeInput given, Genome played, ClassKit kit, WeaponInfo weapon, String scope) {
        // A named style that a named feat gives too is refused as a feat taken twice, not as gear that does nothing.
        if (given.fightingStyle() == null || given.fightingStyle() == played.fightingStyle()
                || kit.featStyles().contains(given.fightingStyle())
                || kit.settledStyle(weapon, played.twoHanded(), played.armorName() != null).isPresent()) {
            return;
        }
        String why = kit.hasFightingStyle()
                ? given.fightingStyle().code() + " does nothing for this hero with the " + weapon.name() + "; name another style or leave it out"
                : "a " + given.classSlug().code() + " of level " + kit.level() + " has no Fighting Style; leave fightingStyle out";
        errors.add(misfit(scope, "fightingStyle", why));
    }

    private static FieldError misfit(String scope, String field, String why) {
        return new FieldError(scope + "." + field, why, NOT_FITTING);
    }

    /** Whether a member was refused for its gear, which the other members can be looked at after. */
    static boolean isAboutGear(UnprocessableException refusal) {
        return NOT_FITTING.equals(refusal.code()) || NOT_USED.equals(refusal.code());
    }

    /** Refuse what was gathered of a party's gear, if anything was. */
    static void refuseGathered(List<FieldError> errors) {
        if (!errors.isEmpty()) {
            refuse(errors.get(0).code(), errors.stream().limit(MOST_NAMED).toList());
        }
    }

    private static void refuse(String code, List<FieldError> errors) {
        if (!errors.isEmpty()) {
            throw new UnprocessableException(code, errors.get(0).message(), errors);
        }
    }
}
