package org.omnomnom.dnd.sim.testsupport;

import java.util.ArrayList;
import java.util.List;
import org.omnomnom.dnd.sim.domain.combat.MoveOutcome;
import org.omnomnom.dnd.sim.domain.combat.Threat;
import org.omnomnom.dnd.sim.domain.combat.TurnApi;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.grid.Reachable;
import org.omnomnom.dnd.sim.domain.grid.Zone;

/**
 * Moves for test policies that say where to go and leave the way to the planner: the walk within the movement left
 * that leaves the fewest reaches, then is shortest, as the tactical policy itself plans.
 */
public final class Walks {

    private Walks() {}

    /** Walks to {@code dest}; {@link MoveOutcome#REFUSED} when no walk within the movement left can end there. */
    public static MoveOutcome to(TurnApi api, Cell dest) {
        return reachable(api).routeTo(dest).map(api::move).orElse(MoveOutcome.REFUSED);
    }

    /**
     * Walks toward {@code target} until within {@code rangeFt} of it, as far as the movement left allows; {@link
     * MoveOutcome#REFUSED} when no walk gets the creature nearer, or it is in range already.
     */
    public static MoveOutcome toward(TurnApi api, Cell target, int rangeFt) {
        if (Reachable.isGoal(api.grid(), api.self().position(), target, rangeFt)) {
            return MoveOutcome.REFUSED;
        }
        return reachable(api).toward(target, rangeFt).route().map(api::move).orElse(MoveOutcome.REFUSED);
    }

    /**
     * The cells of the straight walk from {@code from} to {@code to}, both included, its diagonal steps first: the
     * walk the planner takes over open ground with nobody about.
     */
    public static List<Cell> line(Cell from, Cell to) {
        List<Cell> cells = new ArrayList<>();
        cells.add(from);
        int x = from.x();
        int y = from.y();
        while (x != to.x() || y != to.y()) {
            x += Integer.signum(to.x() - x);
            y += Integer.signum(to.y() - y);
            cells.add(new Cell(x, y));
        }
        return cells;
    }

    /** A {@link CombatEvent.Move} along {@link #line}: what a creature logs that walks straight there unhindered. */
    public static CombatEvent.Move straight(String id, Cell from, Cell to, int costFt) {
        return new CombatEvent.Move(id, from, to, costFt, line(from, to));
    }

    private static Reachable reachable(TurnApi api) {
        List<Zone> zones = api.threats().stream().map(Threat::zone).toList();
        return Reachable.from(api.passage(), api.self().position(), api.resources().movementFt(), zones);
    }
}
