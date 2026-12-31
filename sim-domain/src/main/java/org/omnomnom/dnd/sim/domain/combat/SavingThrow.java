package org.omnomnom.dnd.sim.domain.combat;

import org.omnomnom.dnd.sim.domain.core.Ability;

/**
 * A saving throw as whatever forces it asks for it.
 *
 * @param magical a spell forces it, or the effect of one. Not in the seed; the 2024 rules as remembered, of what counts as
 *     magical: an effect made by a spell, a magic item or something a rule calls magical. A monk's Stunning Strike is not,
 *     and neither is a monster's own action
 * @param conditionAtStake a failure brings a condition or a limit on what the creature may do on its turns, or keeps one
 *     going. Damage is not that, and neither is Disadvantage on one attack roll (Vicious Mockery): nobody spends a Legendary
 *     Resistance on either
 */
public record SavingThrow(Ability ability, int dc, boolean magical, boolean conditionAtStake) {

    /** A save against damage alone, or against the end of a concentration, that no spell forces. */
    static SavingThrow against(Ability ability, int dc) {
        return new SavingThrow(ability, dc, false, false);
    }

    SavingThrow ofMagic(boolean yes) {
        return new SavingThrow(ability, dc, yes, conditionAtStake);
    }

    SavingThrow withConditionAtStake(boolean yes) {
        return new SavingThrow(ability, dc, magical, yes);
    }
}
