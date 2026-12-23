package org.omnomnom.dnd.sim.domain.combat;

/** How a walk asked of {@link TurnApi#move} ended. */
public enum MoveOutcome {
    /** The walk was not begun: nothing moved, nothing was spent and nothing was logged. */
    REFUSED,
    /** The walk was cut short: a strike on the way dropped the creature or held it where it was. */
    STOPPED,
    /** The creature stands on the last cell of the route. */
    ARRIVED
}
