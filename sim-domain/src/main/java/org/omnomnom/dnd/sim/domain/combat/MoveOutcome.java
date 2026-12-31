package org.omnomnom.dnd.sim.domain.combat;

/** How a walk asked of {@link TurnApi#move} ended. */
public enum MoveOutcome {
    /**
     * The walk was not begun: nothing moved, nothing was spent and nothing was logged. The creature is not conscious
     * or its Speed is 0, or the route cannot be walked by it as things stand.
     */
    REFUSED,
    /**
     * The walk was cut short. A strike on the way dropped the creature, killed it or brought its Speed to 0; or the
     * next cell of the route closed, because a strike broke the creature's concentration and so freed an opponent
     * it was holding there. The creature has spent the movement it walked.
     */
    STOPPED,
    /** The creature stands on the last cell of the route. */
    ARRIVED
}
