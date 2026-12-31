package org.omnomnom.dnd.sim.domain.grid;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.IntFunction;
import java.util.function.IntToDoubleFunction;

/**
 * Every way for a creature to place an area from where it stands, and whom each of them covers. That is a matter of the cells alone. So it
 * is worked out once, and then asked for the best way as often as what is at stake changes: a caster weighs a spell from each of its slots.
 *
 * <p>For a sphere every cell of the ground in its range is looked at: the whole grid holds a few hundred. One that covers the same as the cell
 * to its left or the one above it is no other way. A cone or a line can be pointed anywhere, and the ways are those that lead through the
 * cells of a square about the creature, {@value #ASIDE} steps off, 40 in all. An area about the creature itself or about somebody has none.
 */
public final class Placings {

    /** How far off the cells are through which a cone or a line is pointed. */
    private static final int ASIDE = 5;

    private final int gains;
    /** How many numbers it takes to hold a bit for everybody. */
    private final int words;
    /** Place by place who is covered, a bit for each of those to win and then one for each of those to lose. */
    private final long[] covered;
    private final IntFunction<Cell> cellOf;
    /** The places that are worth a look, in order, and how many they are. */
    private final int[] ways;
    private int count;

    private Placings(int gains, int all, int places, IntFunction<Cell> cellOf) {
        this.gains = gains;
        this.words = (all + Long.SIZE - 1) / Long.SIZE;
        this.covered = new long[places * words];
        this.cellOf = cellOf;
        this.ways = new int[places];
    }

    /**
     * The ways to place {@code area} from {@code from}.
     *
     * @param gains where those stand that it is to cover
     * @param losses where those stand that it is not to cover
     */
    public static Placings of(Area area, Cell from, Grid grid, List<Cell> gains, List<Cell> losses) {
        List<Cell> all = new ArrayList<>(gains);
        all.addAll(losses);
        return switch (area) {
            case Area.Sphere sphere -> onTheGround(sphere, from, grid, gains.size(), all);
            case Area.Cone cone -> around(cone, from, grid.cellFt(), gains.size(), all);
            case Area.Line line -> around(line, from, grid.cellFt(), gains.size(), all);
            case Area.Emanation about -> new Placings(0, 0, 0, place -> from);
            case Area.Single one -> new Placings(0, 0, 0, place -> from);
        };
    }

    private static Placings around(Area area, Cell from, int cellFt, int gains, List<Cell> all) {
        List<Cell> aims = GridMath.cellsWithin(from, ASIDE, 1).stream().filter(cell -> GridMath.stepDistance(from, cell) == ASIDE).toList();
        Placings placings = new Placings(gains, all.size(), aims.size(), aims::get);
        for (int place = 0; place < aims.size(); place++) {
            for (int i = 0; i < all.size(); i++) {
                if (area.covers(from, aims.get(place), all.get(i), cellFt)) {
                    placings.cover(place, i);
                }
            }
            if (placings.wins(place)) {
                placings.ways[placings.count++] = place;
            }
        }
        return placings;
    }

    private static Placings onTheGround(Area.Sphere sphere, Cell from, Grid grid, int gains, List<Cell> all) {
        int width = grid.width();
        Placings placings = new Placings(gains, all.size(), width * grid.height(), place -> new Cell(place % width, place / width));
        Box winning = Box.NONE;
        for (int i = 0; i < all.size(); i++) {
            Box covering = Box.about(all.get(i), sphere.radiusFt() / grid.cellFt(), grid);
            placings.coverFrom(covering, width, i);
            winning = i < gains ? winning.with(covering) : winning;
        }
        // No cell outside of those from which something is won is a way, and none of them covers the same as one of these.
        Box looked = Box.about(from, sphere.rangeFt() / grid.cellFt(), grid).within(winning);
        for (int y = looked.top(); y <= looked.bottom(); y++) {
            for (int x = looked.left(); x <= looked.right(); x++) {
                int place = y * width + x;
                // Most cells cover nobody to win, which is quicker to see than whether a neighbour covers the same.
                if (placings.wins(place) && !(x > looked.left() && placings.isTheSame(place, place - 1, grid))
                        && !(y > looked.top() && placings.isTheSame(place, place - width, grid)) && !grid.isWall(new Cell(x, y))) {
                    placings.ways[placings.count++] = place;
                }
            }
        }
        return placings;
    }

