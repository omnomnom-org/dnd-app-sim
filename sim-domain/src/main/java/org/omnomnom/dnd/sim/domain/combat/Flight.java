package org.omnomnom.dnd.sim.domain.combat;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.stream.Stream;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.grid.Grid;
import org.omnomnom.dnd.sim.domain.grid.Passage;
import org.omnomnom.dnd.sim.domain.grid.Route;
import org.omnomnom.dnd.sim.domain.grid.Zone;

/**
 * Where a creature runs that runs from others: to the cell it can walk to that is farthest from the nearest of them, of equal
 * cells to the one whose walk provokes the fewest attacks, then to the one it is at soonest, then by the fewest diagonal steps,
 * then to the first in reading order.
 * No step of the walk brings it nearer to anything it is Frightened of, for it would not be taken ({@link MovementResolver#move});
 * so the way past the dragon to the far end of a hall is no way. The planner's walks do not know that rule, which is why this one
 * searches for itself.
 */
final class Flight {

    private static final int NO_WALK = Integer.MAX_VALUE;
    /** What a walk costs beside its movement: a reach that it leaves weighs more than all the diagonal steps there can be. */
    private static final int EXIT = 1 << 16;
    private static final int DIAGONAL = 1;

    private final Grid grid;
    private final Cell start;
    private final Passage passage;
    /** The reaches that it may leave on the way: worked out for the walk alone. */
    private final Supplier<List<Zone.Cover>> reaches;
    private final List<Cell> feared;
    private final List<Cell> from;

    /** @param from whom it runs from, and fears or is about to; it may fear others too */
    Flight(FightContext ctx, Combatant runner, List<Combatant> from) {
        this.grid = ctx.grid();
        this.start = runner.position();
        this.passage = MovementRules.passageFor(ctx, runner);
        this.reaches = () -> MovementRules.threatsTo(ctx, runner).stream().map(threat -> threat.zone().cover(grid)).toList();
        this.feared = Stream.concat(MovementRules.fearedBy(ctx, runner).stream(), from.stream()).distinct().map(Combatant::position).toList();
        this.from = from.stream().map(Combatant::position).toList();
    }

    /** The walk to that cell; empty when no cell within the budget is farther off than the one it stands on. */
    Optional<Route> farthest(int budgetFt) {
        int steps = budgetFt / grid.cellFt();
        // The least that a walk to a cell which spends so much costs beside that, and the cell before it on that walk; one table
        // for each amount spent, since a longer walk may leave fewer reaches.
        int[][] costs = new int[steps + 1][grid.width() * grid.height()];
        int[][] before = new int[steps + 1][grid.width() * grid.height()];
        for (int[] spent : costs) {
            Arrays.fill(spent, NO_WALK);
        }
        costs[0][index(start)] = 0;
        // The fewest reaches that a walk to a cell which spends less leaves. A walk that spends more and leaves as many is worse in
        // whatever it goes on to, so nobody follows it: the creature would else be led through every dawdle there is.
        int[] fewestExits = new int[grid.width() * grid.height()];
        Arrays.fill(fewestExits, NO_WALK);
        List<Zone.Cover> covers = reaches.get();
        End best = null;
        for (int spent = 0; spent <= steps; spent++) {
            for (int at = 0; at < costs[spent].length; at++) {
                if (costs[spent][at] != NO_WALK && costs[spent][at] / EXIT < fewestExits[at]) {
                    fewestExits[at] = costs[spent][at] / EXIT;
                    best = better(best, new End(at, spent, offFt(cell(at)), costs[spent][at]));
                    Cell here = cell(at);
                    int soFar = spent;
                    forEachStep(here, to -> step(here, to, soFar, covers, costs, before));
                }
            }
        }
        return best == null ? Optional.empty() : Optional.of(walk(best.at(), best.spent(), before));
    }

    /**
     * Whether {@link #farthest} would find a walk. It asks for no attack and no way back, and is over at the first cell that is
     * farther off than the one the creature stands on, which mostly is the next.
     */
    boolean leadsAnywhere(int budgetFt) {
        int hereFt = offFt(start);
        int[] spentFt = new int[grid.width() * grid.height()];
        Arrays.fill(spentFt, NO_WALK);
        spentFt[index(start)] = 0;
        Deque<Cell> next = new ArrayDeque<>(List.of(start));
        while (!next.isEmpty()) {
            Cell at = next.remove();
            if (offFt(at) > hereFt && passage.canStop(at)) {
                return true;
            }
            forEachStep(at, to -> {
                int thenFt = spentFt[index(at)] + passage.costFt(to);
                if (thenFt <= budgetFt && thenFt < spentFt[index(to)]) {
                    spentFt[index(to)] = thenFt;
                    next.add(to);
                }
            });
        }
        return false;
    }

    /** Where a walk can end, how far off that is, and what it cost beside its movement. */
    private record End(int at, int spent, int offFt, int cost) {}

    /** Of the best so far (null: to stay) and the next, which spends as much or more, the one to take. */
    private End better(End best, End next) {
        boolean farther = next.offFt() > (best == null ? offFt(start) : best.offFt());
        boolean asFar = best != null && next.offFt() == best.offFt();
        boolean safer = asFar && next.cost() / EXIT < best.cost() / EXIT;
        boolean straighter = asFar && next.spent() == best.spent() && next.cost() < best.cost();
        return (farther || safer || straighter) && passage.canStop(cell(next.at())) ? next : best;
    }

    /** Every step that a walk can take from {@code at}. */
    private void forEachStep(Cell at, Consumer<Cell> step) {
        for (int dy = -1; dy <= 1; dy++) {
            for (int dx = -1; dx <= 1; dx++) {
                Cell to = new Cell(at.x() + dx, at.y() + dy);
                if (!to.equals(at) && !comesNearer(at, to) && passage.canEnter(to)) {
                    step.accept(to);
                }
            }
        }
    }

    /** The walk to {@code at} goes on to {@code to}: noted unless it spends too much or another that spends as much is as good. */
    private void step(Cell at, Cell to, int spent, List<Zone.Cover> covers, int[][] costs, int[][] before) {
        int then = spent + passage.costFt(to) / grid.cellFt();
        int left = 0;
        for (Zone.Cover reach : covers) {
            left += reach.covers(at) && !reach.covers(to) ? 1 : 0;
        }
        boolean diagonal = at.x() != to.x() && at.y() != to.y();
        int cost = costs[spent][index(at)] + left * EXIT + (diagonal ? DIAGONAL : 0);
        if (then < costs.length && cost < costs[then][index(to)]) {
            costs[then][index(to)] = cost;
            before[then][index(to)] = index(at);
        }
    }

    private boolean comesNearer(Cell at, Cell to) {
        for (Cell f : feared) {
            if (grid.distanceFt(to, f) < grid.distanceFt(at, f)) {
                return true;
            }
        }
        return false;
    }

    private int offFt(Cell c) {
        return from.stream().mapToInt(f -> grid.distanceFt(c, f)).min().orElseThrow();
    }

    private Route walk(int end, int spentInAll, int[][] before) {
        List<Cell> backwards = new ArrayList<>();
        int at = end;
        int spent = spentInAll;
        while (spent > 0) {
            backwards.add(cell(at));
            int previous = before[spent][at];
            spent -= passage.costFt(cell(at)) / grid.cellFt();
            at = previous;
        }
        backwards.add(start);
        return new Route(backwards.reversed());
    }

    private int index(Cell c) {
        return c.y() * grid.width() + c.x();
    }

    private Cell cell(int index) {
        return new Cell(index % grid.width(), index / grid.width());
    }
}
