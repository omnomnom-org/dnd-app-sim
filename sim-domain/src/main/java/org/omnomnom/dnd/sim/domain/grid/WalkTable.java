package org.omnomnom.dnd.sim.domain.grid;

import java.util.Arrays;
import java.util.List;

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

    /** For each direction, the direction that points back. */
    private static final int[] OPPOSITE = {3, 2, 1, 0, 7, 6, 5, 4};

    /** An entry is 0 for "no walk", else this much above (zones left, diagonal steps) packed as two halves of a long. */
    private static final long SOME = 1;

    private static final int EXITS_SHIFT = 32;

    /** A step costs one or two cells' worth, so walks of three amounts in a row are all that wait at one time. */
    private static final int RING = 3;

    private final Patch patch;
    private final int start;
    private final int size;

    /** What a step in each direction adds to an index of the patch. */
    private final int[] offset;

    /** How many machine words it takes to give every zone a bit. */
    private final int words;

    /** For each index, in {@link #words} words: a bit for every zone that covers the cell. Null while none does. */
    private long[] inside;

    /** For each index: whether any zone covers the cell, so that a step from it can leave one. Null while none does. */
    private boolean[] zoned;

    /** For each index: an entry of this much or more is no better than a walk already kept for the cell. */
    private final long[] bound;

    /** For each amount that waits (by its remainder) and each index: the least entry that has arrived there. */
    private final long[] arrived;

    /** For each amount that waits (by its remainder): the cells an entry has arrived on, and how many they are. */
    private final int[][] waiting = new int[RING][];

    private final int[] count = new int[RING];
    private int waitingInAll;

    /** The walks kept, as parallel lists: the amount spent, the entry, and one more than the walk kept before it. */
    private int[] keptAmount;

    private long[] keptEntry;
    private int[] keptBefore;
    private int kept;

    /** For each index, one more than the place in the lists of the last walk kept for the cell; 0 for none. */
    private final int[] last;

    private long stepEvaluations;

    /**
     * @param start the index of the cell the walks start on
     * @param most the most movement a walk may spend, in cells
     * @param zones the zones whose exits count, each as often as it is listed
     * @param grid the grid the zones lie on
     */
    WalkTable(Patch patch, int start, int most, List<Zone> zones, Grid grid) {
        this.patch = patch;
        this.start = start;
        this.size = patch.size();
        this.offset = patch.offsets();
        this.words = (zones.size() + Long.SIZE - 1) / Long.SIZE;
        this.bound = new long[size];
        this.arrived = new long[RING * size];
        this.last = new int[size];
        int cells = (patch.right() - patch.left() + 1) * (patch.bottom() - patch.top() + 1);
        this.keptAmount = new int[cells];
        this.keptEntry = new long[cells];
        this.keptBefore = new int[cells];
        for (int slot = 0; slot < RING; slot++) {
            waiting[slot] = new int[size];
        }
        for (int z = 0; z < zones.size(); z++) {
            cover(zones.get(z), grid, z);
        }
        Arrays.fill(bound, Long.MAX_VALUE);
        arrive(start, 0, SOME);
        for (int amount = 0; amount <= most && waitingInAll > 0; amount++) {
            settle(amount, most);
        }
    }

    // ---- zones ---------------------------------------------------------------------------------------

    /**
     * Gives the cells of the patch that a zone covers the zone's bit. A zone that reaches one cell is asked about the
     * eight cells round its centre; a longer one works its cover out once.
     */
    private void cover(Zone zone, Grid grid, int bit) {
        int reach = zone.reachFt() / grid.cellFt();
        Cell center = zone.center();
        long columns = Math.min(patch.right(), (long) center.x() + reach) - Math.max(patch.left(), (long) center.x() - reach);
        long rows = Math.min(patch.bottom(), (long) center.y() + reach) - Math.max(patch.top(), (long) center.y() - reach);
        if (reach < 1 || columns < 0 || rows < 0) {
            return;
        }
        if (reach == 1) {
            coverBeside(zone, grid, bit);
        } else {
            coverAll(Zone.Cover.of(zone, grid), bit);
        }
    }

    private void coverBeside(Zone zone, Grid grid, int bit) {
        for (int d = 0; d < Patch.NEIGHBOURS; d++) {
            long x = (long) zone.center().x() + Patch.dx(d);
            long y = (long) zone.center().y() + Patch.dy(d);
            if (patch.holds(x, y) && zone.covers((int) x, (int) y, grid)) {
                cover(patch.index((int) x, (int) y), bit);
            }
        }
    }

    private void coverAll(Zone.Cover cover, int bit) {
        for (int row = 0; row < cover.height(); row++) {
            for (int column = 0; column < cover.width(); column++) {
                int cell = patch.index(cover.left() + column, cover.top() + row);
                if (cell >= 0 && cover.covers(cover.left() + column, cover.top() + row)) {
                    cover(cell, bit);
                }
            }
        }
    }

    private void cover(int cell, int bit) {
        if (zoned == null) {
            zoned = new boolean[size];
            inside = new long[Math.multiplyExact(size, words)];
        }
        inside[cell * words + bit / Long.SIZE] |= 1L << bit;
        zoned[cell] = true;
    }

    /** How many zones cover {@code from} and not {@code to}: the zones a step from the one to the other leaves. */
    private long zonesLeft(int from, int to) {
        if (inside == null) {
            return 0;
        }
        long exits = 0;
        for (int w = 0; w < words; w++) {
            exits += Long.bitCount(inside[from * words + w] & ~inside[to * words + w]);
        }
        return exits;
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
                keep(cell, amount, entry);
                if (amount < most) {
                    spread(cell, amount, entry, most);
                }
            }
        }
    }

    private void keep(int cell, int amount, long entry) {
        if (kept == keptAmount.length) {
            keptAmount = Arrays.copyOf(keptAmount, 2 * kept);
            keptEntry = Arrays.copyOf(keptEntry, 2 * kept);
            keptBefore = Arrays.copyOf(keptBefore, 2 * kept);
        }
        keptAmount[kept] = amount;
        keptEntry[kept] = entry;
        keptBefore[kept] = last[cell];
        last[cell] = ++kept;
        bound[cell] = (exitsOf(entry) << EXITS_SHIFT) + SOME;
    }

    private void spread(int cell, int amount, long entry, int most) {
        stepEvaluations += Patch.NEIGHBOURS;
        boolean leaves = zoned != null && zoned[cell];
        for (int d = 0; d < Patch.NEIGHBOURS; d++) {
            int to = cell + offset[d];
            long onward = entry + (d < Patch.STRAIGHT ? 0 : 1);
            if (leaves) {
                onward += zonesLeft(cell, to) << EXITS_SHIFT;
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

    /** What the step from {@code cell} in direction {@code d} adds to an entry. */
    private long step(int cell, int d) {
        return (zonesLeft(cell, cell + offset[d]) << EXITS_SHIFT) + (d < Patch.STRAIGHT ? 0 : 1);
    }

    private static long exitsOf(long entry) {
        return (entry - SOME) >>> EXITS_SHIFT;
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
        int place = last[cell];
        while (place != 0 && keptAmount[place - 1] > limit) {
            place = keptBefore[place - 1];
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
        return keptAmount[place(cell, limit) - 1];
    }

    /** How many times the best walk to the cell within {@code limit} leaves a zone. */
    long exits(int cell, int limit) {
        return exitsOf(keptEntry[place(cell, limit) - 1]);
    }

    /**
     * Whether the best walk to {@code a} is to be preferred to the best walk to {@code b}, both within {@code limit}:
     * fewer zones left, then less movement, then fewer diagonal steps, then the cell with the lower y, then the lower
     * x.
     */
    boolean prefers(int a, int b, int limit) {
        int placeA = place(a, limit);
        int placeB = place(b, limit);
        long entryA = keptEntry[placeA - 1];
        long entryB = keptEntry[placeB - 1];
        if (exitsOf(entryA) != exitsOf(entryB)) {
            return exitsOf(entryA) < exitsOf(entryB);
        }
        if (keptAmount[placeA - 1] != keptAmount[placeB - 1]) {
            return keptAmount[placeA - 1] < keptAmount[placeB - 1];
        }
        return entryA != entryB ? entryA < entryB : a < b;
    }

    /**
     * The best walk within {@code limit} to a cell a walk gets to, as indexes from the start to the cell. Of the
     * walks that are equally good it is the one whose last step comes from the first neighbour in the order of
     * {@link Patch}, and so on back to the start.
     */
    int[] walk(int cell, int limit) {
        int place = place(cell, limit);
        int amount = keptAmount[place - 1];
        long entry = keptEntry[place - 1];
        int[] back = new int[amount + 1];
        int steps = 0;
        int at = cell;
        while (amount > 0) {
            back[steps++] = at;
            amount -= patch.cost(at);
            int d = lastStep(at, amount, entry);
            at += offset[d];
            entry -= step(at, OPPOSITE[d]);
        }
        int[] walk = new int[steps + 1];
        walk[0] = at;
        for (int i = 1; i <= steps; i++) {
            walk[i] = back[steps - i];
        }
        return walk;
    }

    /**
     * The first direction in which a neighbour lies from which a kept walk, having spent {@code earlier}, steps onto
     * the cell to make {@code entry}. There always is one: an entry is kept only when such a walk made it.
     */
    private int lastStep(int cell, int earlier, long entry) {
        int d = 0;
        while (!makes(cell + offset[d], OPPOSITE[d], earlier, entry)) {
            d++;
        }
        return d;
    }

    /** Whether a walk kept for {@code from} with this amount spent makes {@code entry} by a step in direction {@code d}. */
    private boolean makes(int from, int d, int amount, long entry) {
        long before = keptEntry(from, amount);
        return before != 0 && before + step(from, d) == entry;
    }

    /** The entry of the walk kept for the cell with this amount spent, or 0 when there is none. */
    private long keptEntry(int cell, int amount) {
        for (int place = last[cell]; place != 0; place = keptBefore[place - 1]) {
            if (keptAmount[place - 1] == amount) {
                return keptEntry[place - 1];
            }
        }
        return 0;
    }

    /** How many steps the search weighed: eight for each walk it kept that had movement left. */
    long stepEvaluations() {
        return stepEvaluations;
    }
}
