package org.omnomnom.dnd.sim.domain.grid;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;

/**
 * What {@link Reachable} must answer, worked out the slow way from the public queries of {@link Passage} and
 * {@link Zone} alone: nothing here shares code with the search under test.
 *
 * <p>The table of walks is built in one of two ways. {@link #byEnumeration} walks every walk within the budget, one
 * step after another, and so follows from nothing but the definition of a walk; it is only possible for a handful of
 * steps. {@link #byDefinition} computes the same table from the rule that a walk to a cell is a walk to a neighbour
 * plus one step, and reaches grids and budgets that enumeration cannot. The tests check the two against each other
 * where both can run.
 */
final class WalkOracle {

    /** The neighbours of a cell as offsets from it, in the order the contract breaks ties. */
    static final List<Cell> ORDER = List.of(
            Cell.of(0, -1), Cell.of(-1, 0), Cell.of(1, 0), Cell.of(0, 1),
            Cell.of(-1, -1), Cell.of(1, -1), Cell.of(-1, 1), Cell.of(1, 1));

    /** What a walk is judged by, in this order. */
    record Key(int exits, int feet, int diagonals) implements Comparable<Key> {

        private static final Comparator<Key> ORDERING =
                Comparator.comparingInt(Key::exits).thenComparingInt(Key::feet).thenComparingInt(Key::diagonals);

        @Override
        public int compareTo(Key other) {
            return ORDERING.compare(this, other);
        }
    }

    /** The least a walk of one length to one cell can do: zones left, then diagonal steps. */
    record Least(int exits, int diagonals) implements Comparable<Least> {

        private static final Comparator<Least> ORDERING =
                Comparator.comparingInt(Least::exits).thenComparingInt(Least::diagonals);

        @Override
        public int compareTo(Least other) {
            return ORDERING.compare(this, other);
        }

        Least plus(Least step) {
            return new Least(exits + step.exits, diagonals + step.diagonals);
        }
    }

    /** What {@link Reachable#toward} must answer, and whether {@link Reachable#arrive} must answer at all. */
    record Expected(Cell destination, boolean arrives, boolean goalHeld) {}

    private final Passage passage;
    private final Cell start;
    private final int budgetFt;
    private final List<Zone> zones;
    private final int cellFt;

    /** For each zone, the cells it covers, each asked of {@link Zone#covers} once: the walks ask millions of times. */
    private final List<Set<Cell>> covered = new ArrayList<>();

    /** For each cell a walk ends on, by the feet the walk spends, the least such a walk can do. */
    private final Map<Cell, TreeMap<Integer, Least>> table = new HashMap<>();

    /** With enumeration only: for each cell and feet, the directions of the walk that is least, last step first. */
    private final Map<Cell, Map<Integer, int[]>> lowestWalk = new HashMap<>();

    private WalkOracle(Passage passage, Cell start, int budgetFt, List<Zone> zones) {
        this.passage = passage;
        this.start = start;
        this.budgetFt = budgetFt;
        this.zones = zones;
        this.cellFt = passage.grid().cellFt();
        for (Zone zone : zones) {
            Set<Cell> cells = new HashSet<>();
            domain().stream().filter(cell -> zone.covers(cell, passage.grid())).forEach(cells::add);
            covered.add(cells);
        }
    }

    /** Brute force: every walk from {@code start} that spends no more than the budget, each walked to its end. */
    static WalkOracle byEnumeration(Passage passage, Cell start, int budgetFt, List<Zone> zones) {
        WalkOracle oracle = new WalkOracle(passage, start, budgetFt, zones);
        oracle.enumerate(start, 0, new Least(0, 0), new int[Math.max(0, budgetFt) + 1], 0);
        return oracle;
    }

    /** The contract's rule, cell by cell: the least to a cell is the least to a neighbour plus the step from it. */
    static WalkOracle byDefinition(Passage passage, Cell start, int budgetFt, List<Zone> zones) {
        WalkOracle oracle = new WalkOracle(passage, start, budgetFt, zones);
        if (budgetFt >= 0) {
            oracle.table.computeIfAbsent(start, c -> new TreeMap<>()).put(0, new Least(0, 0));
        }
        for (int feet = oracle.cellFt; feet <= budgetFt; feet += oracle.cellFt) {
            for (Cell cell : oracle.domain()) {
                oracle.derive(cell, feet);
            }
        }
        return oracle;
    }

    // ---- building the table --------------------------------------------------------------------------

