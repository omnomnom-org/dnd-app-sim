package org.omnomnom.dnd.sim.domain.combat;

import java.util.Objects;

/**
 * What a monster does to where a creature stands: "the target is pushed up to 60 feet straight away from the dragon", "the
 * merrow pulls the target up to 15 feet straight toward itself". The monster always uses all of the distance it can.
 *
 * @param way away from the monster or toward it
 * @param ft how far at the most
 */
public record ForcedMove(Way way, int ft) {

    /** Which way the creature goes, along the line between the two. */
    public enum Way {
        AWAY,
        TOWARD
    }

    public ForcedMove {
        Objects.requireNonNull(way, "a creature is moved some way");
        if (ft < 1) {
            throw new IllegalArgumentException("a creature is moved some feet: " + ft);
        }
    }
}
