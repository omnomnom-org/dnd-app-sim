package org.omnomnom.dnd.sim.domain.grid;

import java.util.Objects;

/**
 * The cells a creature standing on {@code center} reaches with a melee attack of {@code reachFt}: its reach, which a
 * walk should not leave. A reach does not cross a wall. It covers a cell when a walk of at most as many steps as the
 * reach has whole cells joins the two over cells that are not walls, the covered cell included: steps go to any of
 * the eight neighbours, a diagonal step cutting a wall's corner as any walk does, and creatures do not matter. The
 * creature's own cell is not covered, and nothing is asked of it: it may be a wall or off the grid.
 *
 * <p>A reach of 5 ft therefore covers the cells round the creature that are not walls, as it always did; a longer
 * reach stops at a wall it cannot get round within its length. A walk leaves the zone on each step from a cell the
 * zone covers to one it does not. This is the one definition of "in reach" that planning a walk and walking it share.
 * An ordinary attack is another matter and still goes by distance alone ({@link GridMath#withinReach}).
 *
 * @param center the cell the reach is measured from
 * @param reachFt the reach in feet; less than one cell covers nothing
 */
public record Zone(Cell center, int reachFt) {

    public Zone {
        Objects.requireNonNull(center, "center");
    }

    /** Whether the zone covers {@code c} on {@code grid}. */
    public boolean covers(Cell c, Grid grid) {
        return covers(c.x(), c.y(), grid);
    }

    /** {@link #covers(Cell, Grid)} on coordinates. */
    boolean covers(int x, int y, Grid grid) {
        int reach = reachFt / grid.cellFt();
        long distance = Math.max(Math.abs((long) x - center.x()), Math.abs((long) y - center.y()));
        if (distance == 0 || distance > reach || grid.at(x, y).wall()) {
            return false;
        }
        // one step from the creature needs no way round anything; farther off, the walls between decide
        return distance == 1 || Cover.of(this, grid).covers(x, y);
    }

    /**
     * Every cell this zone covers on {@code grid}, worked out once: for a walk or a search that asks about many
     * cells, where {@link #covers(Cell, Grid)} would walk a long reach afresh each time. The two always agree.
     */
    public Cover cover(Grid grid) {
        return Cover.of(this, grid);
    }

    /**
     * Every cell a zone covers on a grid, found once by walking outwards from the centre one step at a time. It never
     * changes once made, so it answers for the grid and the zone as they were given.
     */
    public static final class Cover {

        private final int left;
        private final int top;
        private final int width;
        private final int height;

        /** For each cell of the rectangle, row by row: whether a walk from the centre has stepped onto it. */
        private final boolean[] reached;

        private Cover(Zone zone, Grid grid, int reach) {
            Cell center = zone.center();
            this.left = (int) Math.max(0, (long) center.x() - reach);
            this.top = (int) Math.max(0, (long) center.y() - reach);
            this.width = (int) Math.max(0, Math.min(grid.width() - 1L, (long) center.x() + reach) - left + 1);
            this.height = (int) Math.max(0, Math.min(grid.height() - 1L, (long) center.y() + reach) - top + 1);
            this.reached = new boolean[Math.multiplyExact(width, height)];
            int[] walked = new int[reached.length];
            int first = 0;
            int last = step(grid, center.x(), center.y(), walked, 0);
            for (int steps = 1; steps < reach && first < last; steps++) {
                int end = last;
                for (int i = first; i < end; i++) {
                    last = step(grid, left + walked[i] % width, top + walked[i] / width, walked, last);
                }
                first = end;
            }
            int own = index(center.x(), center.y());
            if (own >= 0) {
                reached[own] = false;
            }
        }

        static Cover of(Zone zone, Grid grid) {
            return new Cover(zone, grid, zone.reachFt() / grid.cellFt());
        }

        /** Steps from one cell onto each neighbour that is not a wall and not yet reached; returns the new count. */
        private int step(Grid grid, int x, int y, int[] walked, int count) {
            int added = count;
            for (int d = 0; d < Patch.NEIGHBOURS; d++) {
                int index = index((long) x + Patch.dx(d), (long) y + Patch.dy(d));
                if (index >= 0 && !reached[index] && !grid.at(left + index % width, top + index / width).wall()) {
                    reached[index] = true;
                    walked[added++] = index;
                }
            }
            return added;
        }

        private int index(long x, long y) {
            long column = x - left;
            long row = y - top;
            return column < 0 || row < 0 || column >= width || row >= height ? -1 : (int) (row * width + column);
        }

        /** Whether the zone covers {@code c}: what {@link Zone#covers(Cell, Grid)} answers for it. */
        public boolean covers(Cell c) {
            return covers(c.x(), c.y());
        }

        boolean covers(int x, int y) {
            int index = index(x, y);
            return index >= 0 && reached[index];
        }

        int left() {
            return left;
        }

        int top() {
            return top;
        }

        int width() {
            return width;
        }

        int height() {
            return height;
        }
    }
}
