package org.omnomnom.dnd.sim.domain.grid;

import java.util.Arrays;

/**
 * What {@link DirectTogo} finds, the wanted cells with the least movement still to spend to a goal cell, in the case
 * that needs no search: some wanted cell lies as near the target as any cell of their rectangle does, and a walk
 * leads straight from it to a goal.
 *
 * <p>A goal cell lies within {@code reach} steps of the target, a step brings a walk at most one step nearer and
 * costs at least one cell's worth. So from a cell that lies {@code n} steps farther from the target than a goal may,
 * no walk to a goal costs less than {@code n} cells' worth, and one costs exactly that only if every step of it
 * comes a step nearer onto a cell that costs one: a straight walk. Let {@code n} be the least such count over the
 * rectangle the wanted cells lie in. If a straight walk leads from a wanted cell with that count, the least movement
 * still to spend is {@code n}, and the nearest wanted cells are exactly those with that count that a straight walk
 * leads from. Whether one leads from a cell is asked of the three cells a step nearer, and so on, each cell once.
 *
 * <p>When no wanted cell has such a walk the answer lies farther off and is {@link DirectTogo}'s to find; so it is
 * when a straight walk could have left the patch, which may be a window, or would be very long. A window that has as
 * much room round the rectangle as the rectangle lies steps from the target's range, which is how
 * {@link Reachable} cuts its windows, holds every straight walk, so there the first never happens.
 */
final class StraightTogo {

    private static final int[] NONE = new int[0];

    /** A straight walk is followed by a method that calls itself once a step, so only so many steps are followed. */
    private static final int LONGEST = 64;

    /** Says of a cell whether the caller asks about it. */
    @FunctionalInterface
    interface Asked {
        boolean about(int x, int y);
    }

    private static final byte LEADS = 1;
    private static final byte LEADS_NOWHERE = 2;

    private final Patch patch;
    private final int[] offset;

    /** For each index: whether a walk may end on the cell. */
    private final boolean[] goal;

    /** For each index: whether a straight walk leads from the cell to a goal, once that is known; 0 until then. */
    private final byte[] known;

    private final long targetX;
    private final long targetY;
    private final long reach;
    private boolean cutOff;
    private int[] cells = NONE;
    private int count;
    private int amount;

    private StraightTogo(Patch patch, int[] goals, Cell target, long reach) {
        this.patch = patch;
        this.offset = patch.offsets();
        this.goal = new boolean[patch.size()];
        this.known = new byte[patch.size()];
        this.targetX = target.x();
        this.targetY = target.y();
        this.reach = reach;
        for (int end : goals) {
            goal[end] = true;
        }
    }

    /**
     * Looks for the wanted cells a straight walk leads from.
     *
     * @param goals the indexes of the cells a walk may end on; each can be entered and lies within {@code reach}
     *     steps of {@code target}
     * @param wanted whether the caller asks about a cell; asked of cells of the rectangle only
     * @param rectangle the first column, the first row, the last column and the last row of a rectangle that holds
     *     every wanted cell, as x and y; every cell of it is a cell of the patch
     */
    static StraightTogo nearest(Patch patch, int[] goals, Asked wanted, long[] rectangle, Cell target, long reach) {
        StraightTogo search = new StraightTogo(patch, goals, target, reach);
        long nearestX = Math.clamp(search.targetX, rectangle[0], rectangle[2]);
        long nearestY = Math.clamp(search.targetY, rectangle[1], rectangle[3]);
        long least = search.stepsFrom(nearestX, nearestY);
        if (least >= 1 && least <= LONGEST) {
            search.amount = (int) least;
            search.ask(wanted, rectangle);
        }
        return search;
    }

    /** How many steps the cell at ({@code x}, {@code y}) lies farther from the target than a goal may; 0 for no farther. */
    private long stepsFrom(long x, long y) {
        return Math.max(0, Math.max(Math.abs(x - targetX), Math.abs(y - targetY)) - reach);
    }

    /**
     * Asks every wanted cell of the rectangle that lies {@link #amount} steps off whether a straight walk leads from
     * it. Those cells lie on the rectangle's edge: the target lies outside it, and from a cell inside it a step
     * towards the target stays in the rectangle and comes nearer.
     */
    private void ask(Asked wanted, long[] rectangle) {
        for (long x = rectangle[0]; x <= rectangle[2]; x++) {
            ask(wanted, x, rectangle[1]);
            if (rectangle[3] != rectangle[1]) {
                ask(wanted, x, rectangle[3]);
            }
        }
        for (long y = rectangle[1] + 1; y < rectangle[3]; y++) {
            ask(wanted, rectangle[0], y);
            if (rectangle[2] != rectangle[0]) {
                ask(wanted, rectangle[2], y);
            }
        }
        cells = Arrays.copyOf(cells, count);
    }

    private void ask(Asked wanted, long x, long y) {
        if (stepsFrom(x, y) == amount && wanted.about((int) x, (int) y)) {
            int cell = patch.index((int) x, (int) y);
            if (cell >= 0 && leads(cell, x, y, amount)) {
                cells = count == cells.length ? Arrays.copyOf(cells, Math.max(8, 2 * count)) : cells;
                cells[count++] = cell;
            }
        }
    }

    /**
     * Whether a straight walk leads to a goal from the cell at ({@code x}, {@code y}), which lies {@code steps}
     * steps off: whether one of the neighbours a step nearer costs one cell's worth to step onto and is a goal, if
     * it lies no steps off, or has a straight walk leading from it.
     */
    private boolean leads(int cell, long x, long y, long steps) {
        if (known[cell] == 0) {
            boolean any = false;
            for (int d = 0; d < Patch.NEIGHBOURS && !any; d++) {
                long nextX = x + Patch.dx(d);
                long nextY = y + Patch.dy(d);
                if (stepsFrom(nextX, nextY) == steps - 1) {
                    any = onward(cell + offset[d], nextX, nextY, steps - 1);
                }
            }
            known[cell] = any ? LEADS : LEADS_NOWHERE;
        }
        return known[cell] == LEADS;
    }

    /** Whether a straight walk can step onto the cell and end there or go on from it. */
    private boolean onward(int cell, long x, long y, long steps) {
        cutOff |= patch.beyond(cell);
        if (patch.cost(cell) != 1) {
            return false;
        }
        return steps == 0 ? goal[cell] : leads(cell, x, y, steps);
    }

    /**
     * Whether the wanted cells with the least movement still to spend were found: a straight walk leads from some
     * wanted cell, and no cell a step nearer that was looked at lies on ground the patch cut off. A cell is given
     * up on only after every cell a step nearer has been looked at, so if none of them was cut off, no straight walk
     * was missed.
     */
    boolean found() {
        return cells.length > 0 && !cutOff;
    }

    /** The wanted cells with the least movement still to spend, when they were {@linkplain #found found}. */
    int[] cells() {
        return cells.clone();
    }

    /** The movement still to spend from those cells, in cells. */
    int amount() {
        return amount;
    }
}
