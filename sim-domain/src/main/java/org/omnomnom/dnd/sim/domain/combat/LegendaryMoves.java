package org.omnomnom.dnd.sim.domain.combat;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.omnomnom.dnd.sim.domain.core.Picks;
import org.omnomnom.dnd.sim.domain.grid.Approach;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.grid.Grid;
import org.omnomnom.dnd.sim.domain.grid.GridMath;
import org.omnomnom.dnd.sim.domain.grid.Passage;
import org.omnomnom.dnd.sim.domain.grid.Reachable;
import org.omnomnom.dnd.sim.domain.grid.Route;
import org.omnomnom.dnd.sim.domain.grid.Zone;

/**
 * Where a boss could move with one legendary action to bring an attack to bear, as things stand at the moment it
 * decides: one of these serves one decision and is then thrown away. The walks are searched for once for each budget
 * asked about, however many options and weapons ask.
 */
final class LegendaryMoves {

    private final FightContext ctx;
    private final Combatant boss;
    /** What the boss may do on each cell; worked out the first time a move is asked about, and not before. */
    private Passage passage;
    /** The walks within a budget, by the budget in feet. Only ever asked by key. */
    private final Map<Integer, Reachable> walks = new HashMap<>();

    LegendaryMoves(FightContext ctx, Combatant boss) {
        this.ctx = ctx;
        this.boss = boss;
    }

    private Passage passage() {
        if (passage == null) {
            passage = MovementRules.passageFor(ctx, boss);
        }
        return passage;
    }

    /**
     * The walk of at most {@code budgetFt} that brings the boss within {@code rangeFt} of {@code target}: to the
     * nearest free cell from which it can attack, by the way that leaves the fewest reaches. Empty when no walk within
     * the budget ends on such a cell.
     */
    Optional<Route> walkTo(Cell target, int rangeFt, int budgetFt) {
        if (budgetFt < ctx.grid().cellFt()) {
            return Optional.empty();
        }
        return walks.computeIfAbsent(budgetFt, this::search).arrive(target, rangeFt).flatMap(Approach::route);
    }

    private Reachable search(int budgetFt) {
        List<Zone> zones = new ArrayList<>();
        for (Threat threat : MovementRules.threatsTo(ctx, boss)) {
            zones.add(threat.zone());
        }
        return Reachable.from(passage(), boss.position(), budgetFt, zones);
    }

    /**
     * The cell to teleport to, at most {@code jumpFt} away, to be within {@code rangeFt} of {@code target}: of the
     * cells a creature can stand on that nobody occupies, the nearest to the boss, then the one with the lower y,
     * then the lower x. Empty when there is none.
     */
    Optional<Cell> teleportTo(Cell target, int rangeFt, int jumpFt) {
        Grid grid = ctx.grid();
        Cell from = boss.position();
        List<Cell> landings = new ArrayList<>();
        // listed row by row, so the first of the nearest is the one with the lower y, then the lower x
        for (Cell cell : GridMath.cellsWithin(from, jumpFt, grid.cellFt())) {
            if (!cell.equals(from) && Reachable.isGoal(grid, cell, target, rangeFt) && passage().canStop(cell)) {
                landings.add(cell);
            }
        }
        return Picks.firstMin(landings, cell -> grid.distanceFt(from, cell));
    }
}
