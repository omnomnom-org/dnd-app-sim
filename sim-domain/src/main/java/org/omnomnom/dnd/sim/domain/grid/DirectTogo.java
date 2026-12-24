package org.omnomnom.dnd.sim.domain.grid;

import java.util.Arrays;

/**
 * What {@link Togo} finds, the wanted cells with the least movement still to spend to a goal cell, for wanted cells
 * that all lie in one rectangle: found by heading for that rectangle instead of searching evenly outward from the
 * goals.
 *
 * <p>How. The search still runs from the goals, but it goes on with the cell whose walk could still be the shortest
 * <em>to a wanted cell</em>: the movement from the cell to a goal, and the steps the cell lies from the rectangle,
 * which a walk from a wanted cell to it must at least spend. That sum never falls from a cell to the next, so a cell
 * is taken up with its least movement, and the wanted cells are taken up in the order of theirs: the first of them,
 * and those taken up with the same sum, are the nearest. Cells that lie the wrong way from the goals are never taken
 * up.
 *
 * <p>The patch may be a window, as for {@link Togo}, and the search says whether it stood beside ground the window
 * cut off. A walk from a wanted cell that leaves the window and comes back, and is as short as what was found, comes
 * back through a cell that this search takes up and looks round from, because the sum of that cell is no more than
 * the walk costs. So if it stood beside no such ground, its answer is the answer for the whole grid.
 *
 * <p>Each search has its own lists.
 */
final class DirectTogo {

    /** A step changes the sum by nothing or by up to three, so cells of four sums in a row are all that is in play. */
    private static final int RING = 4;

    private static final int[] NONE = new int[0];

    private final Patch patch;
    private final boolean[] wanted;
    private final int[] offset;

    /** The rectangle the wanted cells lie in, from its first column and row to its last. */
    private final long left;

    private final long top;
    private final long right;
    private final long bottom;

    /** For each index, 0 while no walk from it to a goal is known, else one more than the least known, in cells. */
    private final int[] stillToGo;

    /**
     * For each sum in play (by its remainder), the cells that were given it, each with the movement it was given in
     * the high half, and how many they are.
     */
    private final long[][] met = new long[RING][16];

    private final int[] count = new int[RING];
    private int waiting;
    private boolean fenced;
    private int[] nearest = NONE;
    private int amount;

    private DirectTogo(Patch patch, boolean[] wanted, long[] rectangle) {
        this.patch = patch;
        this.wanted = wanted;
        this.offset = patch.offsets();
        this.left = rectangle[0];
        this.top = rectangle[1];
        this.right = rectangle[2];
        this.bottom = rectangle[3];
        this.stillToGo = new int[patch.size()];
    }

    /**
     * Finds the wanted cells with the least movement still to spend.
     *
     * @param goals the indexes of the cells a walk may end on; each can be entered
     * @param wanted for each index of the patch, whether the caller asks about that cell
     * @param rectangle the first column, the first row, the last column and the last row of a rectangle that holds
     *     every wanted cell, as x and y
     */
    static DirectTogo nearest(Patch patch, int[] goals, boolean[] wanted, long[] rectangle) {
        DirectTogo search = new DirectTogo(patch, wanted, rectangle);
        search.run(search.nearestFirst(goals));
        return search;
    }

    /** The wanted cells with the least movement still to spend, in no particular order; empty when no walk leads from any. */
    int[] cells() {
        return nearest.clone();
    }

    /** The movement still to spend from those cells, in cells. */
    int amount() {
        return amount;
    }

    /** Whether the search stood beside ground the patch cut off, so that its answer may not hold for the whole grid. */
    boolean fenced() {
        return fenced;
    }

    /** How many steps the cell at ({@code x}, {@code y}) lies from the rectangle of the wanted cells; 0 inside it. */
    private long away(long x, long y) {
        long across = Math.max(left - x, x - right);
        long down = Math.max(top - y, y - bottom);
        return Math.max(0, Math.max(across, down));
    }

    /** The goals with the steps each lies from the rectangle, the nearest to it first: the steps in the high half. */
    private long[] nearestFirst(int[] goals) {
        long[] sorted = new long[goals.length];
        for (int i = 0; i < goals.length; i++) {
            sorted[i] = away(patch.x(goals[i]), patch.y(goals[i])) << Integer.SIZE | goals[i];
        }
        Arrays.sort(sorted);
        return sorted;
    }

    private void run(long[] goals) {
        int next = 0;
        long sum = 0;
        while (nearest.length == 0 && (waiting > 0 || next < goals.length)) {
            if (waiting == 0) {
                sum = goals[next] >>> Integer.SIZE;
            }
            while (next < goals.length && goals[next] >>> Integer.SIZE == sum) {
                give((int) goals[next++], 0, sum);
            }
            nearest = settle(sum);
            amount = (int) sum;
            sum++;
        }
    }

    /**
     * Takes up the cells given this sum, those given it meanwhile too, and looks round from each that is not wanted.
     * Returns the wanted cells among them.
     */
    private int[] settle(long sum) {
        int slot = (int) (sum % RING);
        int[] found = NONE;
        int n = 0;
        for (int i = 0; i < count[slot]; i++) {
            int cell = (int) met[slot][i];
            int still = (int) (met[slot][i] >>> Integer.SIZE);
            if (stillToGo[cell] == still + 1) {
                if (wanted[cell]) {
                    found = n == found.length ? Arrays.copyOf(found, Math.max(8, 2 * n)) : found;
                    found[n++] = cell;
                } else {
                    spread(cell, still);
                }
            }
        }
        waiting -= count[slot];
        count[slot] = 0;
        return Arrays.copyOf(found, n);
    }

    /** A walk that stands next to {@code cell} gets to a goal by stepping onto it, for what that step costs more. */
    private void spread(int cell, int still) {
        int more = still + patch.cost(cell);
        long x = patch.x(cell);
        long y = patch.y(cell);
        for (int d = 0; d < Patch.NEIGHBOURS; d++) {
            int from = cell + offset[d];
            boolean asked = patch.cost(from) != 0 || wanted[from];
            if (asked && (stillToGo[from] == 0 || stillToGo[from] > more + 1)) {
                give(from, more, more + away(x + Patch.dx(d), y + Patch.dy(d)));
            }
            fenced |= patch.beyond(from);
        }
    }

    private void give(int cell, int still, long sum) {
        stillToGo[cell] = still + 1;
        int slot = (int) (sum % RING);
        if (count[slot] == met[slot].length) {
            met[slot] = Arrays.copyOf(met[slot], 2 * count[slot]);
        }
        met[slot][count[slot]++] = (long) still << Integer.SIZE | cell;
        waiting++;
    }
}
