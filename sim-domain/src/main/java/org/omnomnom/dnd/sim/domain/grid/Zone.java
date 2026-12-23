package org.omnomnom.dnd.sim.domain.grid;

import java.util.Objects;

/**
 * The cells within {@code reachFt} of {@code center}, {@code center} itself excluded: the cells a creature standing on
 * {@code center} reaches with a melee attack of that reach. A walk leaves the zone on each step from a cell the zone
 * covers to one it does not.
 *
 * @param center the cell the reach is measured from
 * @param reachFt the reach in feet; less than one cell covers nothing
 */
public record Zone(Cell center, int reachFt) {

    public Zone {
        Objects.requireNonNull(center, "center");
    }

    /**
     * Whether the zone covers {@code c} on a grid whose cells are {@code cellFt} wide. This is
     * {@link GridMath#withinReach(Cell, Cell, int, int)}, the one definition of "in reach" that planning a walk and
     * walking it share.
     */
    public boolean covers(Cell c, int cellFt) {
        return GridMath.withinReach(center, c, reachFt, cellFt);
    }
}
