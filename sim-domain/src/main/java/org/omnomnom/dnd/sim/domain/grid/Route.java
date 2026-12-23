package org.omnomnom.dnd.sim.domain.grid;

import java.util.List;
import java.util.Objects;

/**
 * A walk across the grid: the cell it starts on, then each cell stepped onto. It has at least one step, and every cell
 * touches the one before it, diagonally or not. A route says nothing about walls or other creatures: whether it can be
 * walked is for a {@link Passage} to say.
 *
 * @param cells the cells in the order they are walked, the starting cell first; copied, and never modifiable
 * @throws IllegalArgumentException when the list or a cell is missing, there are fewer than two cells, or a cell
 *     does not touch the one before it
 */
public record Route(List<Cell> cells) {

    public Route {
        if (cells == null || cells.stream().anyMatch(Objects::isNull)) {
            throw new IllegalArgumentException("a route needs its cells, got " + cells);
        }
        cells = List.copyOf(cells);
        if (cells.size() < 2) {
            throw new IllegalArgumentException("a route needs a starting cell and at least one step, got " + cells);
        }
        for (int i = 1; i < cells.size(); i++) {
            if (!GridMath.isAdjacent(cells.get(i - 1), cells.get(i))) {
                throw new IllegalArgumentException(
                        "step " + i + " of a route must go to a neighbouring cell, got " + cells);
            }
        }
    }

    /** The cell the walk starts on. */
    public Cell start() {
        return cells.getFirst();
    }

    /** The cell the walk ends on. */
    public Cell end() {
        return cells.getLast();
    }

    /** How many steps the walk takes: one for every cell after the first. */
    public int steps() {
        return cells.size() - 1;
    }
}
