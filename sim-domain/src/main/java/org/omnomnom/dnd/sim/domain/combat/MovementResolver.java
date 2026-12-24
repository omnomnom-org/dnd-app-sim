package org.omnomnom.dnd.sim.domain.combat;

import java.util.ArrayList;
import java.util.List;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.grid.Grid;
import org.omnomnom.dnd.sim.domain.grid.Passage;
import org.omnomnom.dnd.sim.domain.grid.Route;
import org.omnomnom.dnd.sim.domain.grid.Zone;

/**
 * Movement: a walk along a route, one cell at a time, with the opportunity attacks it provokes on the way, and the
 * teleport. No move ever ends on a cell another creature occupies. What a mover may pass through and who strikes at
 * it are {@link MovementRules}' to say.
 */
final class MovementResolver {

    private final FightContext ctx;
    private final WeaponAttackResolver weapons;

    MovementResolver(FightContext ctx, WeaponAttackResolver weapons) {
        this.ctx = ctx;
        this.weapons = weapons;
    }

    /**
     * Walks {@code self} along {@code route}, spending {@code resources}' movement cell by cell. The walk is refused,
     * with nothing changed, spent or logged, when the creature is not conscious or its Speed is 0, the route does not
     * start where it stands, a cell of the route may not be entered, the last cell may not be stopped on, or the
     * route costs more than the movement left. Otherwise each step is taken in this order:
     *
     * <ol>
     *   <li><b>Leaving.</b> Each threat whose reach covers the cell stepped from and not the cell stepped onto
     *       strikes, in roster order, at the mover where it still stands. Who is a threat is settled when the step
     *       begins. A mover that is dead after a strike stays there. One that is unconscious, or whose Speed is now
     *       0, ends its walk there; so does one that may no longer enter the next cell. Threats that have not struck
     *       yet keep their reactions.</li>
     *   <li><b>The step.</b> The mover is on the next cell and has paid for it.</li>
     *   <li><b>Entering.</b> Nothing happens yet. A reaction to a creature that comes into a reach (Polearm Master)
     *       belongs here, with the mover on the cell stepped onto, followed by the same check that it still moves.
     *       So does what happens when a move ends (the nalfeshnee's Pursuit), after the last step.</li>
     * </ol>
     *
     * <p>A mover whose walk ends on a cell another creature occupies is put back on the latest cell of its walk that
     * is free. A feature that stops a mover it hits (Sentinel) needs no more than to bring the mover's Speed to 0: the
     * check after a strike is already there.
     */
    MoveOutcome move(Combatant self, Route route, TurnResources resources) {
        Passage passage = MovementRules.passageAlong(ctx, self, route.cells());
        if (!mayWalk(self, route, resources, passage)) {
            return MoveOutcome.REFUSED;
        }
        return new Walk(self, route.cells(), resources, passage).run();
    }

    private static boolean mayWalk(Combatant self, Route route, TurnResources resources, Passage passage) {
        // Down, dead (a dead creature's Speed is not 0) or held in place. Being Incapacitated is not asked: the condition
        // takes away actions, bonus actions and reactions, and only a condition that says "Speed 0" stops a walk.
        if (!self.isConscious() || Conditions.effectiveSpeedFt(self) == 0) {
            return false;
        }
        if (!route.start().equals(self.position()) || !passage.canStop(route.end())) {
            return false;
        }
        int costFt = 0;
        List<Cell> cells = route.cells();
        for (Cell cell : cells.subList(1, cells.size())) {
            if (!passage.canEnter(cell)) {
                return false;
            }
            costFt += passage.costFt(cell);
        }
        return costFt <= resources.movementFt;
    }

    /**
     * Moves {@code self} to {@code dest} without crossing the ground between. Refused, with nothing changed or
     * logged, unless {@code dest} is another cell within {@code rangeFt} that a creature can stand on and no creature
     * occupies. A teleport is not a walk: it provokes nothing and a Speed of 0 does not hold it back.
     */
    boolean teleport(Combatant self, Cell dest, int rangeFt) {
        Cell from = self.position();
        int distanceFt = ctx.grid().distanceFt(from, dest);
        if (distanceFt == 0 || distanceFt > rangeFt || !MovementRules.passageFor(ctx, self).canStop(dest)) {
            return false;
        }
        self.setPosition(dest);
        ctx.log(new CombatEvent.Move(self.id(), from, dest, distanceFt, List.of(from, dest)));
        return true;
    }

    /** A threat and the cells its reach covers. */
    private static final class Reach {

        private final Threat threat;
        private final Zone zone;
        private final Grid grid;
        /**
         * The cover of a reach of two cells or more, which would otherwise be walked afresh for every cell asked. It
         * is worked out the first time a cell is asked about that needs it: one two steps or more from the creature
         * and within its reach. Null until then, and always for a reach of one cell.
         */
        private Zone.Cover cover;

        Reach(Threat threat, Grid grid) {
            this.threat = threat;
            this.zone = threat.zone();
            this.grid = grid;
        }

        /** Whether a step from {@code from} onto {@code to} leaves the reach. */
        boolean isLeftBy(Cell from, Cell to) {
            return covers(from) && !covers(to);
        }

