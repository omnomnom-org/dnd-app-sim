package org.omnomnom.dnd.sim.domain.grid;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiFunction;
import java.util.function.ToDoubleFunction;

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
 * <p>How the questions are answered, and what they cost. There are two ways, and they give the same answers to the
 * last cell of a route; the tests hold them to that on thousands of battlefields.
 *
 * <ul>
 *   <li><b>Heading for the target.</b> {@link #arrive}, {@link #toward} and {@link #towardWithoutExits} ask about
 *       one target, and are answered by a search that goes on with the walk that can still become the best, and
 *       looks at little but the cells on the way ({@link DirectWalk}). It costs a few cells for each cell of the
 *       walk it finds; more when the best walk must keep out of a reach, since every walk that leaves no zone and
 *       could still arrive is tried first. A target the creature cannot arrive at is closed up on the same way
 *       ({@link #toward} says how), unless the cells nearest the target in steps cannot be got to, which is rare
 *       on open maps and then costs what the other way costs on top of the searches already made.</li>
 *   <li><b>The walks to every cell.</b> {@link #canStopOn} and {@link #routeTo} ask about any cell, so the first of
 *       them finds the best walk to every cell within the budget ({@link WalkTable}), which costs eight steps for
 *       every cell and more where zones are about. They are kept, every later answer is read from them, and a
 *       question about a target is then answered from them too.</li>
 * </ul>
 *
 * <p>{@link #from} itself only lays out the ground round the start and the zones on it. So one search made for the
 * largest budget a turn can have, and {@link #within} for each smaller one, shares that ground between all the
 * questions of the turn; each question about a target is then a search of its own, and none waits on another.
 *
 * <p>An instance and its {@link #within} views may be asked by several threads: nothing is shared between questions
 * but what never changes once made, and the walks to every cell, which two threads that ask at once each find, and
 * find the same. Nothing is shared between instances, so fights that run side by side do not see each other.
 */
public final class Reachable {

    /**
     * How the windows are cut in which the walk still to do is searched for. The answers do not depend on it, only
     * the work does.
     *
     * @param room how many cells a first window reaches beyond the creature's cells and the goal cells, over and
     *     above the gap between them, which is the least the walk still to do can be
     * @param share a window that holds at least one cell in this many of the grid is widened to the whole grid at
     *     once: there is little left to save, and every search of the whole grid shares one view of the ground
     */
    record Windowing(int room, int share) {

        /** Room for a walk that goes a little out of its way, and the whole grid from a quarter of it. */
        static final Windowing USUAL = new Windowing(3, 4);

        long next(long roomBefore) {
            return 2 * roomBefore + Math.max(1, room);
        }
    }

    /**
     * What the answers for every budget share: the ground round the start, the zones on it, and the walks to every
     * cell, which are found the first time an answer needs them and then kept.
     */
    private static final class Search {

        private final Patch patch;
        private final int start;
        private final int most;
        private final ZoneBits zones;
        private final Grounds grounds;
        private final Windowing windowing;
        private final AtomicReference<WalkTable> all = new AtomicReference<>();

        /** How many steps the searches that head for a target have weighed. */
        private final AtomicLong weighed = new AtomicLong();

        Search(Patch patch, int start, int most, ZoneBits zones, Grounds grounds, Windowing windowing) {
            this.patch = patch;
            this.start = start;
            this.most = most;
            this.zones = zones;
            this.grounds = grounds;
            this.windowing = windowing;
        }

        /** Whether the walks to every cell have been found. */
        boolean foundAll() {
            return all.get() != null;
        }

        /** The walks to every cell. Two threads that ask at once each find them, and they find the same. */
        WalkTable all() {
            WalkTable found = all.get();
            if (found == null) {
                found = new WalkTable(patch, start, most, zones);
                all.set(found);
            }
            return found;
        }
    }

    private final Passage passage;
    private final Cell start;
    private final Patch patch;
    private final Search search;

    /** The budget this answers for, in cells. */
    private final int limit;

    /** Whether a question about a target is answered by heading for it, where that can be done. */
    private final boolean direct;

    private final Grounds grounds;
    private final Windowing windowing;

    private Reachable(Passage passage, Cell start, Search search, int limit, boolean direct) {
        this.passage = passage;
        this.start = start;
        this.patch = search.patch;
        this.search = search;
        this.limit = limit;
        this.direct = direct;
        this.grounds = search.grounds;
        this.windowing = search.windowing;
    }

    /**
     * Where the creature on {@code start} can get to with {@code budgetFt} of movement. Nothing is searched yet: the
     * ground round the start is laid out, and each question searches for what it needs.
     *
     * @param passage what the creature may do on each cell; {@code start} itself is not checked against it
     * @param budgetFt the movement to spend; with less than one step's worth the creature gets nowhere
     * @param zones the zones a walk should not leave; a zone listed twice counts twice
     */
    public static Reachable from(Passage passage, Cell start, int budgetFt, List<Zone> zones) {
        return from(passage, start, budgetFt, zones, Windowing.USUAL);
    }

    /** {@link #from(Passage, Cell, int, List)} with windows cut another way, for the tests of the windows. */
    static Reachable from(Passage passage, Cell start, int budgetFt, List<Zone> zones, Windowing windowing) {
        Objects.requireNonNull(start, "start");
        Objects.requireNonNull(zones, "zones");
        Grid grid = passage.grid();
        int most = mostCells(grid, budgetFt);
        int left = lowEdge(start.x(), most);
        int top = lowEdge(start.y(), most);
        int right = highEdge(start.x(), most, grid.width());
        int bottom = highEdge(start.y(), most, grid.height());
        Patch patch = passage.patch(left, top, right - left + 1, bottom - top + 1);
        ZoneBits covered = new ZoneBits(patch, zones, grid);
        Search search = new Search(patch, patch.index(start.x(), start.y()), most, covered, new Grounds(passage), windowing);
        return new Reachable(passage, start, search, most, true);
    }

    /**
     * The same answers, every one of them read from the walks to every cell, which are found once for all of them:
     * the plain way, which the headed-for answers are held to agree with. It is for a turn that asks many questions
     * from one cell. How many that is depends on the scene, the budget and how far off the targets are: in one set
     * of measurements on the library's maps ten questions in a turn cost the same either way, in another twelve were
     * still cheaper asked directly. A caller that asks about many targets should measure its own turn.
     * {@link #canStopOn} and {@link #routeTo} read from those walks in any case, and once either has been asked,
     * so does every answer.
     */
    public Reachable thorough() {
        return new Reachable(passage, start, search, limit, false);
    }

    /** Whether the walks to every cell have been found, for this or any other answer from the same search. */
    boolean foundAll() {
        return search.foundAll();
    }

    private WalkTable walks() {
        return search.all();
    }

    /** Whether a question about a target is to be answered by heading for it. */
    private boolean heads() {
        return direct && !search.foundAll() && DirectWalk.packs(limit, search.zones.count());
    }

    /**
     * The most movement worth planning with, in cells: the budget, and no more than a walk could use. The best walk
     * never steps onto a cell twice and a step costs at most two cells' worth, so beyond twice the cells of the grid
     * a larger budget changes nothing.
     */
    private static int mostCells(Grid grid, int budgetFt) {
        long asked = budgetFt / grid.cellFt();
        if (asked <= 0) {
            return 0;
        }
        long useful = Math.min(2L * grid.width() * grid.height(), Integer.MAX_VALUE - 1L);
        return (int) Math.min(asked, useful);
    }

    /**
     * The first column or row of the window a search works in: {@code most} cells before the start and not off the
     * grid. A start that is itself before the grid keeps its own, so that the window always holds the start.
     */
    private static int lowEdge(int at, int most) {
        if (at <= 0) {
            return at;
        }
        return (int) Math.max(0L, (long) at - most);
    }

    /** The last column or row of that window, on a side of the grid that is {@code size} cells long. */
    private static int highEdge(int at, int most, int size) {
        if (at >= size - 1) {
            return at;
        }
        return (int) Math.min(size - 1L, (long) at + most);
    }

    /**
     * The answers for a smaller budget: every answer of the result is the answer {@link #from} would give for the
     * same passage, start and zones with {@code budgetFt}. It shares the ground laid out and, once they are found,
     * the walks to every cell, so one search with the largest budget a turn can have (a Dash, say) serves every
     * smaller one.
     *
     * <p>For the walks to every cell this holds because a walk is kept or dropped on the strength of walks that spend
     * less movement, never more: the walks found that spend no more than {@code budgetFt} are exactly the walks a
     * search with that budget finds. A search that heads for a target is simply made with the smaller budget.
     *
     * @throws IllegalArgumentException when {@code budgetFt} holds more steps than the budget this answers for
     */
    public Reachable within(int budgetFt) {
        int cells = mostCells(passage.grid(), budgetFt);
        if (cells > limit) {
            throw new IllegalArgumentException("walks were found for " + limit * (long) passage.grid().cellFt()
                    + " ft of movement, which cannot answer for " + budgetFt + " ft");
        }
        return new Reachable(passage, start, search, cells, direct);
    }

    /**
     * Whether {@code c} is one of the cells the creature can end its move on: the cell it starts on, always, whatever
     * the passage says of that cell, and every cell the passage lets it stop on that a walk within the budget reaches.
     * This is about the creature's move as a whole; {@link Passage#canStop} is about one cell, and knows no start.
     */
    public boolean canStopOn(Cell c) {
        int index = patch.index(c.x(), c.y());
        return index >= 0 && walks().holds(index, limit);
    }

    /** The best walk to {@code c}; empty for the creature's own cell and for a cell it cannot end its move on. */
    public Optional<Route> routeTo(Cell c) {
        int index = patch.index(c.x(), c.y());
        return index >= 0 && walks().holds(index, limit) ? route(index) : Optional.empty();
    }

    /**
     * The best walk to the cell on which it is worst for the creature to stand the least, by {@code harm}: of the cells it can
     * end its move on, its own among them, the one with the least of it. Among equals the best walk decides, as in
     * {@link #toward}, so it does not move without gaining by it. It is asked of every such cell once, and answered from the
     * walks to every cell.
     *
     * @param unprovoked only cells it gets to by a walk that leaves no zone
     * @return the walk; its {@link Approach#arrives()} says nothing here
     */
    public Approach toLeast(ToDoubleFunction<Cell> harm, boolean unprovoked) {
        WalkTable found = walks();
        int best = found.start();
        double least = harm.applyAsDouble(start);
        for (int index = 0; index < patch.size(); index++) {
            if (index != found.start() && found.holds(index, limit) && !(unprovoked && found.exits(index, limit) > 0)) {
                double there = harm.applyAsDouble(patch.cell(index));
                if (there < least || there == least && found.prefers(index, best, limit)) {
                    best = index;
                    least = there;
                }
            }
        }
        return approach(best, true);
    }

    /**
     * Where to go to act on {@code target} this turn: {@link #toward} when the creature can end its move within range
     * of the target, else empty. A target too far off in steps alone costs nothing to rule out.
     *
     * @param rangeFt how far from the target the creature may stand to act on it; less than one cell counts as one
     */
    public Optional<Approach> arrive(Cell target, int rangeFt) {
        int reach = goalReach(passage.grid(), rangeFt);
        if (heads()) {
            DirectWalk walk = arriving(target, reach, false);
            return walk.found() ? Optional.of(approach(walk, true)) : Optional.empty();
        }
        int goal = bestGoal(target, reach, false);
        return goal < 0 ? Optional.empty() : Optional.of(approach(goal, true));
    }

    /**
     * Where to go to act on {@code target}, or to get nearer to it. A goal cell is any cell other than the target's
     * own within range of it ({@link #isGoal}). The answer is one of the cells the creature can get to:
     *
     * <ol>
     *   <li>a goal cell, when it can get to one, and then it arrives;</li>
     *   <li>else the cell from which the walk still to do, to a goal cell it may stop on, is shortest;</li>
     *   <li>else, when no goal cell is free or none can be walked to, the cell from which the walk still to do is
     *       shortest to any goal cell that is ground, whoever stands on it: the walk there keeps to the passage, so an
     *       opponent in the way is still in the way, and only its last step may be onto a cell that is taken;</li>
     *   <li>else, when the other creatures leave no such walk either, the cell from which the walk still to do would
     *       be shortest if nobody else were on the map;</li>
     *   <li>else its own cell.</li>
     * </ol>
     *
     * <p>Among cells that are equal so far the best walk decides, by fewest zones left, then least movement, then
     * fewest diagonal steps, then the lower y, then the lower x. The creature's own cell wins every such tie, so it
     * never moves without getting nearer.
     *
     * <p>Cost. When the creature cannot arrive, each of the three rules above that is tried looks for the cells
     * nearest a goal cell, and then for the best walk to one of them. On open ground a walk leads straight from the
     * creature's nearest cells to a goal cell, and that is all it takes to know them ({@link StraightTogo}): a few
     * cells for each step between. Otherwise a search runs outward from the goal cells towards the creature
     * ({@link DirectTogo}) over the cells that lie on some shortest way between the two, and no others. From the
     * walks to every cell, the search runs evenly outward from the goal cells instead ({@link Togo}). The bound in
     * every case: at most eight steps weighed for each cell from which a goal cell is nearer than it is from the
     * creature's cells or, when no walk joins them at all, for each cell a goal cell can be walked to from; never
     * more than eight for each cell of the grid, three times over.
     *
     * <p>Its work and its memory do not follow the size of the grid as such. They follow a window: the creature's
     * cells and the goal cells, with as many cells of room round them as the gap between them and three more. The
     * window is widened, to more than twice the room each time, only when a walk round its outside could be shorter
     * than what was found inside it, and it becomes the whole grid once it holds a quarter of it. So a target a few
     * cells out of reach costs the same on any grid, and the cost grows with the distance to the target, with its
     * square at worst, whatever the budget: a target across the map is searched for across the map. The view of the
     * ground in a window is laid out once and kept for the next call that needs the same window.
     *
     * @param rangeFt how far from the target the creature may stand to act on it; less than one cell counts as one
     */
    public Approach toward(Cell target, int rangeFt) {
        return toward(target, rangeFt, false);
    }

    /**
     * {@link #toward} among the cells the creature can get to by a walk that leaves no zone: where to go to act on
     * {@code target}, or to get nearer to it, without provoking anybody. Its answer never has an exit. When it is the
     * creature's own cell, no walk that leaves no zone gets it nearer.
     *
     * @param rangeFt how far from the target the creature may stand to act on it; less than one cell counts as one
     */
    public Approach towardWithoutExits(Cell target, int rangeFt) {
        return toward(target, rangeFt, true);
    }

    private Approach toward(Cell target, int rangeFt, boolean unprovoked) {
        int reach = goalReach(passage.grid(), rangeFt);
        if (heads()) {
            Optional<Approach> headed = headed(target, reach, unprovoked);
            if (headed.isPresent()) {
                return headed.get();
            }
        }
        int goal = bestGoal(target, reach, unprovoked);
        if (goal >= 0) {
            return approach(goal, true);
        }
        int nearer = -1;
        for (Tier tier : Tier.values()) {
            if (nearer < 0) {
                nearer = nearest(tier, target, reach, unprovoked);
            }
        }
        return approach(nearer < 0 ? walks().start() : nearer, false);
    }

    /**
     * How many steps the search for the walks to every cell weighed, whatever smaller budget this answers for; it is
     * made if it has not been. The contract allows eight for every cell of the grid and every cell's worth of budget;
     * the tests hold the search to that, and to far less where no zone is about.
     */
    long stepEvaluations() {
        return walks().stepEvaluations();
    }

    /**
     * How many steps the searches that head for a target have weighed so far, for this and every other answer from
     * the same search. The tests hold it to a few for each cell of the walk found.
     */
    long headedStepEvaluations() {
        return search.weighed.get();
    }

    /**
     * How many cells the views of the ground hold that the searches for the walk still to do have laid out so far,
     * for this and every other answer from the same search. The tests hold it to the windows, not the grid.
     */
    long groundCells() {
        return grounds.cells();
    }

    // ---- heading for the target ----------------------------------------------------------------------

    /**
     * {@link #toward} by heading for the target; empty when that way cannot say, and the walks to every cell must.
     *
     * <p>When the creature cannot arrive, the cell to close up to is looked for in two steps. First the cells nearest
     * a goal cell are found among all the cells the creature might get to: its own, and every cell it may stop on
     * that lies within its budget in steps and that the search for an arrival has not shown to be out of reach.
     * Those are at least the cells it can get to, so no cell it can get to is nearer than the cells found. Then the
     * best walk to one of the cells found is looked for. If there is one, it is the answer: the cells found that the
     * creature can get to are then the nearest of all it can get to, and the walk is the best to any of them. If
     * there is none, the nearest cell it can get to lies farther off than this way has looked, and only the walks to
     * every cell can say where.
     */
    private Optional<Approach> headed(Cell target, int reach, boolean unprovoked) {
        DirectWalk arriving = arriving(target, reach, unprovoked);
        if (arriving.found()) {
            return Optional.of(approach(arriving, true));
        }
        Grid grid = passage.grid();
        Box mine = Box.round(start, limit).within(Box.of(patch)).within(new Box(-1, -1, grid.width(), grid.height()));
        Box out = arriving.sought() ? Box.round(target, reach) : Box.NONE;
        for (Tier tier : Tier.values()) {
            Optional<Nearest> nearest = inWindows(tier, target, reach, mine, (ground, goals) -> {
                StraightTogo.Asked might = (x, y) -> mightGetTo(x, y, arriving, out);
                StraightTogo straight = StraightTogo.nearest(ground, goals, might, mine.edges(), target, reach);
                if (straight.found()) {
                    return new Nearest(ground, straight.cells(), straight.amount(), false);
                }
                DirectTogo found = DirectTogo.nearest(ground, goals, maybe(ground, mine, might), mine.edges());
                return new Nearest(ground, found.cells(), found.amount(), found.fenced());
            });
            if (nearest.isPresent() && nearest.get().cells.length > 0) {
                return nearer(nearest.get(), target, reach, unprovoked);
            }
        }
        return Optional.of(new Approach(Optional.empty(), start, 0, 0, false));
    }

    /** The best walk to one of the cells found nearest, found by heading for them; empty when no walk gets to any. */
    private Optional<Approach> nearer(Nearest nearest, Cell target, int reach, boolean unprovoked) {
        boolean[] ends = new boolean[patch.size()];
        for (int cell : nearest.cells) {
            ends[patch.index(nearest.ground.x(cell), nearest.ground.y(cell))] = true;
        }
        DirectWalk walk = new DirectWalk(patch, search.zones, search.start, limit);
        boolean found = walk.seek(ends, target, (long) reach + nearest.amount, unprovoked);
        search.weighed.addAndGet(walk.stepEvaluations());
        return found ? Optional.of(approach(walk, false)) : Optional.empty();
    }

    /**
     * Whether the cell at ({@code x}, {@code y}), a cell of the patch within the budget in steps, is one the creature
     * might get to: its own cell, or a cell it may stop on that the search for an arrival has not shown to be out of
     * reach. That search shows it of the cells of {@code out}, the cells no farther from the target than a goal cell,
     * that it kept no walk to ({@link DirectWalk#keptNone}).
     */
    private boolean mightGetTo(int x, int y, DirectWalk arriving, Box out) {
        int index = patch.index(x, y);
        return index == search.start
                || index >= 0 && patch.canStop(index) && !(out.holds(x, y) && arriving.keptNone(index));
    }

    /** For each index of {@code ground}, whether it is a cell of {@code mine} the creature might get to. */
    private static boolean[] maybe(Patch ground, Box mine, StraightTogo.Asked might) {
        boolean[] wanted = new boolean[ground.size()];
        for (int row = 0; row < mine.height(); row++) {
            for (int column = 0; column < mine.width(); column++) {
                int x = (int) mine.left() + column;
                int y = (int) mine.top() + row;
                int there = ground.index(x, y);
                if (there >= 0 && might.about(x, y)) {
                    wanted[there] = true;
                }
            }
        }
        return wanted;
    }

    /**
     * The search for the best walk to a goal cell the creature can end on, made by heading for the target. It is not
     * made at all when no goal cell in reach of the budget can be ended on.
     */
    private DirectWalk arriving(Cell target, int reach, boolean unprovoked) {
        Box near = Box.round(target, reach).within(Box.of(patch));
        boolean[] ends = new boolean[patch.size()];
        boolean any = false;
        for (int row = 0; row < near.height(); row++) {
            for (int column = 0; column < near.width(); column++) {
                int x = (int) near.left() + column;
                int y = (int) near.top() + row;
                int index = patch.index(x, y);
                if (isGoal(x, y, target, reach) && (index == search.start || patch.canStop(index))) {
                    ends[index] = true;
                    any = true;
                }
            }
        }
        DirectWalk walk = new DirectWalk(patch, search.zones, search.start, limit);
        if (any) {
            walk.seek(ends, target, reach, unprovoked);
            search.weighed.addAndGet(walk.stepEvaluations());
        }
        return walk;
    }

    private Approach approach(DirectWalk walk, boolean arrives) {
        int feet = walk.amount() * passage.grid().cellFt();
        int exits = Math.toIntExact(walk.exits());
        if (walk.end() == search.start) {
            return new Approach(Optional.empty(), start, feet, exits, arrives);
        }
        List<Cell> cells = new ArrayList<>();
        for (int step : walk.walk()) {
            cells.add(patch.cell(step));
        }
        return new Approach(Optional.of(new Route(cells)), patch.cell(walk.end()), feet, exits, arrives);
    }

    // ---- goal cells ----------------------------------------------------------------------------------

    /**
     * Whether a creature standing on {@code cell} could act on {@code target} from {@code rangeFt} away: any cell but
     * the target's own that is within range of it, a range of less than one cell counting as one. This is the one
     * definition of a goal cell, for {@link #arrive}, {@link #toward} and anything else that places a creature to act
     * on a target. It is about distance only: it does not ask whether the cell is ground, or free.
     */
    public static boolean isGoal(Grid grid, Cell cell, Cell target, int rangeFt) {
        return isGoal(cell.x(), cell.y(), target, goalReach(grid, rangeFt));
    }

    private static boolean isGoal(int x, int y, Cell target, int reach) {
        long dx = Math.abs((long) x - target.x());
        long dy = Math.abs((long) y - target.y());
        return (dx != 0 || dy != 0) && dx <= reach && dy <= reach;
    }

    /** How far a goal cell may be from the target, in cells. */
    private static int goalReach(Grid grid, int rangeFt) {
        return Math.max(rangeFt, grid.cellFt()) / grid.cellFt();
    }

    /** Whether the cell is one the creature can get to, by a walk that leaves no zone when {@code unprovoked}. */
    private boolean wants(int index, boolean unprovoked) {
        return walks().holds(index, limit) && (!unprovoked || walks().exits(index, limit) == 0);
    }

    /** Of the goal cells the creature can get to, the one whose walk it {@linkplain WalkTable#prefers prefers}; or -1. */
    private int bestGoal(Cell target, int reach, boolean unprovoked) {
        Box near = Box.round(target, reach).within(Box.of(patch));
        int best = -1;
        for (int row = 0; row < near.height(); row++) {
            for (int column = 0; column < near.width(); column++) {
                int x = (int) near.left() + column;
                int y = (int) near.top() + row;
                int index = patch.index(x, y);
                if (wants(index, unprovoked) && isGoal(x, y, target, reach) && prefers(index, best)) {
                    best = index;
                }
            }
        }
        return best;
    }

    private boolean prefers(int index, int best) {
        return best < 0 || walks().prefers(index, best, limit);
    }

    // ---- getting nearer ------------------------------------------------------------------------------

    /** The rules for the walk still to do, in the order they are tried. */
    private enum Tier {
        /** To a goal cell the creature may stop on, under the passage. */
        FREE_GOAL,
        /** To a goal cell that is ground, whoever stands on it, under the passage. */
        ANY_GOAL,
        /** To a goal cell that is ground, with nobody else on the map. */
        NOBODY_ELSE
    }

    /**
     * Of the cells the creature can get to, the one from which the walk still to do by {@code tier} is shortest; -1
     * when no such walk leads from any of them.
     */
    private int nearest(Tier tier, Cell target, int reach, boolean unprovoked) {
        Grid grid = passage.grid();
        Box mine = Box.of(patch).within(new Box(-1, -1, grid.width(), grid.height()));
        return inWindows(tier, target, reach, mine, (ground, goals) -> {
                    Togo.Found found = Togo.nearest(ground, goals, wanted(ground, unprovoked));
                    return new Nearest(ground, found.nearest(), 0, found.fenced());
                })
                .map(this::best)
                .orElse(-1);
    }

    /** What a search for the walk still to do found, in the window it was made in. */
    private static final class Nearest {

        private final Patch ground;

        /** The cells asked about from which the walk still to do is shortest, as indexes of {@code ground}. */
        private final int[] cells;

        /** The walk still to do from them, in cells, where the search says. */
        private final int amount;

        private final boolean fenced;

        Nearest(Patch ground, int[] cells, int amount, boolean fenced) {
            this.ground = ground;
            this.cells = cells;
            this.amount = amount;
            this.fenced = fenced;
        }
    }

    /**
     * Makes a search for the walk still to do by {@code tier} in a window: the cells of {@code mine} and the goal
     * cells with room round them. The window is widened, and the search made again, for as long as the search says
     * that a way round the outside of the window could be shorter than what it found. Empty when there is nothing to
     * search between: no goal cell on the grid, or none of the creature's cells.
     *
     * @param how the search, given the ground of the window and the goal cells on it
     */
    private Optional<Nearest> inWindows(Tier tier, Cell target, int reach, Box mine, BiFunction<Patch, int[], Nearest> how) {
        Grid grid = passage.grid();
        Box all = new Box(-1, -1, grid.width(), grid.height());
        Box goals = Box.round(target, reach).within(new Box(0, 0, grid.width() - 1L, grid.height() - 1L));
        if (goals.isEmpty() || mine.isEmpty()) {
            return Optional.empty();
        }
        Box both = mine.with(goals);
        long room = mine.gapTo(goals) + windowing.room();
        while (true) {
            Box window = both.grownBy(room).within(all);
            if (windowing.share() * window.area() >= all.area()) {
                window = all;
            }
            Patch ground = grounds.of(tier == Tier.NOBODY_ELSE, window);
            if (tier == Tier.ANY_GOAL) {
                ground = ground.copy();
            }
            Nearest found = how.apply(ground, goals(tier, ground, target, reach));
            if (!found.fenced || window.equals(all)) {
                return Optional.of(found);
            }
            room = windowing.next(room);
        }
    }

    /**
     * The goal cells of {@code ground} a walk may end on. For a goal cell whoever stands on it, a cell an opponent
     * blocks is opened in {@code ground} at what its terrain costs, so that the walk's last step can be onto it.
     */
    private int[] goals(Tier tier, Patch ground, Cell target, int reach) {
        Grid grid = passage.grid();
        Box near = Box.round(target, reach).within(Box.of(ground));
        int[] goals = new int[(int) near.area()];
        int count = 0;
        for (int row = 0; row < near.height(); row++) {
            for (int column = 0; column < near.width(); column++) {
                int x = (int) near.left() + column;
                int y = (int) near.top() + row;
                int index = ground.index(x, y);
                if (isGoal(x, y, target, reach) && ends(tier, ground, index, grid.at(x, y))) {
                    goals[count++] = index;
                }
            }
        }
        return Arrays.copyOf(goals, count);
    }

    /** Whether a walk by {@code tier} may end on a goal cell; opens the cell when an opponent blocks it and it may. */
    private static boolean ends(Tier tier, Patch ground, int index, TerrainCell terrain) {
        if (tier != Tier.ANY_GOAL) {
            return ground.canStop(index);
        }
        if (!terrain.wall() && ground.cost(index) == 0) {
            ground.open(index, terrain.difficult());
        }
        return !terrain.wall();
    }

    /** For each index of {@code ground}, whether it is a cell the creature can get to, as {@link #wants} has it. */
    private boolean[] wanted(Patch ground, boolean unprovoked) {
        boolean[] wanted = new boolean[ground.size()];
        for (int row = 0; row < patch.height(); row++) {
            for (int column = 0; column < patch.width(); column++) {
                int index = patch.at(column, row);
                int there = ground.index(patch.x(index), patch.y(index));
                if (there >= 0 && wants(index, unprovoked)) {
                    wanted[there] = true;
                }
            }
        }
        return wanted;
    }

    /** Of the cells a search found nearest, the one whose walk the creature prefers; or -1. */
    private int best(Nearest found) {
        int best = -1;
        for (int cell : found.cells) {
            int index = patch.index(found.ground.x(cell), found.ground.y(cell));
            if (prefers(index, best)) {
                best = index;
            }
        }
        return best;
    }

    /** A rectangle of cells, from its first column and row to its last; empty when a last comes before a first. */
    private record Box(long left, long top, long right, long bottom) {

        /** A rectangle with no cell. */
        static final Box NONE = new Box(0, 0, -1, -1);

        static Box of(Patch patch) {
            return new Box(patch.left(), patch.top(), patch.right(), patch.bottom());
        }

        /** The cells within {@code reach} cells of {@code center}. */
        static Box round(Cell center, int reach) {
            return new Box((long) center.x() - reach, (long) center.y() - reach, (long) center.x() + reach, (long) center.y() + reach);
        }

        boolean isEmpty() {
            return right < left || bottom < top;
        }

        boolean holds(long x, long y) {
            return x >= left && x <= right && y >= top && y <= bottom;
        }

        int width() {
            return (int) Math.max(0, right - left + 1);
        }

        int height() {
            return (int) Math.max(0, bottom - top + 1);
        }

        long area() {
            return (long) width() * height();
        }

        /** The cells of this rectangle that are also cells of {@code other}. */
        Box within(Box other) {
            return new Box(
                    Math.max(left, other.left), Math.max(top, other.top), Math.min(right, other.right), Math.min(bottom, other.bottom));
        }

        /** The smallest rectangle that holds this one and {@code other}. */
        Box with(Box other) {
            return new Box(
                    Math.min(left, other.left), Math.min(top, other.top), Math.max(right, other.right), Math.max(bottom, other.bottom));
        }

        /** The first column, the first row, the last column and the last row. */
        long[] edges() {
            return new long[] {left, top, right, bottom};
        }

        Box grownBy(long cells) {
            return new Box(left - cells, top - cells, right + cells, bottom + cells);
        }

        /** How many steps at least lie between a cell of this rectangle and a cell of {@code other}; 0 when they meet. */
        long gapTo(Box other) {
            long across = Math.max(other.left - right, left - other.right);
            long down = Math.max(other.top - bottom, top - other.bottom);
            return Math.max(0, Math.max(across, down));
        }
    }

    /**
     * The view of the ground in the window last searched, with the other creatures and without them, kept so that the
     * next search of the same window does not build it again. A view is never changed once it is kept.
     */
    private static final class Grounds {

        private final Passage passage;
        private final AtomicReference<Patch> withOthers = new AtomicReference<>();
        private final AtomicReference<Patch> alone = new AtomicReference<>();
        private final AtomicLong cells = new AtomicLong();

        Grounds(Passage passage) {
            this.passage = passage;
        }

        long cells() {
            return cells.get();
        }

        Patch of(boolean nobodyElse, Box window) {
            AtomicReference<Patch> keeper = nobodyElse ? alone : withOthers;
            Patch kept = keeper.get();
            int left = (int) window.left();
            int top = (int) window.top();
            if (kept != null && kept.spans(left, top, window.width(), window.height())) {
                return kept;
            }
            Passage way = nobodyElse ? passage.terrainOnly() : passage;
            Patch built = way.patch(left, top, window.width(), window.height());
            built.fence(passage.grid());
            cells.addAndGet(window.area());
            keeper.set(built);
            return built;
        }
    }

    // ---- answers -------------------------------------------------------------------------------------

    private Approach approach(int index, boolean arrives) {
        Cell destination = index == walks().start() ? start : patch.cell(index);
        int feet = walks().amount(index, limit) * passage.grid().cellFt();
        return new Approach(route(index), destination, feet, Math.toIntExact(walks().exits(index, limit)), arrives);
    }

    private Optional<Route> route(int index) {
        if (index == walks().start()) {
            return Optional.empty();
        }
        List<Cell> cells = new ArrayList<>();
        for (int step : walks().walk(index, limit)) {
            cells.add(patch.cell(step));
        }
        return Optional.of(new Route(cells));
    }
}
