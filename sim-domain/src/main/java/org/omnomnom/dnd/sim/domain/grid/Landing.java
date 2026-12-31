package org.omnomnom.dnd.sim.domain.grid;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.omnomnom.dnd.sim.domain.core.Picks;

/** Where a creature lands that teleports to get at another. */
public final class Landing {

    private Landing() {}

    /**
     * The cell to teleport to, at most {@code jumpFt} from {@code from}, to be within {@code rangeFt} of {@code target}: of the
     * cells the creature may stop on, the nearest to where it is, then the one with the lower y, then the lower x. Empty when
     * there is none.
     */
    public static Optional<Cell> nearest(Passage passage, Cell from, int jumpFt, Cell target, int rangeFt) {
        Grid grid = passage.grid();
        List<Cell> landings = new ArrayList<>();
        // listed row by row, so the first of the nearest is the one with the lower y, then the lower x
        for (Cell cell : GridMath.cellsWithin(from, jumpFt, grid.cellFt())) {
            if (!cell.equals(from) && Reachable.isGoal(grid, cell, target, rangeFt) && passage.canStop(cell)) {
                landings.add(cell);
            }
        }
        return Picks.firstMin(landings, cell -> grid.distanceFt(from, cell));
    }
}