        private boolean covers(Cell cell) {
            if (cover == null) {
                int distanceFt = grid.distanceFt(cell, zone.center());
                if (distanceFt < 2 * grid.cellFt() || distanceFt > zone.reachFt()) {
                    return zone.covers(cell, grid);
                }
                cover = zone.cover(grid);
            }
            return cover.covers(cell);
        }
    }

    /** One walk in progress. */
    private final class Walk {

        private final Combatant mover;
        private final List<Cell> cells;
        private final TurnResources resources;
        /**
         * What the mover may do on each cell, and whose reach it can provoke by leaving.
         *
         * <p><b>Who strikes on a step is settled when the step begins.</b> The threats of a step are the creatures
         * that could strike at its start. They are worked out when the walk begins and again once the strikes of a
         * step are done, for the steps that follow, and never between two strikes of one step. So a creature that
         * becomes able to react because of a strike on this very step (the mover's concentration breaks and frees it)
         * does not strike on it, though the step leaves its reach; it may on a later step that leaves its reach.
         *
         * <p>Neither the threats nor the passage depends on where the mover stands, and nothing but a strike changes
         * them on the way. So working them out after each step that had a strike gives every step what working them
         * out at its start would.
         */
        private Passage passage;
        private List<Reach> reaches;
        /** The index of the cell the stretch being walked began on, and what the stretch has cost so far. */
        private int stretchStart;
        private int stretchCostFt;

        Walk(Combatant mover, List<Cell> cells, TurnResources resources, Passage passage) {
            this.mover = mover;
            this.cells = cells;
            this.resources = resources;
            this.passage = passage;
            this.reaches = reaches();
        }

        MoveOutcome run() {
            for (int at = 0; at < cells.size() - 1; at++) {
                if (!leaves(at)) {
                    return MoveOutcome.STOPPED;
                }
                Cell to = cells.get(at + 1);
                int costFt = passage.costFt(to);
                mover.setPosition(to);
                resources.movementFt -= costFt;
                stretchCostFt += costFt;
                // Entering: nothing happens yet. A reaction to a creature that comes into a reach is taken at this
                // point, the mover standing on the cell it has just stepped onto, and is followed by the same check
                // that the mover still moves.
            }
            logStretch(cells.size() - 1);
            return MoveOutcome.ARRIVED;
        }

        private List<Reach> reaches() {
            List<Reach> out = new ArrayList<>();
            for (Threat threat : MovementRules.threatsTo(ctx, mover)) {
                out.add(new Reach(threat, ctx.grid()));
            }
            return out;
        }

        /**
         * The mover is about to step off the cell at index {@code at}: the threats whose reach that leaves strike.
         * False when the walk ends here instead.
         */
        private boolean leaves(int at) {
            Cell from = cells.get(at);
            Cell to = cells.get(at + 1);
            boolean struck = false;
            for (Reach reach : reaches) {
                if (reach.isLeftBy(from, to)) {
                    logStretch(at);
                    strike(reach.threat);
                    struck = true;
                    if (!stillMoving()) {
                        endOn(at);
                        return false;
                    }
                }
            }
            if (struck) {
                passage = MovementRules.passageAlong(ctx, mover, cells);
                reaches = reaches();
            }
            // A cell of the route can close on the way: an opponent that only the mover's own concentration held
            // down is up again once a strike has broken it, and a creature that is up may not be passed.
            if (!passage.canEnter(to)) {
                endOn(at);
                return false;
            }
            return true;
        }

        /** One opportunity attack, made while the mover still stands on the cell it is leaving. */
        private void strike(Threat threat) {
            ctx.reactions().spend(threat.creature());
            int dealt = weapons.resolve(threat.creature(), mover, threat.weapon(), WeaponAttackResolver.Source.OPPORTUNITY).orElse(0);
            ctx.log(new CombatEvent.Opportunity(threat.creature().id(), mover.id(), dealt > 0, dealt));
        }

        private boolean stillMoving() {
            return mover.isConscious() && Conditions.effectiveSpeedFt(mover) > 0;
        }

        /**
         * The walk ends on the cell at index {@code at}. A mover that is not dead and would be left on a cell another
         * creature occupies falls back to the latest cell of its walk that nobody else occupies; the cell it started
         * on always is one. That is logged as a move of no cost along those cells backwards: it provokes nothing and
         * gives no movement back.
         */
        private void endOn(int at) {
            logStretch(at);
            if (mover.dead() || at == 0 || passage.canStop(cells.get(at))) {
                return;
            }
            int free = at - 1;
            while (free > 0 && !passage.canStop(cells.get(free))) {
                free--;
            }
            mover.setPosition(cells.get(free));
            ctx.log(new CombatEvent.Move(
                    mover.id(), cells.get(at), cells.get(free), 0, cells.subList(free, at + 1).reversed()));
        }

        /** Logs the cells walked since the last stretch was logged, up to the cell at index {@code at}, if any. */
        private void logStretch(int at) {
            if (at > stretchStart) {
                ctx.log(new CombatEvent.Move(
                        mover.id(), cells.get(stretchStart), cells.get(at), stretchCostFt, cells.subList(stretchStart, at + 1)));
                stretchStart = at;
                stretchCostFt = 0;
            }
        }
    }
}
