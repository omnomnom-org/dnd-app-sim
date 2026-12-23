package org.omnomnom.dnd.sim.domain.grid;

import java.util.Arrays;

/**
 * The movement still to spend from a cell to the nearest goal cell, for the cells a search asks about: the least any
 * walk across a {@link Patch} costs that starts on the cell and ends on a goal. The search runs the other way, outward
 * from the goals and nearest first, and stops at the first of the wanted cells it meets, so it never looks farther
 * from the goals than the nearest of them lies.
 *
 * <p>The patch may be a window cut from a larger grid. The search then says whether, before it met the wanted cells,
 * it came to stand beside ground the window cut off ({@link Patch#beyond}). A walk that leaves the window and comes
 * back comes back through such a place, and costs more than the walk still to do from there. So if the search stood
 * beside no such ground while it was nearer the goals than the cells it found, no walk round the outside is as short
 * as what it found, and its answer is the answer for the whole grid; if it did, one might be, and the caller must ask
 * again with a larger window.
 */
final class Togo {

    /** A step costs one or two cells' worth, so cells first met at three amounts in a row are all that is in play. */
    private static final int RING = 3;

    private static final int[] NONE = new int[0];

    /**
     * What a search found. Two of these are equal when they hold the same cells in the same order and the same
     * answer about the fence: a record goes by its array's identity unless told otherwise, so the three methods that
     * would are written out to go by its content.
     *
     * @param nearest the wanted cells with the least movement still to spend, in no particular order; empty when no
     *     walk across the patch leads from any wanted cell to a goal
     * @param fenced whether the search, before it found these, stood beside ground the patch cut off, so that its
     *     answer may not hold for the grid as a whole
     */
    record Found(int[] nearest, boolean fenced) {

        @Override
        public boolean equals(Object other) {
            return other instanceof Found(int[] cells, boolean beside) && fenced == beside && Arrays.equals(nearest, cells);
        }

        @Override
        public int hashCode() {
            return 31 * Arrays.hashCode(nearest) + Boolean.hashCode(fenced);
        }

        @Override
        public String toString() {
            return "Found[nearest=" + Arrays.toString(nearest) + ", fenced=" + fenced + "]";
        }
    }

    private final Patch patch;
    private final boolean[] wanted;
    private final int[] offset;

    /** For each index, 0 while no walk from it to a goal is known, else one more than the least known, in cells. */
    private final int[] stillToGo;

    /** For each amount in play (by its remainder), the cells that were given it, and how many they are. */
    private final int[][] met;

    private final int[] count = new int[RING];
    private int waiting;
    private boolean fenced;

    private Togo(Patch patch, boolean[] wanted) {
        this.patch = patch;
        this.wanted = wanted;
        this.offset = patch.offsets();
        this.stillToGo = new int[patch.size()];
        this.met = new int[RING][patch.size()];
    }

    /**
     * Finds the wanted cells with the least movement still to spend.
     *
     * @param goals the indexes of the cells a walk may end on; each can be entered
     * @param wanted for each index of the patch, whether the caller asks about that cell
     */
    static Found nearest(Patch patch, int[] goals, boolean[] wanted) {
        Togo search = new Togo(patch, wanted);
        for (int goal : goals) {
            search.give(goal, 0);
        }
        return new Found(search.run(), search.fenced);
    }

    private int[] run() {
        int amount = 0;
        while (waiting > 0) {
            int[] cells = met[amount % RING];
            int settled = settle(cells, amount);
            int[] found = wantedAmong(cells, settled);
            if (found.length > 0) {
                return found;
            }
            for (int i = 0; i < settled; i++) {
                spread(cells[i], amount);
            }
            amount++;
        }
        return NONE;
    }

    /** Takes the cells given this amount off the ring and moves those that still have it to the front. */
    private int settle(int[] cells, int amount) {
        int given = count[amount % RING];
        count[amount % RING] = 0;
        waiting -= given;
        int settled = 0;
        for (int i = 0; i < given; i++) {
            if (stillToGo[cells[i]] == amount + 1) {
                cells[settled++] = cells[i];
            }
        }
        return settled;
    }

    private int[] wantedAmong(int[] cells, int settled) {
        int[] found = new int[settled];
        int n = 0;
        for (int i = 0; i < settled; i++) {
            if (wanted[cells[i]]) {
                found[n++] = cells[i];
            }
        }
        return n == 0 ? NONE : Arrays.copyOf(found, n);
    }

    /**
     * A walk that stands next to {@code cell} gets to a goal by stepping onto it, for what that step costs more. A
     * cell that cannot be entered is a wanted one a walk can only start from: nothing is spread from it.
     */
    private void spread(int cell, int amount) {
        int cost = patch.cost(cell);
        if (cost == 0) {
            return;
        }
        int more = amount + cost;
        for (int d = 0; d < Patch.NEIGHBOURS; d++) {
            int from = cell + offset[d];
            boolean asked = patch.cost(from) != 0 || wanted[from];
            if (asked && (stillToGo[from] == 0 || stillToGo[from] > more + 1)) {
                give(from, more);
            }
            fenced |= patch.beyond(from);
        }
    }

    private void give(int cell, int amount) {
        stillToGo[cell] = amount + 1;
        int slot = amount % RING;
        met[slot][count[slot]++] = cell;
        waiting++;
    }
}
