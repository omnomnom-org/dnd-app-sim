package org.omnomnom.dnd.sim.domain.grid;

import java.util.Arrays;

/**
 * The best walk from one cell to the best of a set of cells it may end on, found by heading for them instead of
 * finding the walks to every cell first. Its answer is the one {@link WalkTable} gives for the same cells, to the
 * last cell of the route: the end whose best walk leaves the fewest zones, then spends the least movement, then
 * takes the fewest diagonal steps, then the end with the lower y, then the lower x.
 *
 * <p>How. A walk so far is a cell, the movement spent, the zones left and the diagonal steps taken. The search always
 * goes on with the walk that could still become the best: the one with the fewest zones left, then the least
 * movement <em>in all</em>, which is what it has spent and what it must at least still spend, then the fewest
 * diagonal steps, then the least spent. What a walk must at least still spend is how many steps its cell lies from
 * the place the ends are known to lie in: every end lies within {@code slack} steps of {@code target}, a step costs
 * at least one cell's worth and brings the walk at most one step nearer. That count never falls by more than a step
 * costs, so the least movement in all never falls along a walk, and neither do the zones left or the diagonal steps:
 * a walk comes up only after every walk it is built on, and after every walk that is better than it. So the first
 * walk to come up on an end is the best walk to any end. The walks that are exactly as good come up right after it,
 * and the end with the lowest index among them is taken.
 *
 * <p>As in {@link WalkTable}, a walk is dropped when one already kept for its cell spends no more and leaves no more
 * zones. Every walk kept before the search stops is therefore one the table keeps too, with the same numbers, and
 * every walk of the table that the answer could be built on has been kept: the way back along them
 * ({@link KeptWalks}) takes the same steps in both.
 *
 * <p>A walk that cannot end within the budget, by the same count, is not followed at all. So when no end can be
 * reached, the search stops once it has tried the walks that could have: at once when the ends are simply too far.
 *
 * <p>Each search has its own lists, so one search never sees another's, on this thread or any other.
 */
final class DirectWalk {

    /**
     * A walk waits as one number, so that the walk to go on with is the least: the zones left in the high bits, then
     * the movement in all, the diagonal steps and the movement spent, each in this many bits.
     */
    private static final int FIELD = 12;

    private static final long FIELD_MASK = (1L << FIELD) - 1;

    /** The bits left over for the zones left. */
    private static final int EXITS_FIELD = Long.SIZE - 1 - 3 * FIELD;

    private final Patch patch;
    private final ZoneBits zones;
    private final int[] offset;
    private final int start;
    private final int most;

    /**
     * The walks kept. The one kept last for a cell is the one that spends the least to it: walks come up for a cell
     * by the zones they leave, and one that leaves more is kept only if it spends less. Null, like the lists below,
     * until a walk is worth starting.
     */
    private KeptWalks kept;

    /** The walks that wait, as a heap with the least first, and the cell each ends on. */
    private long[] waiting;

    private int[] cells;
    private int count;

    private boolean[] ends;
    private long targetX;
    private long targetY;
    private long slack;
    private long mostExits;

    private int best = -1;
    private long bestWalk;
    private long stepEvaluations;

    /**
     * @param start the index of the cell the walks start on
     * @param most the most movement a walk may spend, in cells
     */
    DirectWalk(Patch patch, ZoneBits zones, int start, int most) {
        this.patch = patch;
        this.zones = zones;
        this.offset = patch.offsets();
        this.start = start;
        this.most = most;
    }

    /**
     * Whether a search with this budget, in cells, and this many zones can be made: its numbers must fit the fields
     * a waiting walk is packed into. A walk leaves at most every zone on every step.
     */
    static boolean packs(int most, int zones) {
        return most <= FIELD_MASK && (long) most * zones < 1L << EXITS_FIELD;
    }

    /**
     * Looks for the best walk to one of the ends. To be asked once.
     *
     * @param ends for each index of the patch, whether a walk may end there; each is the start or a cell the
     *     creature may stop on
     * @param target the cell the ends lie round
     * @param slack how many steps from {@code target} the farthest end may lie
     * @param unprovoked whether only walks that leave no zone count
     * @return whether there is such a walk within the budget
     */
    boolean seek(boolean[] ends, Cell target, long slack, boolean unprovoked) {
        this.ends = ends;
        this.targetX = target.x();
        this.targetY = target.y();
        this.slack = slack;
        this.mostExits = unprovoked ? 0 : Long.MAX_VALUE;
        long ahead = ahead(patch.x(start) - targetX, patch.y(start) - targetY);
        if (ahead <= most) {
            kept = new KeptWalks(patch, zones, 32);
            waiting = new long[32];
            cells = new int[32];
            push(ahead << 2 * FIELD, start);
        }
        while (count > 0 && inPlay(waiting[0])) {
            long walk = waiting[0];
            int cell = cells[0];
            pop();
            settle(cell, walk);
        }
        return best >= 0;
    }

    /** Whether a waiting walk can still be the answer: any walk while there is none, then only one exactly as good. */
    private boolean inPlay(long walk) {
        return best < 0 || walk >>> FIELD == bestWalk >>> FIELD;
    }

