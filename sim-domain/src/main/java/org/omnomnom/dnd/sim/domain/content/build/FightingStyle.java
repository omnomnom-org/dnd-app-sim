package org.omnomnom.dnd.sim.domain.content.build;

import org.omnomnom.dnd.sim.domain.combat.AttackKind;
import org.omnomnom.dnd.sim.domain.content.equipment.WeaponInfo;
import org.omnomnom.dnd.sim.domain.content.equipment.WeaponProperty;
import org.omnomnom.dnd.sim.domain.core.Coded;

/**
 * The Fighting Style feats of the seed. Each does what the seed's text says:
 *
 * <ul>
 *   <li>Archery: "You gain a +2 bonus to attack rolls you make with Ranged weapons."
 *   <li>Defense: "While you're wearing Light, Medium, or Heavy armor, you gain a +1 bonus to Armor Class."
 *   <li>Great Weapon Fighting: "When you roll damage for an attack you make with a Melee weapon that you are holding
 *       with two hands, you can treat any 1 or 2 on a damage die as a 3. The weapon must have the Two-Handed or
 *       Versatile property to gain this benefit."
 *   <li>Two-Weapon Fighting: "When you make an extra attack as a result of using a weapon that has the Light property,
 *       you can add your ability modifier to the damage of that attack if you aren't already adding it to the
 *       damage." No build fights with two weapons yet, so this style does nothing and no build is given it.
 * </ul>
 */
public enum FightingStyle implements Coded {
    ARCHERY("archery"),
    DEFENSE("defense"),
    GREAT_WEAPON("great-weapon"),
    TWO_WEAPON("two-weapon");

    private final String code;

    FightingStyle(String code) {
        this.code = code;
    }

    @Override
    public String code() {
        return code;
    }

    /**
     * Whether the style changes anything for a build with this weapon and armor.
     *
     * @param twoHanded the build holds a versatile weapon in two hands (a Two-Handed weapon always is)
     * @param armored the build wears armor (a shield alone is not armor)
     */
    public boolean doesSomethingFor(WeaponInfo weapon, boolean twoHanded, boolean armored) {
        return switch (this) {
            case ARCHERY -> weapon.range() == AttackKind.RANGED;
            case DEFENSE -> armored;
            case GREAT_WEAPON -> weapon.range() == AttackKind.MELEE && isHeldInTwoHands(weapon, twoHanded);
            case TWO_WEAPON -> false;
        };
    }

    private static boolean isHeldInTwoHands(WeaponInfo weapon, boolean twoHanded) {
        return weapon.has(WeaponProperty.TWO_HANDED) || (twoHanded && weapon.versatileDiceCount() != null);
    }
}
