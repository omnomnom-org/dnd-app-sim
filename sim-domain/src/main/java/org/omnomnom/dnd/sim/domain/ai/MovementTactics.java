package org.omnomnom.dnd.sim.domain.ai;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Predicate;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.Threat;
import org.omnomnom.dnd.sim.domain.combat.TurnApi;
import org.omnomnom.dnd.sim.domain.core.Picks;
import org.omnomnom.dnd.sim.domain.grid.Approach;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.grid.Grid;
import org.omnomnom.dnd.sim.domain.grid.GridMath;
import org.omnomnom.dnd.sim.domain.grid.Reachable;
import org.omnomnom.dnd.sim.domain.grid.Route;
import org.omnomnom.dnd.sim.domain.grid.Zone;

/**
 * How the shared policy moves a creature on its turn: which walk it takes towards a target, which opportunity attacks
 * it will take on the way, and whom it attacks when it will not walk to the creature it would rather attack. One of
 * these is made for a turn and handed to every step of it.
 *
 * <p><b>The walk.</b> Among the walks that fit its movement, the planner gives the one that leaves the fewest reaches
 * and then the shortest, so a creature spends extra movement to go round a reach when it has it. A creature whose
 * reaction is spent is in nobody's {@link TurnApi#threats() threats}, and is walked past freely until its next turn:
 * everybody is taken to know who has reacted, as everybody at a table sees it.
 *
 * <p><b>What a walk risks</b> ({@link #exposure}). Each threat whose reach the walk leaves is expected to deal its
 * weapon's average damage at the policy's assumed chance to hit, however often the walk leaves that reach, since a
 * creature has one reaction. A walk is <b>acceptable</b> when that, summed over the threats, is at most
 * {@link TacticsWeights#provokeTolerance()} of the Hit Points the creature has left. A healthy troll walks past a
 * fighter; a wounded goblin does not.
 *
 * <p><b>Closing in</b> ({@link #closeIn}). A creature in range does not move. Otherwise it takes, in this order: the
 * walk that brings it into range this turn, if there is one and it is acceptable; else the walk that leaves no reach
 * and ends nearest the target, if any such walk gets it nearer; else, when no walk arrives, the walk that ends nearest
 * and leaves a reach, if it is acceptable. Else it stays where it is. So it never has to choose between taking an
 * attack and not moving while a safe partial advance exists.
 *
 * <p><b>An opponent in hand</b> ({@link #weaponTarget}) is one the creature can attack this turn: in range already,
 * or to be brought into range by a walk that is acceptable. A creature attacks the opponent it would rather attack
 * when that one is in hand; else the best of those that are, which includes whoever it is next to, so a creature in
 * melee stays in it rather than be struck leaving; else it closes in on the first as far as it will go.
 *
 * <p><b>What it asks of the planner.</b> Laying out the ground costs something and every question is a search, so:
 * a creature in range asks nothing; the ground is laid out once from where the creature stands and serves every
 * question until the creature has walked; a target that the straight distance already puts out of reach is not asked
 * about; and the answer for the creature attacked is kept for the walk to it. After a walk the creature stands
 * elsewhere with less movement and those it passed may have reacted, so what was laid out is dropped. A turn that
 * asks again after walking (a monster that closed in for its breath and did not use it) lays it out again from there.
 *
 * <p>What it does not do: retreat, keep its distance, step back after attacking, spread out, block a doorway on
 * purpose, guard an ally or flank. It does not weigh what a better target is worth against the attack that leaving
 * costs: it only asks whether it can afford the attack.
 */
final class MovementTactics {

    /** An answer of the planner that is kept: the walk that brings the creature within {@code rangeFt} of a target. */
    private record Arrival(Combatant target, int rangeFt, Approach approach) {}

    /**
     * What the creature knows of the ground from the cell it stands on, good until it walks.
     *
     * @param threats who would strike at it for leaving their reach, as the turn gave them
     * @param plain where the movement it has left takes it
     * @param arrivals the walks into range found so far
     */
    private record Ground(List<Threat> threats, Reachable plain, List<Arrival> arrivals) {

        Optional<Approach> arrival(Combatant target, int rangeFt) {
            return arrivals.stream().filter(a -> a.target() == target && a.rangeFt() == rangeFt).map(Arrival::approach).findFirst();
        }
    }

    private final TurnApi api;
    private final TacticsWeights weights;

    /** Null until something is asked of the planner, and again once the creature has walked. */
    private Ground ground;

    /** Whom the creature attacks with its weapon or routine this turn; null until it is worked out. */
    private Combatant weaponTarget;

    MovementTactics(TurnApi api, TacticsWeights weights) {
        this.api = api;
        this.weights = weights;
    }

    // ---- what a walk risks ---------------------------------------------------------------------

    /**
     * The damage a creature expects from walking {@code route}: for each of {@code threats}, in order, whose reach
     * the walk leaves at least once, its weapon's average damage at the assumed chance to hit; summed left to right.
     */
    static double exposure(Route route, List<Threat> threats, Grid grid, TacticsWeights weights) {
        double expected = 0;
        for (Threat threat : threats) {
            if (leaves(route, threat.zone(), grid)) {
                expected += weights.assumedHitChance() * threat.weapon().averageDamage();
            }
        }
        return expected;
    }