    /** The cells of the grid within so many steps of one, its edges included. */
    private record Box(int left, int top, int right, int bottom) {

        /** No cell at all. */
        static final Box NONE = new Box(Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE);

        static Box about(Cell cell, int steps, Grid grid) {
            return new Box(Math.max(0, cell.x() - steps), Math.max(0, cell.y() - steps),
                    Math.min(grid.width() - 1, cell.x() + steps), Math.min(grid.height() - 1, cell.y() + steps));
        }

        /** The smallest box that holds both. */
        Box with(Box other) {
            return new Box(Math.min(left, other.left), Math.min(top, other.top), Math.max(right, other.right), Math.max(bottom, other.bottom));
        }

        /** What the two have in common; its edges are the wrong way round when that is nothing. */
        Box within(Box other) {
            return new Box(Math.max(left, other.left), Math.max(top, other.top), Math.min(right, other.right), Math.min(bottom, other.bottom));
        }
    }

    /** The creature is covered from each of these cells. */
    private void coverFrom(Box cells, int width, int creature) {
        for (int y = cells.top(); y <= cells.bottom(); y++) {
            for (int x = cells.left(); x <= cells.right(); x++) {
                cover(y * width + x, creature);
            }
        }
    }

    private void cover(int place, int creature) {
        covered[place * words + creature / Long.SIZE] |= 1L << creature;
    }

    /** Whether the {@code other} place was looked at before and covers the same. */
    private boolean isTheSame(int place, int other, Grid grid) {
        for (int k = 0; k < words; k++) {
            if (covered[place * words + k] != covered[other * words + k]) {
                return false;
            }
        }
        return !grid.isWall(cellOf.apply(other));
    }

    /** Whether the place covers somebody to win: one that does not is no way. */
    private boolean wins(int place) {
        for (int i = 0; i < gains; i++) {
            if ((covered[place * words + i / Long.SIZE] & 1L << i) != 0) {
                return true;
            }
        }
        return false;
    }

    /**
     * Where to aim for the most, if there is a way that is worth anything: the first of equals, row by row.
     *
     * @param worth for each of those to win what is won with it, and then for each of those to lose what is lost, never less than nothing
     */
    public Optional<Cell> best(double[] worth) {
        return best(worth, i -> worth[gains + i]);
    }

    /**
     * The same, when what is lost is worked out only as it is needed: what is lost with a way only lessens it, so it is not asked about a
     * way that wins no more than the best one found before it is worth.
     *
     * @param won for each of those to win what is won with it; it may hold more after these
     * @param harm what is lost with each of those to lose, never less than nothing
     */
    public Optional<Cell> best(double[] won, IntToDoubleFunction harm) {
        int best = -1;
        double most = 0;
        for (int i = 0; i < count; i++) {
            double here = wonWith(ways[i], won);
            if (here > most) {
                here -= lostWith(ways[i], harm);
                if (here > most) {
                    best = ways[i];
                    most = here;
                }
            }
        }
        return best < 0 ? Optional.empty() : Optional.of(cellOf.apply(best));
    }

    private double wonWith(int place, double[] won) {
        double sum = 0;
        for (int k = 0; k < words; k++) {
            for (long rest = covered[place * words + k]; rest != 0; rest &= rest - 1) {
                int i = k * Long.SIZE + Long.numberOfTrailingZeros(rest);
                if (i >= gains) {
                    return sum;
                }
                sum += won[i];
            }
        }
        return sum;
    }

    private double lostWith(int place, IntToDoubleFunction harm) {
        double sum = 0;
        for (int k = gains / Long.SIZE; k < words; k++) {
            for (long rest = covered[place * words + k]; rest != 0; rest &= rest - 1) {
                int i = k * Long.SIZE + Long.numberOfTrailingZeros(rest) - gains;
                if (i >= 0) {
                    sum += harm.applyAsDouble(i);
                }
            }
        }
        return sum;
    }
}
