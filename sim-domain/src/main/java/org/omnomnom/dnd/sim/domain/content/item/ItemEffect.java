package org.omnomnom.dnd.sim.domain.content.item;

import java.util.List;
import org.omnomnom.dnd.sim.domain.core.Ability;

/** One thing a magic item does that the simulator plays. The list is closed: an item with another effect is not played. */
public sealed interface ItemEffect {

    /** Added to the attack rolls and to the damage rolls of one weapon. */
    record Weapon(int bonus) implements ItemEffect {}

    /**
     * Added to Armor Class.
     *
     * @param unarmoredOnly only while its wearer has no armor on and carries no shield
     */
    record ArmorClass(int bonus, boolean unarmoredOnly) implements ItemEffect {}

    /** A shield on the arm, whose bonus is added to the Armor Class a shield gives. */
    record Shield(int bonus) implements ItemEffect {}

    /** Added to every saving throw. */
    record Saves(int bonus) implements ItemEffect {}

    /** Added to every ability check. */
    record Checks(int bonus) implements ItemEffect {}

    /** Added to the attack rolls of spells. */
    record SpellAttack(int bonus) implements ItemEffect {}

    /** Proficiency with the Longbow and the Shortbow, and this much more damage with them. */
    record BowDamage(int bonus) implements ItemEffect {}

    /** A score raised for good, to no more than {@code most}. */
    record RaiseScore(Ability ability, int value, int most) implements ItemEffect {}

    /** A score that is {@code value} while the item is worn, if it was lower. */
    record SetScore(Ability ability, int value) implements ItemEffect {}

    /**
     * The item is itself a suit of armor, of one of these kinds.
     *
     * @param trains whether its wearer counts as trained with it, whatever its class is trained for
     */
    record IsArmor(List<String> armors, boolean trains) implements ItemEffect {

        public IsArmor {
            armors = List.copyOf(armors);
        }
    }

    /** The armor the hero wears asks for no Strength. */
    record NoStrengthNeeded() implements ItemEffect {}
}
