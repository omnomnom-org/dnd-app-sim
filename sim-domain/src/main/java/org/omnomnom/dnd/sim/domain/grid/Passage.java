package org.omnomnom.dnd.sim.domain.grid;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * What one creature may do on each cell at one moment: enter it, stop on it, and what entering it costs. It is the
 * terrain of a {@link Grid} with marks on the cells other creatures stand on:
 *
 * <ul>
 *   <li>{@code shared}: the creature may pass through the cell and may not stop on it;</li>
 *   <li>{@code sharedSlow}: the same, and entering the cell costs double;</li>
 *   <li>{@code blocked}: the creature may not enter the cell.</li>
 * </ul>
 *
 * <p>A cell marked more than once keeps its strictest mark: {@code blocked}, then {@code sharedSlow}, then
 * {@code shared}. Only ground a creature can stand on can be marked: a mark on a wall or outside the grid is refused,
 * as {@link Grid.Builder} refuses terrain outside the grid. A passage never changes once built.
 */
public final class Passage {

    /** The marks, from the mildest to the strictest. */
    private enum Mark {
        SHARED,
        SHARED_SLOW,
        BLOCKED
    }

    private final Grid grid;

    /** Asked by cell, and walked only in the order the marks were made, so nothing depends on hash order. */
    private final Map<Cell, Mark> marks;

    /**
     * The marks once more, in the order they were made, for a search that lays them out on a patch: the x and the y
     * of each marked cell, and its mark. A search lays out a patch or two for every question, and walking the map
     * each time cost more than the search.
     */
    private final int[] markedAt;

    private final Mark[] markedAs;

    private Passage(Grid grid, Map<Cell, Mark> marks) {
        this.grid = grid;
        this.marks = marks;
        this.markedAt = new int[2 * marks.size()];
        this.markedAs = new Mark[marks.size()];
        int count = 0;
        for (Map.Entry<Cell, Mark> marked : marks.entrySet()) {
            markedAt[2 * count] = marked.getKey().x();
            markedAt[2 * count + 1] = marked.getKey().y();
            markedAs[count++] = marked.getValue();
        }
    }

    /** Starts a passage over {@code grid} with no cell marked. */
    public static Builder builder(Grid grid) {
        return new Builder(Objects.requireNonNull(grid, "grid"));
    }

    /** The grid this passage is over. */
    public Grid grid() {
        return grid;
    }

    /** Whether the creature may step onto {@code c}: passable ground that is not {@code blocked}. */
    public boolean canEnter(Cell c) {
        return grid.isPassable(c) && marks.get(c) != Mark.BLOCKED;
    }

    /** Whether the creature may end a move on {@code c}: a cell it may enter that carries no mark. */
    public boolean canStop(Cell c) {
        return grid.isPassable(c) && !marks.containsKey(c);
    }

    /**
     * The movement that stepping onto {@code c} costs, in feet: one cell's worth, doubled when the cell is difficult
     * ground or {@code sharedSlow}. It is doubled once, never twice.
     */
    public int costFt(Cell c) {
        boolean slow = grid.isDifficult(c) || marks.get(c) == Mark.SHARED_SLOW;
        return slow ? 2 * grid.cellFt() : grid.cellFt();
    }

    /** The same with {@code cells} closed as well; those a creature could not stand on anyway are left as they are. */
    public Passage blocking(Collection<Cell> cells) {
        Map<Cell, Mark> more = new LinkedHashMap<>(marks);
        cells.stream().filter(grid::isPassable).forEach(cell -> more.put(cell, Mark.BLOCKED));
        return new Passage(grid, more);
    }

    /** The same grid with no cell marked: what the creature could do if nobody else were on the map. */
    public Passage terrainOnly() {
        return new Passage(grid, Map.of());
    }

    /**
     * The rectangle of {@code width} by {@code height} cells whose first cell is ({@code left}, {@code top}), as a
     * search sees it under this passage.
     */
    Patch patch(int left, int top, int width, int height) {
        Patch patch = new Patch(left, top, width, height);
        patch.lay(grid);
        for (int i = 0; i < markedAs.length; i++) {
            mark(patch, patch.index(markedAt[2 * i], markedAt[2 * i + 1]), markedAs[i]);
        }
        return patch;
    }

    private static void mark(Patch patch, int index, Mark mark) {
        if (index < 0) {
            return;
        }
        switch (mark) {
            case SHARED -> patch.share(index, false);
            case SHARED_SLOW -> patch.share(index, true);
            case BLOCKED -> patch.close(index);
        }
    }

    /** Collects the marks of a {@link Passage}. A builder can go on to build further passages. */
    public static final class Builder {

        private final Grid grid;
        private Map<Cell, Mark> marks = new LinkedHashMap<>();

        /** Whether a passage built so far holds {@link #marks} itself, so that the next mark must go to a copy. */
        private boolean handedOut;

        private Builder(Grid grid) {
            this.grid = grid;
        }

        /** Marks {@code c} as a cell to pass through but not to stop on; throws if it is a wall or off the grid. */
        public Builder shared(Cell c) {
            return mark(c, Mark.SHARED);
        }

        /** Marks {@code c} as a cell to pass through at double cost but not to stop on; throws as {@link #shared}. */
        public Builder sharedSlow(Cell c) {
            return mark(c, Mark.SHARED_SLOW);
        }

        /** Marks {@code c} as a cell that may not be entered; throws as {@link #shared}. */
        public Builder blocked(Cell c) {
            return mark(c, Mark.BLOCKED);
        }

        private Builder mark(Cell c, Mark mark) {
            if (!grid.isPassable(Objects.requireNonNull(c, "cell"))) {
                throw new IllegalArgumentException(
                        "only passable ground can be marked, and cell (" + c.x() + ", " + c.y() + ") is a wall or off the grid");
            }
            if (handedOut) {
                marks = new LinkedHashMap<>(marks);
                handedOut = false;
            }
            marks.merge(c, mark, (old, added) -> old.compareTo(added) >= 0 ? old : added);
            return this;
        }

        /** The passage with the marks made so far. It is not changed by marks made afterwards. */
        public Passage build() {
            handedOut = true;
            return new Passage(grid, marks);
        }
    }
}
