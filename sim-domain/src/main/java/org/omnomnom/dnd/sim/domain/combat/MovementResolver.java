package org.omnomnom.dnd.sim.domain.combat;

import java.util.ArrayList;
import java.util.List;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.grid.Grid;
import org.omnomnom.dnd.sim.domain.grid.Passage;
import org.omnomnom.dnd.sim.domain.grid.Route;
import org.omnomnom.dnd.sim.domain.grid.Zone;

/**
 * Movement: a walk along a route, one cell at a time, with the opportunity attacks it provokes on the way, and the
 * teleport. What moves a creature against its will is {@link ForcedMovement}. No move ever ends on a cell another creature occupies. What a mover may pass through and who strikes at
 * it are {@link MovementRules}' to say.
 */
final class MovementResolver {

    private final FightContext ctx;
    private final WeaponAttackResolver weapons;
    private final Effects effects;
    private final GroundDamage ground;
    private final Answers answers;

    MovementResolver(FightContext ctx, WeaponAttackResolver weapons, Effects effects, GroundDamage ground, Answers answers) {
        this.ctx = ctx;
        this.weapons = weapons;
        this.effects = effects;
        this.ground = ground;
        this.answers = answers;
    }

    /** How {@code self} may cross the grid right now ({@link TurnApi#passage}). */
    Passage passageOf(Combatant self) {
        return MovementRules.passageFor(ctx, self);
    }

    /** Who would strike at {@code self} if it walked out of their reach now ({@link TurnApi#threats}). */
    List<Threat> threatsTo(Combatant self) {
        return MovementRules.threatsTo(ctx, self);
    }

    /**
     * Walks {@code self} along {@code route}, spending {@code resources}' movement cell by cell. The walk is refused,
     * with nothing changed, spent or logged, when the creature is not conscious, its Speed is 0 or it is Prone, the route does
     * not start where it stands, a cell of the route may not be entered, the last cell may not be stopped on, or the
     * route costs more than the movement left. Otherwise each step is taken in this order:
     *
     * <ol>
     *   <li><b>Fear.</b> A step that would bring a Frightened creature nearer to what it fears is not taken: the walk
     *       ends before it. (The seed, Frightened: "You can't willingly move closer to the source of your fear.")</li>
     *   <li><b>Leaving.</b> Each threat whose reach covers the cell stepped from and not the cell stepped onto
     *       strikes, in roster order, at the mover where it still stands. Who is a threat is settled when the step
     *       begins. A mover that is dead after a strike stays there. One that is unconscious or Prone, or whose Speed is
     *       now 0, ends its walk there; so does one that may no longer enter the next cell. Threats that have not struck
     *       yet keep their reactions; and so it is for a mover that a strike pushed or pulled off the cell.</li>
     *   <li><b>The step.</b> The mover is on the next cell and has paid for it. A hold between it and another creature
     *       breaks if the two are now too far apart.</li>
     *   <li><b>Entering.</b> Ground that hurts does its damage for the cell stepped onto, followed by the same check
     *       that it still moves. A reaction to a creature that comes into a reach (Polearm Master) belongs here too,
     *       with the mover on that cell, and what happens when a move ends (the nalfeshnee's Pursuit) after the last
     *       step.</li>
     * </ol>
     *
     * <p>A mover whose walk ends on a cell another creature occupies is put back on the latest cell of its walk that
     * is free. A feature that stops a mover it hits (Sentinel) needs no more than to bring the mover's Speed to 0: the
     * check after a strike is already there.
     */
    MoveOutcome move(Combatant self, Route route, TurnResources resources) {
        Passage passage = MovementRules.passageAlong(ctx, self, route.cells());
        if (!mayWalk(self, route, resources.movementFt, passage)) {
            return MoveOutcome.REFUSED;
        }
        return new Walk(self, route.cells(), resources, passage).run();
    }

    /** Whether {@link #move} would begin this walk with so much movement. */
    boolean mayWalk(Combatant self, Route route, int movementFt) {
        return mayWalk(self, route, movementFt, MovementRules.passageAlong(ctx, self, route.cells()));
    }

