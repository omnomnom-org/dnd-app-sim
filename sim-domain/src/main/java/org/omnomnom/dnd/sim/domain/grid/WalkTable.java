package org.omnomnom.dnd.sim.domain.grid;

import java.util.Arrays;

/**
 * The walks from one cell across a {@link Patch} that a planner can need, kept by the movement they spend. For a cell
 * and an amount of movement, the least a walk can do that ends on the cell having spent exactly that amount is: the
 * fewest zones left, then the fewest diagonal steps. Every step costs one or two cells' worth of movement, so the
 * amounts are counted in cells, and the search settles them in rising order: each walk it keeps is tried one step
 * further in all eight directions, and of the walks that so arrive on one cell with one amount spent the least is
 * taken.
 *
 * <p>The amounts are kept apart because a walk that leaves fewer zones can cost more movement, so the best way to a
 * cell is not always the start of the best way to the cells beyond it. Not every amount is worth keeping, though. A
 * walk is dropped when one already kept for the same cell spends less movement and leaves no more zones: whatever is
 * built on the dropped walk, the same steps built on the kept one spend less and leave no more, so the dropped walk is
 * never part of a best walk, nor of a walk as good as a best one. What is kept for a cell therefore leaves fewer zones
 * with every amount, and the last walk kept for a cell is its best: the fewest zones, then the least movement, then
 * the fewest diagonal steps. On ground no zone covers that is one walk a cell.
 */
final class WalkTable {

    /** A step costs one or two cells' worth, so walks of three amounts in a row are all that wait at one time. */
    private static final int RING = 3;

    private final Patch patch;
    private final int start;
    private final int size;

    /** What a step in each direction adds to an index of the patch. */
    private final int[] offset;

    private final ZoneBits zones;

    /** For each index: an entry of this much or more is no better than a walk already kept for the cell. */
    private final long[] bound;

    /** For each amount that waits (by its remainder) and each index: the least entry that has arrived there. */
    private final long[] arrived;

    /** For each amount that waits (by its remainder): the cells an entry has arrived on, and how many they are. */
    private final int[][] waiting = new int[RING][];

    private final int[] count = new int[RING];
    private int waitingInAll;

    private final KeptWalks kept;

    private long stepEvaluations;

    /**
     * @param start the index of the cell the walks start on
     * @param most the most movement a walk may spend, in cells
     * @param zones which zones cover each cell of the patch
     */
    WalkTable(Patch patch, int start, int most, ZoneBits zones) {
        this.patch = patch;
        this.start = start;
        this.size = patch.size();
        this.offset = patch.offsets();
        this.zones = zones;
        this.bound = new long[size];
        this.arrived = new long[RING * size];
        this.kept = new KeptWalks(patch, zones, patch.width() * patch.height());
        for (int slot = 0; slot < RING; slot++) {
            waiting[slot] = new int[size];
        }
        Arrays.fill(bound, Long.MAX_VALUE);
        arrive(start, 0, KeptWalks.SOME);
        for (int amount = 0; amount <= most && waitingInAll > 0; amount++) {
            settle(amount, most);
        }
    }

    // ---- the search ----------------------------------------------------------------------------------

    /** Keeps the walks that have arrived with this amount spent and are worth keeping, and tries each a step on. */
    private void settle(int amount, int most) {
        int slot = amount % RING;
        int[] cells = waiting[slot];
        int arrivals = count[slot];
        count[slot] = 0;
        waitingInAll -= arrivals;
        for (int i = 0; i < arrivals; i++) {
            int cell = cells[i];
            long entry = arrived[slot * size + cell];
            arrived[slot * size + cell] = 0;
            if (entry < bound[cell]) {
                kept.add(cell, amount, entry);
                bound[cell] = (KeptWalks.exitsOf(entry) << KeptWalks.EXITS_SHIFT) + KeptWalks.SOME;
                if (amount < most) {
                    spread(cell, amount, entry, most);
                }
            }
        }
    }

    private void spread(int cell, int amount, long entry, int most) {
        stepEvaluations += Patch.NEIGHBOURS;
        boolean leaves = zones.covers(cell);
        for (int d = 0; d < Patch.NEIGHBOURS; d++) {
            int to = cell + offset[d];
            long onward = entry + (d < Patch.STRAIGHT ? 0 : 1);
            if (leaves) {
                onward += zones.left(cell, to) << KeptWalks.EXITS_SHIFT;
            }
            if (onward < bound[to]) {
                int spent = amount + patch.cost(to);
                if (spent != amount && spent <= most) {
                    arrive(to, spent, onward);
                }
            }
        }
    }

    private void arrive(int cell, int amount, long entry) {
        int slot = amount % RING;
        int at = slot * size + cell;
        if (arrived[at] == 0) {
            waiting[slot][count[slot]++] = cell;
            waitingInAll++;
            arrived[at] = entry;
        } else if (entry < arrived[at]) {
            arrived[at] = entry;
        }
    }

    // ---- what it found -------------------------------------------------------------------------------

    int start() {
        return start;
    }

    /**
     * One more than the place in the lists of the best walk to the cell that spends no more than {@code limit}, or 0
     * when there is none. The walks kept for a cell leave fewer zones the more they spend, so it is the one that
     * spends the most within the limit. Because a walk is kept or dropped on the strength of walks that spend less,
     * the walks within a limit are exactly those a search with that limit for a budget would have kept.
     */
    private int place(int cell, int limit) {
        int place = kept.last(cell);
        while (place != 0 && kept.amount(place) > limit) {
            place = kept.before(place);
        }
        return place;
    }

    /**
     * Whether the creature can end on the cell having spent no more than {@code limit}: its own cell, or one a walk
     * gets to that it may stop on.
     */
    boolean holds(int cell, int limit) {
        return cell == start || (patch.canStop(cell) && place(cell, limit) != 0);
    }

    /** The movement the best walk to the cell within {@code limit} spends, in cells. */
    int amount(int cell, int limit) {
        return kept.amount(place(cell, limit));
    }

    /** How many times the best walk to the cell within {@code limit} leaves a zone. */
    long exits(int cell, int limit) {
        return KeptWalks.exitsOf(kept.entry(place(cell, limit)));
    }

    /**
     * Whether the best walk to {@code a} is to be preferred to the best walk to {@code b}, both within {@code limit}:
     * fewer zones left, then less movement, then fewer diagonal steps, then the cell with the lower y, then the lower
     * x.
     */
    boolean prefers(int a, int b, int limit) {
        int placeA = place(a, limit);
        int placeB = place(b, limit);
        long entryA = kept.entry(placeA);
        long entryB = kept.entry(placeB);
        if (KeptWalks.exitsOf(entryA) != KeptWalks.exitsOf(entryB)) {
            return KeptWalks.exitsOf(entryA) < KeptWalks.exitsOf(entryB);
        }
        if (kept.amount(placeA) != kept.amount(placeB)) {
            return kept.amount(placeA) < kept.amount(placeB);
        }
        return entryA == entryB ? a < b : entryA < entryB;
    }

    /**
     * The best walk within {@code limit} to a cell a walk gets to, as indexes from the start to the cell. Of the
     * walks that are equally good it is the one whose last step comes from the first neighbour in the order of
     * {@link Patch}, and so on back to the start.
     */
    int[] walk(int cell, int limit) {
        int place = place(cell, limit);
        return kept.walk(cell, kept.amount(place), kept.entry(place));
    }

    /** How many steps the search weighed: eight for each walk it kept that had movement left. */
    long stepEvaluations() {
        return stepEvaluations;
    }
}