    /** Whether some step of the walk goes from a cell the zone covers to one it does not. */
    private static boolean leaves(Route route, Zone zone, Grid grid) {
        // a reach of one cell is answered cell by cell; a longer one stops at walls, and is worked out once
        Predicate<Cell> covered = zone.reachFt() > grid.cellFt() ? zone.cover(grid)::covers : cell -> zone.covers(cell, grid);
        List<Cell> cells = route.cells();
        for (int i = 1; i < cells.size(); i++) {
            if (covered.test(cells.get(i - 1)) && !covered.test(cells.get(i))) {
                return true;
            }
        }
        return false;
    }

    /** Whether the creature will make this walk: it leaves no reach, or what it risks is no more than it tolerates. */
    private boolean acceptable(Approach approach, List<Threat> threats) {
        if (approach.exits() == 0 || approach.route().isEmpty()) {
            return true;
        }
        double expected = exposure(approach.route().get(), threats, api.grid(), weights);
        return expected <= weights.provokeTolerance() * api.self().hp();
    }

    // ---- whom to attack ------------------------------------------------------------------------

    /**
     * Whom the creature attacks this turn with a weapon or routine that needs it within {@code rangeFt}:
     * {@code preferred} when it is in hand; else the opponent in hand that {@link TacticalPolicy#scoreTarget} scores
     * highest, the first of equals in the order of {@code enemies}; else {@code preferred}, which the creature can
     * then only close in on. It is worked out once a turn: the first answer is the answer for the turn, so that the
     * creature marked, closed in on and attacked is one creature.
     *
     * @param enemies the turn's opponents, as {@link TurnApi#enemies()} gave them
     */
    Combatant weaponTarget(Combatant preferred, int rangeFt, List<Combatant> enemies) {
        if (weaponTarget == null) {
            weaponTarget = inHand(preferred, rangeFt) ? preferred : bestInHand(preferred, rangeFt, enemies).orElse(preferred);
        }
        return weaponTarget;
    }

    /** The best-scored opponent in hand other than {@code preferred}. Opponents are asked about best first. */
    private Optional<Combatant> bestInHand(Combatant preferred, int rangeFt, List<Combatant> enemies) {
        int movementFt = api.resources().movementFt();
        List<Combatant> others = new ArrayList<>(enemies.stream()
                .filter(e -> e != preferred && !beyond(e, rangeFt, movementFt))
                .toList());
        while (!others.isEmpty()) {
            Combatant best = Picks.firstMax(others, e -> TacticalPolicy.scoreTarget(api.self(), e, weights)).orElseThrow();
            if (inHand(best, rangeFt)) {
                return Optional.of(best);
            }
            others.remove(best);
        }
        return Optional.empty();
    }

    /** Whether the creature can attack {@code opponent} this turn: it is in range, or an acceptable walk arrives. */
    private boolean inHand(Combatant opponent, int rangeFt) {
        if (inRange(opponent, rangeFt)) {
            return true;
        }
        if (beyond(opponent, rangeFt, api.resources().movementFt())) {
            return false;
        }
        Ground here = ground();
        Optional<Approach> arriving = here.plain().arrive(opponent.position(), rangeFt);
        arriving.ifPresent(approach -> here.arrivals().add(new Arrival(opponent, rangeFt, approach)));
        return arriving.isPresent() && acceptable(arriving.get(), here.threats());
    }

    // ---- walking -------------------------------------------------------------------------------

    /**
     * Move towards {@code target} until within {@code rangeFt}, as far as this turn's movement goes and the creature
     * will go: see the class comment. A creature in range, or without movement for a step, asks nothing and stays.
     */
    void closeIn(Combatant target, int rangeFt) {
        if (inRange(target, rangeFt) || api.resources().movementFt() < api.grid().cellFt()) {
            return;
        }
        plan(target, rangeFt).flatMap(Approach::route).ifPresent(this::walk);
    }

    /**
     * The walk towards {@code target} that the creature makes with the movement it has left; empty when it stays
     * where it is because it will not take what the only walk provokes.
     */
    private Optional<Approach> plan(Combatant target, int rangeFt) {
        Ground here = ground();
        Reachable within = here.plain();
        Approach direct = here.arrival(target, rangeFt).orElseGet(() -> within.toward(target.position(), rangeFt));
        if (direct.exits() == 0 || direct.arrives() && acceptable(direct, here.threats())) {
            return Optional.of(direct);
        }
        Approach safe = within.towardWithoutExits(target.position(), rangeFt);
        if (safe.route().isPresent() || direct.arrives()) {
            return Optional.of(safe);
        }
        return Optional.of(direct).filter(walk -> acceptable(walk, here.threats()));
    }

    private void walk(Route route) {
        api.move(route);
        ground = null;
    }

    // ---- what is asked of the turn --------------------------------------------------------------

    private boolean inRange(Combatant target, int rangeFt) {
        return Reachable.isGoal(api.grid(), api.self().position(), target.position(), rangeFt);
    }

    /**
     * Whether the straight distance already says that {@code movementFt} cannot bring the creature within range of
     * {@code target}: every step costs a cell's worth at least and brings it one cell nearer at most.
     */
    private boolean beyond(Combatant target, int rangeFt, int movementFt) {
        int cellFt = api.grid().cellFt();
        int stepsToRange = GridMath.stepDistance(api.self().position(), target.position()) - Math.max(rangeFt, cellFt) / cellFt;
        return stepsToRange > movementFt / cellFt;
    }

    private Ground ground() {
        if (ground == null) {
            List<Threat> threats = api.threats();
            List<Zone> zones = threats.stream().map(Threat::zone).toList();
            Reachable plain = Reachable.from(api.passage(), api.self().position(), api.resources().movementFt(), zones);
            ground = new Ground(threats, plain, new ArrayList<>());
        }
        return ground;
    }
}
