package org.omnomnom.dnd.sim.domain.combat;

import org.omnomnom.dnd.sim.domain.core.Ability;

/** A save the bearer of an effect repeats at the end of each of its turns to end it early. */
public record RepeatSave(Ability ability, int dc, boolean endsOnSuccess) {}
