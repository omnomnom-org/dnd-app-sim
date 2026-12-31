package org.omnomnom.dnd.sim.domain.grid;

import java.util.Arrays;

/**
 * The walks a search keeps, and the way back along them. A kept walk is the least a walk can do that ends on a cell
 * having spent an exact amount of movement: its entry packs the zones it leaves and its diagonal steps into a long,
 * zones first, so that a smaller entry is a better walk. For a cell the walks are linked from the one kept last to
 * the one kept first.
 *
 * <p>The way back is what makes a route the same whoever found it: of the walks that are equally good, the one whose
 * last step comes from the first neighbour in the order of {@link Patch} for which a kept walk, one step earlier,
 * makes exactly this entry; and so on back to the start.
 */
final class KeptWalks {

    /** An entry is this much above (zones left, diagonal steps) packed as two halves of a long, so that 0 is none. */
    static final long SOME = 1;

    static final int EXITS_SHIFT = 32;

    /** For each direction, the direction that points back. */
    private static final int[] OPPOSITE = {3, 2, 1, 0, 7, 6, 5, 4};

    private final Patch patch;
    private final ZoneBits zones;

    /** What a step in each direction adds to an index of the patch. */
    private final int[] offset;

    /** The walks kept, as parallel lists: the amount spent, the entry, and one more than the walk kept before it. */
    private int[] amount;

    private long[] entry;
    private int[] before;
    private int count;

    /** For each index, one more than the place in the lists of the last walk kept for the cell; 0 for none. */
    private final int[] last;

    /** @param room how many walks to make room for at first; the lists grow as they must */
    KeptWalks(Patch patch, ZoneBits zones, int room) {
        this.patch = patch;
        this.zones = zones;
        this.offset = patch.offsets();
        this.last = new int[patch.size()];
        this.amount = new int[room];
        this.entry = new long[room];
        this.before = new int[room];
    }

    static long exitsOf(long entry) {
        return (entry - SOME) >>> EXITS_SHIFT;
    }

    /** What the step from {@code cell} in direction {@code d} adds to an entry. */
    long step(int cell, int d) {
        return (zones.left(cell, cell + offset[d]) << EXITS_SHIFT) + (d < Patch.STRAIGHT ? 0 : 1);
    }

    /** Keeps a walk for the cell; it becomes the cell's last. */
    void add(int cell, int spent, long walk) {
        if (count == amount.length) {
            int more = Math.max(8, 2 * count);
            amount = Arrays.copyOf(amount, more);
            entry = Arrays.copyOf(entry, more);
            before = Arrays.copyOf(before, more);
        }
        amount[count] = spent;
        entry[count] = walk;
        before[count] = last[cell];
        last[cell] = ++count;
    }

    /** One more than the place of the walk kept last for the cell, or 0 when none is kept. */
    int last(int cell) {
        return last[cell];
    }

    /** One more than the place of the walk kept for the same cell before the one at {@code place}; 0 for none. */
    int before(int place) {
        return before[place - 1];
    }

    int amount(int place) {
        return amount[place - 1];
    }

    long entry(int place) {
        return entry[place - 1];
    }

    /** The entry of the walk kept for the cell with exactly this amount spent, or 0 when there is none. */
    long entry(int cell, int spent) {
        for (int place = last[cell]; place != 0; place = before[place - 1]) {
            if (amount[place - 1] == spent) {
                return entry[place - 1];
            }
        }
        return 0;
    }

    /**
     * The way back from a kept walk, as indexes from the cell the walks start on to {@code cell}.
     *
     * @param spent the amount the walk spends
     * @param walk its entry
     */
    int[] walk(int cell, int spent, long walk) {
        int[] back = new int[spent + 1];
        int steps = 0;
        int at = cell;
        int left = spent;
        long made = walk;
        while (left > 0) {
            back[steps++] = at;
            left -= patch.cost(at);
            int d = lastStep(at, left, made);
            at += offset[d];
            made -= step(at, OPPOSITE[d]);
        }
        int[] way = new int[steps + 1];
        way[0] = at;
        for (int i = 1; i <= steps; i++) {
            way[i] = back[steps - i];
        }
        return way;
    }

    /**
     * The first direction in which a neighbour lies from which a kept walk, having spent {@code earlier}, steps onto
     * the cell to make {@code made}. There always is one: an entry is kept only when such a walk made it.
     */
    private int lastStep(int cell, int earlier, long made) {
        int d = 0;
        while (!makes(cell + offset[d], OPPOSITE[d], earlier, made)) {
            d++;
        }
        return d;
    }

    /** Whether a walk kept for {@code from} with this amount spent makes {@code made} by a step in direction {@code d}. */
    private boolean makes(int from, int d, int spent, long made) {
        long earlier = entry(from, spent);
        return earlier != 0 && earlier + step(from, d) == made;
    }
}
