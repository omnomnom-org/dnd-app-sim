package org.omnomnom.dnd.sim.domain.combat;

import org.omnomnom.dnd.sim.domain.core.Condition;

/**
 * A condition applied for a duration.
 *
 * @param source the combatant id that caused this (for control-metric attribution)
 * @param repeatSave a save the victim repeats to end the effect early; may be null
 * @param concentrationOwner the caster id whose concentration sustains this, if any; may be null
 * @param endsOnDamage it ends when the creature takes any damage
 * @param speedZero the creature's Speed is 0 while it lasts
 */
public record TimedConditionSpec(
        Condition condition, String source, int rounds, RepeatSave repeatSave, String concentrationOwner, boolean endsOnDamage,
        boolean speedZero) {

    /** A condition that damage does not end and that leaves the creature's Speed as the condition itself has it. */
    public TimedConditionSpec(Condition condition, String source, int rounds, RepeatSave repeatSave, String concentrationOwner) {
        this(condition, source, rounds, repeatSave, concentrationOwner, false, false);
    }
}