    private void enumerate(Cell at, int feet, Least soFar, int[] directions, int steps) {
        if (feet > budgetFt) {
            return;
        }
        record(at, feet, soFar, directions, steps);
        for (int d = 0; d < ORDER.size(); d++) {
            Cell to = Cell.of(at.x() + ORDER.get(d).x(), at.y() + ORDER.get(d).y());
            if (passage.canEnter(to)) {
                // the direction is kept as the contract names it: as an offset from the cell stepped onto
                directions[steps] = ORDER.indexOf(Cell.of(-ORDER.get(d).x(), -ORDER.get(d).y()));
                enumerate(to, feet + passage.costFt(to), soFar.plus(step(at, to)), directions, steps + 1);
            }
        }
    }

    private void record(Cell at, int feet, Least soFar, int[] directions, int steps) {
        TreeMap<Integer, Least> byFeet = table.computeIfAbsent(at, c -> new TreeMap<>());
        Map<Integer, int[]> walks = lowestWalk.computeIfAbsent(at, c -> new HashMap<>());
        int[] backwards = new int[steps];
        for (int i = 0; i < steps; i++) {
            backwards[i] = directions[steps - 1 - i];
        }
        Least known = byFeet.get(feet);
        int order = known == null ? -1 : soFar.compareTo(known);
        if (order < 0 || (order == 0 && Arrays.compare(backwards, walks.get(feet)) < 0)) {
            byFeet.put(feet, soFar);
            walks.put(feet, backwards);
        }
    }

    private void derive(Cell cell, int feet) {
        if (!passage.canEnter(cell)) {
            return;
        }
        Least least = null;
        for (Cell offset : ORDER) {
            Cell from = Cell.of(cell.x() + offset.x(), cell.y() + offset.y());
            Least earlier = least(from, feet - passage.costFt(cell));
            if (earlier != null && (least == null || earlier.plus(step(from, cell)).compareTo(least) < 0)) {
                least = earlier.plus(step(from, cell));
            }
        }
        if (least != null) {
            table.computeIfAbsent(cell, c -> new TreeMap<>()).put(feet, least);
        }
    }

    /** What one step adds: the zones it leaves, and whether it is diagonal. */
    private Least step(Cell from, Cell to) {
        int exits = 0;
        for (Set<Cell> cells : covered) {
            if (cells.contains(from) && !cells.contains(to)) {
                exits++;
            }
        }
        return new Least(exits, from.x() != to.x() && from.y() != to.y() ? 1 : 0);
    }

    private Least least(Cell cell, int feet) {
        TreeMap<Integer, Least> byFeet = table.get(cell);
        return byFeet == null ? null : byFeet.get(feet);
    }

    /** Every cell of the grid and one cell beyond each edge, and the start wherever it is. */
    List<Cell> domain() {
        Grid grid = passage.grid();
        List<Cell> cells = new ArrayList<>();
        for (int y = -1; y <= grid.height(); y++) {
            for (int x = -1; x <= grid.width(); x++) {
                cells.add(Cell.of(x, y));
            }
        }
        if (!cells.contains(start)) {
            cells.add(start);
        }
        return cells;
    }

    // ---- what the contract says of the walks ---------------------------------------------------------

    Grid grid() {
        return passage.grid();
    }

    /** The table itself, for checking one way of building it against the other. */
    Map<Cell, TreeMap<Integer, Least>> table() {
        return table;
    }

    /** The cells the creature can end on: its own, and every cell it may stop on that a walk gets to. */
    Set<Cell> held() {
        Set<Cell> held = new HashSet<>();
        held.add(start);
        table.keySet().stream().filter(passage::canStop).forEach(held::add);
        return held;
    }

    /** The key of the best walk to a held cell. */
    Key best(Cell cell) {
        if (cell.equals(start)) {
            return new Key(0, 0, 0);
        }
        return table.get(cell).entrySet().stream()
                .map(e -> new Key(e.getValue().exits(), e.getKey(), e.getValue().diagonals()))
                .min(Comparator.naturalOrder())
                .orElseThrow();
    }

    /** The one best walk the contract singles out, as cells from the start to {@code cell}. */
    List<Cell> canonical(Cell cell) {
        List<Cell> backwards = new ArrayList<>();
        Cell at = cell;
        int feet = best(cell).feet();
        while (!(at.equals(start) && feet == 0)) {
            backwards.add(at);
            int earlier = feet - passage.costFt(at);
            at = firstNeighbour(at, feet, earlier);
            feet = earlier;
        }
        backwards.add(start);
        return backwards.reversed();
    }

    private Cell firstNeighbour(Cell cell, int feet, int earlier) {
        for (Cell offset : ORDER) {
            Cell from = Cell.of(cell.x() + offset.x(), cell.y() + offset.y());
            Least before = least(from, earlier);
            if (before != null && before.plus(step(from, cell)).equals(least(cell, feet))) {
                return from;
            }
        }
        throw new IllegalStateException("no walk to " + cell + " in " + feet + " ft");
    }

