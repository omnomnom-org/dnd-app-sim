package org.omnomnom.dnd.sim.domain.grid;

import java.util.Arrays;

/**
 * The movement still to spend from a cell to the nearest goal cell, for the cells a search asks about: the least any
 * walk across a {@link Patch} costs that starts on the cell and ends on a goal. The search runs the other way, outward
 * from the goals and nearest first, and stops at the first of the wanted cells it meets, so it never looks farther
 * from the goals than the nearest of them lies.
 */
final class Togo {

    /** A step costs one or two cells' worth, so cells first met at three amounts in a row are all that is in play. */
    private static final int RING = 3;

    private final Patch patch;
    private final boolean[] wanted;
    private final int[] offset;

    /** For each index, 0 while no walk from it to a goal is known, else one more than the least known, in cells. */
    private final int[] stillToGo;

    /** For each amount in play (by its remainder), the cells that were given it, and how many they are. */
    private final int[][] met;

    private final int[] count = new int[RING];
    private int waiting;

    private Togo(Patch patch, boolean[] wanted) {
        this.patch = patch;
        this.wanted = wanted;
        this.offset = patch.offsets();
        this.stillToGo = new int[patch.size()];
        this.met = new int[RING][patch.size()];
    }

    /**
     * The wanted cells with the least movement still to spend, in no particular order.
     *
     * @param goals the indexes of the cells a walk may end on; each can be entered
     * @param wanted for each index of the patch, whether the caller asks about that cell
     * @return empty when no walk leads from any wanted cell to a goal
     */
    static int[] nearest(Patch patch, int[] goals, boolean[] wanted) {
        Togo search = new Togo(patch, wanted);
        for (int goal : goals) {
            search.give(goal, 0);
        }
        return search.run();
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
        return new int[0];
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
        return Arrays.copyOf(found, n);
    }

    /**
     * A walk that stands next to {@code cell} gets to a goal by stepping onto it, for what that step costs more. Only
     * a cell that can be entered is ever spread from: a goal can be, and the search ends at the first wanted cell.
     */
    private void spread(int cell, int amount) {
        int more = amount + patch.cost(cell);
        for (int d = 0; d < Patch.NEIGHBOURS; d++) {
            int from = cell + offset[d];
            boolean asked = patch.cost(from) != 0 || wanted[from];
            if (asked && (stillToGo[from] == 0 || stillToGo[from] > more + 1)) {
                give(from, more);
            }
        }
    }

    private void give(int cell, int amount) {
        stillToGo[cell] = amount + 1;
        int slot = amount % RING;
        met[slot][count[slot]++] = cell;
        waiting++;
    }
}
