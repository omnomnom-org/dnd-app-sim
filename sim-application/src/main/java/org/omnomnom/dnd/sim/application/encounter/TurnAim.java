package org.omnomnom.dnd.sim.application.encounter;

/**
 * What one acted turn has been aimed at so far. It is what makes the turn one in which a creature attacked, only helped a
 * companion or did something else, for the sums of a {@link Story} and for one {@link ToldFight} alike.
 */
final class TurnAim {

    private boolean atFoe;
    private boolean helped;

    /** A deed of the creature that acts is aimed at one of the other side, at a companion or at itself. */
    void at(boolean foe, boolean companion) {
        if (foe) {
            atFoe = true;
        } else if (companion) {
            helped = true;
        }
    }

    /** A deed against the other side that names nobody. */
    void atFoes() {
        atFoe = true;
    }

    boolean atFoe() {
        return atFoe;
    }

    boolean helped() {
        return helped;
    }
}