    /**
     * How much movement a walk must at least still spend to end on one of the ends, in cells, from a cell that lies
     * {@code across} columns and {@code down} rows from the target.
     */
    private long ahead(long across, long down) {
        return Math.max(0, Math.max(Math.abs(across), Math.abs(down)) - slack);
    }

    /** Keeps the walk if it is worth keeping, and then takes it for an end or tries it a step on. */
    private void settle(int cell, long walk) {
        int amount = (int) (walk & FIELD_MASK);
        if (!isLess(cell, amount)) {
            return;
        }
        long exits = walk >>> 3 * FIELD;
        long diagonals = walk >>> FIELD & FIELD_MASK;
        kept.add(cell, amount, KeptWalks.SOME + (exits << KeptWalks.EXITS_SHIFT) + diagonals);
        if (!ends[cell]) {
            spread(cell, amount, exits, diagonals);
        } else if (best < 0 || cell < best) {
            best = cell;
            bestWalk = walk;
        }
    }

    /** Whether a walk that spends {@code amount} to the cell spends less than every walk kept for it. */
    private boolean isLess(int cell, int amount) {
        int last = kept.last(cell);
        return last == 0 || kept.amount(last) > amount;
    }

    private void spread(int cell, int amount, long exits, long diagonals) {
        stepEvaluations += Patch.NEIGHBOURS;
        boolean leaves = zones.covers(cell);
        long across = patch.x(cell) - targetX;
        long down = patch.y(cell) - targetY;
        for (int d = 0; d < Patch.NEIGHBOURS; d++) {
            int to = cell + offset[d];
            int further = amount + patch.cost(to);
            if (further != amount && further <= most && isLess(to, further)) {
                long left = leaves ? exits + zones.left(cell, to) : exits;
                long inAll = further + ahead(across + Patch.dx(d), down + Patch.dy(d));
                arrive(to, left, inAll, (d < Patch.STRAIGHT ? diagonals : diagonals + 1) << FIELD | further);
            }
        }
    }

    /** Lets a walk wait that has stepped onto a cell, unless it leaves a zone it may not or cannot end in time. */
    private void arrive(int cell, long exits, long inAll, long turnedAndSpent) {
        if (exits <= mostExits && inAll <= most) {
            push(exits << 3 * FIELD | inAll << 2 * FIELD | turnedAndSpent, cell);
        }
    }

    // ---- the walks that wait -------------------------------------------------------------------------

    private void push(long walk, int cell) {
        if (count == waiting.length) {
            waiting = Arrays.copyOf(waiting, 2 * count);
            cells = Arrays.copyOf(cells, 2 * count);
        }
        int at = count++;
        while (at > 0 && waiting[(at - 1) >>> 1] > walk) {
            int above = (at - 1) >>> 1;
            waiting[at] = waiting[above];
            cells[at] = cells[above];
            at = above;
        }
        waiting[at] = walk;
        cells[at] = cell;
    }

    /** Takes the least of the waiting walks away. */
    private void pop() {
        count--;
        long walk = waiting[count];
        int cell = cells[count];
        int at = 0;
        int below = lesserBelow(at);
        while (below >= 0 && waiting[below] < walk) {
            waiting[at] = waiting[below];
            cells[at] = cells[below];
            at = below;
            below = lesserBelow(at);
        }
        waiting[at] = walk;
        cells[at] = cell;
    }

    /** The place of the lesser of the two walks below a place of the heap, or -1 when none is below it. */
    private int lesserBelow(int at) {
        int below = 2 * at + 1;
        if (below >= count) {
            return -1;
        }
        return below + 1 < count && waiting[below + 1] < waiting[below] ? below + 1 : below;
    }

    // ---- what it found -------------------------------------------------------------------------------

    /** Whether the search found a walk to one of the ends. False before it is made. */
    boolean found() {
        return best >= 0;
    }

    /** Whether the search was made. */
    boolean sought() {
        return ends != null;
    }

    /**
     * Whether the search was made and kept no walk to the cell. When it found no walk to an end, that shows of a
     * cell no farther from the target than the ends may be that no walk within the budget gets to it at all: a walk
     * to it could not have been left out for ending too late, since from there it need spend nothing more, so had
     * there been one it would have been kept.
     */
    boolean keptNone(int cell) {
        return ends != null && (kept == null || kept.last(cell) == 0);
    }

    /** The index of the end the best walk leads to. */
    int end() {
        return best;
    }

    /** The movement the best walk spends, in cells. */
    int amount() {
        return (int) (bestWalk & FIELD_MASK);
    }

    /** How many times the best walk leaves a zone. */
    long exits() {
        return bestWalk >>> 3 * FIELD;
    }

    /** The best walk, as indexes from the start to the end; of the walks that are equally good, as {@link KeptWalks} has it. */
    int[] walk() {
        return kept.walk(best, amount(), kept.entry(best, amount()));
    }

    /** How many steps the search weighed. */
    long stepEvaluations() {
        return stepEvaluations;
    }
}
