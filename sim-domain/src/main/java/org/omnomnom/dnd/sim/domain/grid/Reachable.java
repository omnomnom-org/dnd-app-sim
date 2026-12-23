package org.omnomnom.dnd.sim.domain.grid;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Where a creature can get to with a movement budget, and the best walk to each such cell.
 *
 * <p>A walk goes step by step, each step to one of the eight neighbours that the {@link Passage} lets the creature
 * enter. It spends the {@link Passage#costFt cost} of every cell it steps onto, and it leaves a {@link Zone} on each
 * step from a cell the zone covers to one it does not. The cells the creature can get to are its own cell, whatever
 * the passage says of it, and every cell it may stop on that some walk within the budget ends on. The best walk to
 * such a cell is the one within the budget that leaves the fewest zones, then spends the least movement, then takes
 * the fewest diagonal steps. That is exact: a longer walk is taken whenever it leaves fewer zones and still fits.
 *
 * <p>Where several walks are equally good, the one whose last step comes from the first of N, W, E, S, NW, NE, SW,
 * SE (seen from the cell stepped onto, north being the lower y) is taken, and so on back to the start. On open ground
 * that is the diagonal steps first, then the straight ones. Nothing depends on the order of the zones or of the marks.
 *
 * <p>The search looks no farther than the budget allows, so its cost follows the budget and not the size of the grid.
 */
public final class Reachable {

    private final Passage passage;
    private final Cell start;
    private final Patch patch;
    private final WalkTable walks;

    private Reachable(Passage passage, Cell start, Patch patch, WalkTable walks) {
        this.passage = passage;
        this.start = start;
        this.patch = patch;
        this.walks = walks;
    }

    /**
     * Finds every cell the creature on {@code start} can get to with {@code budgetFt} of movement.
     *
     * @param passage what the creature may do on each cell; {@code start} itself is not checked against it
     * @param budgetFt the movement to spend; with less than one step's worth the creature gets nowhere
     * @param zones the zones a walk should not leave; a zone listed twice counts twice
     */
    public static Reachable from(Passage passage, Cell start, int budgetFt, List<Zone> zones) {
        Objects.requireNonNull(start, "start");
        Objects.requireNonNull(zones, "zones");
        Grid grid = passage.grid();
        int most = mostCells(grid, budgetFt);
        int left = (int) Math.min(start.x(), Math.max(0L, (long) start.x() - most));
        int top = (int) Math.min(start.y(), Math.max(0L, (long) start.y() - most));
        int right = (int) Math.max(start.x(), Math.min(grid.width() - 1L, (long) start.x() + most));
        int bottom = (int) Math.max(start.y(), Math.min(grid.height() - 1L, (long) start.y() + most));
        Patch patch = passage.patch(left, top, right - left + 1, bottom - top + 1);
        WalkTable walks = new WalkTable(patch, patch.index(start.x(), start.y()), most, zones, grid.cellFt());
        return new Reachable(passage, start, patch, walks);
    }

    /**
     * The most movement worth planning with, in cells: the budget, and no more than a walk could use. The best walk
     * never steps onto a cell twice and a step costs at most two cells' worth, so beyond twice the cells of the grid
     * a larger budget changes nothing.
     */
    private static int mostCells(Grid grid, int budgetFt) {
        long useful = 2L * grid.width() * grid.height();
        return (int) Math.max(0, Math.min(budgetFt / grid.cellFt(), Math.min(useful, Integer.MAX_VALUE - 1)));
    }

    /** Whether the creature can end its move on {@code c}: its own cell, or a cell a walk within the budget stops on. */
    public boolean canStopOn(Cell c) {
        int index = patch.index(c.x(), c.y());
        return index >= 0 && walks.holds(index);
    }

    /** The best walk to {@code c}; empty for the creature's own cell and for a cell it cannot end its move on. */
    public Optional<Route> routeTo(Cell c) {
        int index = patch.index(c.x(), c.y());
        return index >= 0 && walks.holds(index) ? route(index) : Optional.empty();
    }

    /**
     * Where to go to act on {@code target} this turn: {@link #toward} when the creature can end its move within range
     * of the target, else empty. It looks only at the cells the creature can get to.
     *
     * @param rangeFt how far from the target the creature may stand to act on it; less than one cell counts as one
     */
    public Optional<Approach> arrive(Cell target, int rangeFt) {
        int goal = bestGoal(target, goalReach(rangeFt));
        return goal < 0 ? Optional.empty() : Optional.of(approach(goal, true));
    }

    /**
     * Where to go to act on {@code target}, or to get nearer to it. A goal cell is any cell other than the target's
     * own within range of it. The answer is one of the cells the creature can get to:
     *
     * <ol>
     *   <li>a goal cell, when it can get to one, and then it arrives;</li>
     *   <li>else the cell from which the walk still to do, to a goal cell it may stop on, is shortest;</li>
     *   <li>else, when other creatures leave no such walk, the cell from which the walk still to do would be shortest
     *       if nobody else were on the map;</li>
     *   <li>else its own cell.</li>
     * </ol>
     *
     * <p>Among cells that are equal so far the best walk decides, by fewest zones left, then least movement, then
     * fewest diagonal steps, then the lower y, then the lower x. The creature's own cell wins every such tie, so it
     * never moves without getting nearer.
     *
     * <p>Finding a goal cell among the cells the creature can get to costs next to nothing. Only when there is none
     * is the walk still to do searched for, outward from the target across the grid until it meets those cells.
     *
     * @param rangeFt how far from the target the creature may stand to act on it; less than one cell counts as one
     */
    public Approach toward(Cell target, int rangeFt) {
        int reach = goalReach(rangeFt);
        int goal = bestGoal(target, reach);
        if (goal >= 0) {
            return approach(goal, true);
        }
        int nearer = nearest(passage, target, reach);
        if (nearer < 0) {
            nearer = nearest(passage.terrainOnly(), target, reach);
        }
        return approach(nearer < 0 ? walks.start() : nearer, false);
    }

    /**
     * How many steps the search weighed to find the walks. The contract allows eight for every cell of the grid and
     * every cell's worth of budget; the tests hold the search to that, and to far less where no zone is about.
     */
    long stepEvaluations() {
        return walks.stepEvaluations();
    }

    // ---- goal cells ----------------------------------------------------------------------------------

    /** How far a goal cell may be from the target, in cells. */
    private int goalReach(int rangeFt) {
        int cellFt = passage.grid().cellFt();
        return Math.max(rangeFt, cellFt) / cellFt;
    }

    /** Of the goal cells the creature can get to, the one whose walk it {@linkplain WalkTable#prefers prefers}; or -1. */
    private int bestGoal(Cell target, int reach) {
        int best = -1;
        int lastX = (int) Math.min(patch.right(), (long) target.x() + reach);
        int lastY = (int) Math.min(patch.bottom(), (long) target.y() + reach);
        for (int y = (int) Math.max(patch.top(), (long) target.y() - reach); y <= lastY; y++) {
            for (int x = (int) Math.max(patch.left(), (long) target.x() - reach); x <= lastX; x++) {
                int index = patch.index(x, y);
                if (walks.holds(index) && !isCell(target, x, y) && (best < 0 || walks.prefers(index, best))) {
                    best = index;
                }
            }
        }
        return best;
    }

    private static boolean isCell(Cell cell, int x, int y) {
        return cell.x() == x && cell.y() == y;
    }

    // ---- getting nearer ------------------------------------------------------------------------------

    /**
     * Of the cells the creature can get to, the one from which the walk still to do under {@code way} to a goal cell
     * it could stop on is shortest; -1 when no such walk leads from any of them.
     */
    private int nearest(Passage way, Cell target, int reach) {
        Grid grid = way.grid();
        Patch ground = way.patch(-1, -1, grid.width() + 2, grid.height() + 2);
        int best = -1;
        for (int cell : Togo.nearest(ground, goals(ground, target, reach), held(ground))) {
            int index = patch.index(ground.x(cell), ground.y(cell));
            if (best < 0 || walks.prefers(index, best)) {
                best = index;
            }
        }
        return best;
    }

    /** The goal cells of {@code ground} that can be stopped on. */
    private static int[] goals(Patch ground, Cell target, int reach) {
        int lastX = (int) Math.min(ground.right(), (long) target.x() + reach);
        int lastY = (int) Math.min(ground.bottom(), (long) target.y() + reach);
        int firstX = (int) Math.max(ground.left(), (long) target.x() - reach);
        int firstY = (int) Math.max(ground.top(), (long) target.y() - reach);
        int[] goals = new int[Math.max(0, lastX - firstX + 1) * Math.max(0, lastY - firstY + 1)];
        int count = 0;
        for (int y = firstY; y <= lastY; y++) {
            for (int x = firstX; x <= lastX; x++) {
                int index = ground.index(x, y);
                if (ground.canStop(index) && !isCell(target, x, y)) {
                    goals[count++] = index;
                }
            }
        }
        return Arrays.copyOf(goals, count);
    }

    /** For each index of {@code ground}, whether it is a cell the creature can get to. */
    private boolean[] held(Patch ground) {
        boolean[] held = new boolean[ground.size()];
        for (int y = patch.top(); y <= patch.bottom(); y++) {
            for (int x = patch.left(); x <= patch.right(); x++) {
                int index = ground.index(x, y);
                if (index >= 0 && walks.holds(patch.index(x, y))) {
                    held[index] = true;
                }
            }
        }
        return held;
    }

    // ---- answers -------------------------------------------------------------------------------------

    private Approach approach(int index, boolean arrives) {
        Cell destination = index == walks.start() ? start : patch.cell(index);
        int feet = walks.amount(index) * passage.grid().cellFt();
        return new Approach(route(index), destination, feet, Math.toIntExact(walks.exits(index)), arrives);
    }

    private Optional<Route> route(int index) {
        if (index == walks.start()) {
            return Optional.empty();
        }
        List<Cell> cells = new ArrayList<>();
        for (int step : walks.walk(index)) {
            cells.add(patch.cell(step));
        }
        return Optional.of(new Route(cells));
    }
}