    /**
     * With enumeration only: the walk to a held cell that is as good as any and whose directions, read from the last
     * step back, come first. It must be the same walk as {@link #canonical}.
     */
    List<Cell> lowestWalk(Cell cell) {
        List<Cell> backwards = new ArrayList<>();
        Cell at = cell;
        backwards.add(at);
        for (int d : lowestWalk.get(cell).get(best(cell).feet())) {
            at = Cell.of(at.x() + ORDER.get(d).x(), at.y() + ORDER.get(d).y());
            backwards.add(at);
        }
        return backwards.reversed();
    }

    /** Whether a creature on {@code cell} could act on the target: any cell but the target's own within range. */
    boolean isGoal(Cell cell, Cell target, int rangeFt) {
        return !cell.equals(target) && passage.grid().distanceFt(cell, target) <= Math.max(rangeFt, cellFt);
    }

    /** Which goal cells a walk still to do may end on. */
    enum Ending {
        /** A goal cell the passage lets the creature stop on, or the creature's own cell. */
        FREE,
        /** Any goal cell that is ground, whoever stands on it. */
        ANY
    }

    /**
     * The feet still to walk under {@code way} from each cell to the nearest goal cell the walk may end on, found by
     * improving every cell from its neighbours until nothing changes. Every cell stepped onto must be one that
     * {@code way} lets the creature enter, but for the goal cell the walk ends on when any will do. A cell with no
     * such walk is absent.
     */
    Map<Cell, Integer> togo(Passage way, Cell target, int rangeFt, Ending ending) {
        Set<Cell> ends = new HashSet<>();
        for (Cell cell : domain()) {
            boolean free = way.canStop(cell) || cell.equals(start);
            if (isGoal(cell, target, rangeFt) && (ending == Ending.FREE ? free : passage.grid().isPassable(cell))) {
                ends.add(cell);
            }
        }
        Map<Cell, Integer> togo = new HashMap<>();
        ends.forEach(cell -> togo.put(cell, 0));
        boolean changed = true;
        while (changed) {
            changed = false;
            for (Cell cell : domain()) {
                changed |= improve(way, ends, togo, cell);
            }
        }
        return togo;
    }

    private static boolean improve(Passage way, Set<Cell> ends, Map<Cell, Integer> togo, Cell cell) {
        boolean improved = false;
        for (Cell offset : ORDER) {
            Cell next = Cell.of(cell.x() + offset.x(), cell.y() + offset.y());
            Integer beyond = togo.get(next);
            if (beyond != null && (way.canEnter(next) || ends.contains(next))) {
                int feet = beyond + way.costFt(next);
                if (feet < togo.getOrDefault(cell, Integer.MAX_VALUE)) {
                    togo.put(cell, feet);
                    improved = true;
                }
            }
        }
        return improved;
    }

    /**
     * Where the contract sends the creature for a target and a range: among all the cells it can get to, or, when
     * {@code unprovoked}, among those it can get to by a walk that leaves no zone.
     */
    Expected toward(Cell target, int rangeFt, boolean unprovoked) {
        Set<Cell> held = new HashSet<>(held());
        if (unprovoked) {
            held.removeIf(cell -> best(cell).exits() != 0);
        }
        boolean goalHeld = held.stream().anyMatch(c -> isGoal(c, target, rangeFt));
        Map<Cell, Integer> toAFreeGoal = togo(passage, target, rangeFt, Ending.FREE);
        Optional<Cell> nearest = least(held, toAFreeGoal);
        if (nearest.isPresent()) {
            return new Expected(nearest.get(), toAFreeGoal.get(nearest.get()) == 0, goalHeld);
        }
        Cell closedUp = least(held, togo(passage, target, rangeFt, Ending.ANY))
                .or(() -> least(held, togo(passage.terrainOnly(), target, rangeFt, Ending.ANY)))
                .orElse(start);
        return new Expected(closedUp, false, goalHeld);
    }

    /** The held cell that comes first by feet still to walk, then its best walk, then y, then x. */
    private Optional<Cell> least(Set<Cell> held, Map<Cell, Integer> togo) {
        return held.stream()
                .filter(togo::containsKey)
                .min(Comparator.<Cell>comparingInt(togo::get)
                        .thenComparing(this::best)
                        .thenComparingInt(Cell::y)
                        .thenComparingInt(Cell::x));
    }

    /** The key of a walk given as cells, counted step by step: what the tests hold a route to. */
    Key keyOf(List<Cell> walk) {
        Least total = new Least(0, 0);
        int feet = 0;
        for (int i = 1; i < walk.size(); i++) {
            total = total.plus(step(walk.get(i - 1), walk.get(i)));
            feet += passage.costFt(walk.get(i));
        }
        return new Key(total.exits(), feet, total.diagonals());
    }
}