    private static boolean mayWalk(Combatant self, Route route, int movementFt, Passage passage) {
        if (!canWalk(self)) {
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
        return costFt <= movementFt;
    }

    /**
     * Not down, dead (a dead creature's Speed is not 0), held in place or Prone. Being Incapacitated is not asked: the
     * condition takes away actions, bonus actions and reactions, and only a condition that says "Speed 0", or Prone,
     * stops a walk.
     */
    private static boolean canWalk(Combatant c) {
        return c.isConscious() && !c.hasCondition(Condition.PRONE) && Conditions.effectiveSpeedFt(c) > 0;
    }

    /** Whether going from one cell to the other brings {@code c} nearer to a creature it is Frightened of and that is not dead. */
    private boolean comesNearerToItsFear(Combatant c, Cell from, Cell to) {
        for (Combatant feared : MovementRules.fearedBy(ctx, c)) {
            if (ctx.grid().distanceFt(to, feared.position()) < ctx.grid().distanceFt(from, feared.position())) {
                return true;
            }
        }
        return false;
    }

    /**
     * Moves {@code self} to {@code dest} without crossing the ground between. Refused, with nothing changed or
     * logged, unless {@code dest} is another cell within {@code rangeFt} that a creature can stand on and no creature
     * occupies, or when it would end nearer to what the creature is Frightened of. A teleport is not a walk: it
     * provokes nothing and a Speed of 0 does not hold it back.
     */
    boolean teleport(Combatant self, Cell dest, int rangeFt) {
        if (!mayTeleport(self, dest, rangeFt)) {
            return false;
        }
        Cell from = self.position();
        self.setPosition(dest);
        ctx.log(new CombatEvent.Move(self.id(), from, dest, ctx.grid().distanceFt(from, dest), List.of(from, dest)));
        effects.breakHolds();
        return true;
    }

    /** Whether {@link #teleport} would take the creature there. */
    boolean mayTeleport(Combatant self, Cell dest, int rangeFt) {
        Cell from = self.position();
        int distanceFt = ctx.grid().distanceFt(from, dest);
        return distanceFt > 0 && distanceFt <= rangeFt && MovementRules.passageFor(ctx, self).canStop(dest)
                && !comesNearerToItsFear(self, from, dest);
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
         * <p>Neither the threats nor the passage depends on where the mover stands, and nothing but a strike or the
         * damage of the ground changes them on the way. So working them out after each step that had either gives every
         * step what working them out at its start would.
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
                Cell to = cells.get(at + 1);
                if (comesNearerToItsFear(mover, cells.get(at), to)) {
                    endOn(at);
                    return MoveOutcome.STOPPED;
                }
                if (!leaves(at)) {
                    return MoveOutcome.STOPPED;
                }
                int costFt = passage.costFt(to);
                mover.setPosition(to);
                resources.step(cells.get(at), to, costFt);
                stretchCostFt += costFt;
                if (effects.aHoldIsBroken()) {
                    logStretch(at + 1); // so that the log says where the two were too far apart
                    effects.breakHolds();
                }
                if (!entered(at + 1)) {
                    return MoveOutcome.STOPPED;
                }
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
                    if (!mover.position().equals(from)) {
                        return false; // pushed or pulled away, to a cell that is free
                    }
                    if (!canWalk(mover)) {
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

        /**
         * The mover has stepped onto the cell at index {@code at}, and the ground there may hurt it. False when the walk
         * ends here because of that.
         */
        private boolean entered(int at) {
            if (!ground.waitsOn(cells.get(at))) {
                return true;
            }
            logStretch(at);
            ground.comesOnto(mover);
            if (!canWalk(mover)) {
                endOn(at);
                return false;
            }
            // Damage can break a concentration, and with it lift ground or free somebody: what is ahead is looked at anew.
            passage = MovementRules.passageAlong(ctx, mover, cells);
            reaches = reaches();
            return true;
        }

        /** One opportunity attack, made while the mover still stands on the cell it is leaving. */
        private void strike(Threat threat) {
            answers.after(() -> opportunity(threat));
        }

        private void opportunity(Threat threat) {
            ctx.reactions().spend(threat.creature());
            var blow = weapons.blow(threat.creature(), mover, threat.weapon(), WeaponAttackResolver.Source.OPPORTUNITY);
            Dealt dealt = blow.map(WeaponAttackResolver.Blow::dealt).orElse(Dealt.NOTHING);
            boolean hit = blow.filter(WeaponAttackResolver.Blow::hit).isPresent();
            ctx.log(new CombatEvent.Opportunity(threat.creature().id(), mover.id(), hit, dealt.damage(), dealt.taken()));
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
            effects.breakHolds();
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
