package org.omnomnom.dnd.sim.domain.content.build;

import java.util.Optional;
import org.omnomnom.dnd.sim.domain.content.equipment.WeaponInfo;

/**
 * What a person may name as the weapon masteries of a hero of one class and level.
 *
 * @param of the hero's class with what it is proficient with, and its level
 */
public record MasteryRules(ClassLevel of) {

    /** How many kinds of weapons the hero may name; none for a class without Weapon Mastery. */
    public int learned() {
        return Masteries.learned(of);
    }

    /** Why this weapon cannot be named, for a class with Weapon Mastery; empty if it can. */
    public Optional<String> barred(WeaponInfo weapon) {
        return Masteries.barred(of, weapon);
    }
}
