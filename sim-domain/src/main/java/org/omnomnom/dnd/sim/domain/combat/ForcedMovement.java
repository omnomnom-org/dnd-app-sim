package org.omnomnom.dnd.sim.domain.combat;

import java.util.ArrayList;
import java.util.List;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.grid.GridMath;

/**
 * Pushes and pulls. A creature that is moved against its will does not walk: nobody strikes at it on the way, neither its Speed
 * nor its fear holds it back, and it spends no movement.
 */
final class ForcedMovement {

    private final FightContext ctx;
    private final Effects effects;

    ForcedMovement(FightContext ctx, Effects effects) {
        this.ctx = ctx;
        this.effects = effects;
    }

    /**
     * {@code by} moves {@code moved} cell by cell along the straight line through the two ({@link #onTheLine}), as far as the
     * move goes. It stops before a wall, the edge of the grid and a cell that another creature occupies that is not dead,
     * friend or foe, and whatever state it is in: the cells of a walker's allies and of an Incapacitated enemy let a walker
     * pass, but this goes nowhere that the creature could not also stay. A pull ends beside {@code by}. A grip that is then
     * too long breaks.
     */
    void move(Combatant moved, Combatant by, ForcedMove move) {
        Cell source = by.position();
        Cell start = moved.position();
        int away = move.way() == ForcedMove.Way.AWAY ? 1 : -1;
        int distance = GridMath.stepDistance(source, start);
        int farthest = distance == 0 ? 0 : move.ft() / ctx.grid().cellFt(); // on one cell the two make no line
        List<Cell> path = new ArrayList<>(List.of(start));
        while (path.size() <= farthest && distance + away * path.size() > 0) {
            Cell next = onTheLine(source, start, distance + away * path.size());
            if (!isFree(next)) {
                break;
            }
            path.add(next);
        }
        if (path.size() > 1) {
            moved.setPosition(path.getLast());
            ctx.log(new CombatEvent.Move(moved.id(), path.getFirst(), path.getLast(), 0, path));
            effects.breakHolds();
        }
    }

    /**
     * The cell {@code steps} steps from {@code origin} on the straight line from there through {@code through}: along the longer
     * side of the line it lies just as many cells away, along the shorter one the nearest whole number of them, and of two
     * as near the one farther from the origin. So the line is the same whichever way it is turned or mirrored, it leads through
     * {@code through} itself, and each of its cells is one that a 5-foot-wide line aimed there covers.
     */
    static Cell onTheLine(Cell origin, Cell through, int steps) {
        int length = GridMath.stepDistance(origin, through);
        return new Cell(
                origin.x() + rounded((through.x() - origin.x()) * steps, length),
                origin.y() + rounded((through.y() - origin.y()) * steps, length));
    }

    /** {@code dividend / divisor} to the nearest whole number, a half away from zero. */
    private static int rounded(int dividend, int divisor) {
        return Integer.signum(dividend) * ((2 * Math.abs(dividend) + divisor) / (2 * divisor));
    }

    private boolean isFree(Cell cell) {
        if (!ctx.grid().isPassable(cell)) {
            return false;
        }
        boolean[] taken = {false};
        ctx.roster().forEach(other -> taken[0] |= !other.dead() && other.position().equals(cell));
        return !taken[0];
    }
}
