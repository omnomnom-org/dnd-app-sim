package org.omnomnom.dnd.sim.domain.combat;

import org.omnomnom.dnd.sim.domain.core.Ability;

/**
 * A save the bearer of an effect repeats at the end of each of its turns to end it early.
 *
 * @param magical a spell brought the effect ({@link SavingThrow#magical})
 */
public record RepeatSave(Ability ability, int dc, boolean endsOnSuccess, boolean magical) {

    /** The repeat save of an effect that no spell brought. */
    public RepeatSave(Ability ability, int dc, boolean endsOnSuccess) {
        this(ability, dc, endsOnSuccess, false);
    }
}
