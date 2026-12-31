package org.omnomnom.dnd.sim.domain.content;

import java.util.EnumSet;
import java.util.Set;
import org.omnomnom.dnd.sim.domain.content.equipment.ArmorInfo;
import org.omnomnom.dnd.sim.domain.content.equipment.WeaponInfo;

/**
 * The armor a class is trained to wear and the weapons it is proficient with, resolved from the seeds.
 *
 * @param armor the armor categories it may wear; {@link ArmorInfo.Category#SHIELD} stands for shields
 * @param weaponCategories the weapon categories it is proficient with as a whole
 * @param weapons single weapons it is proficient with beyond those categories, by equipment name
 */
public record ClassTraining(Set<ArmorInfo.Category> armor, Set<WeaponInfo.Category> weaponCategories, Set<String> weapons) {

    /** Training with every armor, shield and weapon, for tests and tools that do not look at legality. */
    public static final ClassTraining EVERYTHING = new ClassTraining(
            EnumSet.allOf(ArmorInfo.Category.class), EnumSet.allOf(WeaponInfo.Category.class), Set.of());

    public ClassTraining {
        armor = armor.isEmpty() ? Set.of() : Set.copyOf(EnumSet.copyOf(armor));
        weaponCategories = weaponCategories.isEmpty() ? Set.of() : Set.copyOf(EnumSet.copyOf(weaponCategories));
        weapons = Set.copyOf(weapons);
    }

    /** Whether the class may wear any armor; a shield is none. */
    public boolean wearsArmor() {
        return armor.stream().anyMatch(category -> category != ArmorInfo.Category.SHIELD);
    }

    /** Whether the class may wear this armor. */
    public boolean canWear(ArmorInfo candidate) {
        return armor.contains(candidate.category());
    }

    /** Whether the class may carry a shield. */
    public boolean canUseShield() {
        return armor.contains(ArmorInfo.Category.SHIELD);
    }

    /** Whether the class adds its proficiency bonus to attacks with this weapon. */
    public boolean isProficientWith(WeaponInfo weapon) {
        return weaponCategories.contains(weapon.category()) || weapons.contains(weapon.name());
    }
}
