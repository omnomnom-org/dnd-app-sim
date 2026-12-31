package org.omnomnom.dnd.sim.domain.content.feature;

import org.omnomnom.dnd.sim.domain.combat.Feature;

/**
 * Steady Aim (Rogue). The seed: "As a Bonus Action, you give yourself Advantage on your next attack roll on the current
 * turn. You can use this feature only if you haven't moved during this turn, and after you use it, your Speed is 0 until
 * the end of the current turn." The engine plays it ({@code TurnApi.steadyAim}); whether to take it is the policy's.
 */
public final class SteadyAimFeature implements Feature {

    @Override
    public String id() {
        return "steady-aim";
    }

    @Override
    public boolean steadyAim() {
        return true;
    }
}
