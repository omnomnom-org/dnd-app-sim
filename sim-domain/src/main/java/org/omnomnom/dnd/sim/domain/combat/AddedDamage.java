package org.omnomnom.dnd.sim.domain.combat;

/**
 * Damage that a feature adds to its owner's hits on a turn of the owner's own, as somebody who works out what that turn is worth
 * has to reckon with it ({@link Feature#addsOnItsTurn}).
 *
 * @param onceATurn it comes with one hit of the turn only, the first that earns it; false when it comes with every hit
 * @param byBonusAction it takes the owner's Bonus Action when it comes (Divine Smite)
 * @param slotLevel the level of the spell slot it takes; 0 when it takes none
 */
public record AddedDamage(ExtraDamage damage, boolean onceATurn, boolean byBonusAction, int slotLevel) {

    public static AddedDamage toEveryHit(ExtraDamage damage) {
        return new AddedDamage(damage, false, false, 0);
    }

    public static AddedDamage onceATurn(ExtraDamage damage) {
        return new AddedDamage(damage, true, false, 0);
    }

    /** What a spell adds that is cast on the hit itself, with the Bonus Action and a slot of this level; 0 for a free cast. */
    public static AddedDamage bySpell(ExtraDamage damage, int slotLevel) {
        return new AddedDamage(damage, true, true, slotLevel);
    }
}
