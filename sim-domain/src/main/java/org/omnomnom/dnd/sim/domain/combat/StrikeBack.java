package org.omnomnom.dnd.sim.domain.combat;

import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.dice.Dice;

/**
 * Damage that a creature deals with its Reaction to whoever has just hurt it (Storm's Thunder, Hellish Rebuke).
 *
 * @param save the ability the other saves with, or null when nothing is saved against
 * @param dc the difficulty of that save; 0 when there is none
 * @param halfOnSuccess a successful save halves the damage; else it avoids it
 */
public record StrikeBack(String name, Ability save, int dc, Dice dice, DamageType type, boolean halfOnSuccess) {

    /**
     * From this level on, a creature that can still cast a Shield keeps its Reaction for that and does not strike back. A choice
     * of this simulator, taken from fights measured both ways: below it the strike back is worth more than the Shield.
     */
    public static final int SHIELD_KEPT_FROM_LEVEL = 4;

    /** Damage that nothing is saved against. */
    public static StrikeBack unsaved(String name, Dice dice, DamageType type) {
        return new StrikeBack(name, null, 0, dice, type, false);
    }
}
