package org.omnomnom.dnd.sim.domain.combat;

import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.Condition;

/**
 * A save-or-suffer effect a feature imposes on a target it hits. The encounter resolves the save against {@code dc}
 * and, on a failure, applies the condition until the start of the attacker's next turn, attributing it to the attacker
 * for the control metric. That is how long the one feature with such an effect lasts, Stunning Strike.
 */
public record HitEffect(Ability save, int dc, Condition condition) {}
