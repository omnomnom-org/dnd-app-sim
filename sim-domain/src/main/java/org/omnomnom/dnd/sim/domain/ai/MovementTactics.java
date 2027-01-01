package org.omnomnom.dnd.sim.domain.ai;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.IntPredicate;
import java.util.function.Predicate;
import java.util.function.ToDoubleFunction;
import org.omnomnom.dnd.sim.domain.combat.AttackKind;
import org.omnomnom.dnd.sim.domain.combat.AttackProfile;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.Conditions;
import org.omnomnom.dnd.sim.domain.combat.Threat;
import org.omnomnom.dnd.sim.domain.combat.TurnApi;
import org.omnomnom.dnd.sim.domain.combat.WeaponKnowledge;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.core.Picks;
import org.omnomnom.dnd.sim.domain.grid.Approach;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.grid.Grid;
import org.omnomnom.dnd.sim.domain.grid.GridMath;
import org.omnomnom.dnd.sim.domain.grid.Passage;
import org.omnomnom.dnd.sim.domain.grid.Landing;
import org.omnomnom.dnd.sim.domain.grid.Reachable;
import org.omnomnom.dnd.sim.domain.grid.Route;
import org.omnomnom.dnd.sim.domain.grid.Zone;

/**
 * How the shared policy moves a creature on its turn: which walk it takes towards a target, which opportunity attacks
 * it will take on the way, whom it attacks when it will not walk to the creature it would rather attack, and when it
 * takes the Dash action. One of these is made for a turn and handed to every step of it.
 *
 * <p><b>The walk.</b> Among the walks that fit its movement, the planner gives the one that leaves the fewest reaches
 * and then the shortest, so a creature spends extra movement to go round a reach when it has it. A creature whose
 * reaction is spent is in nobody's {@link TurnApi#threats() threats}, and is walked past freely until its next turn:
 * everybody is taken to know who has reacted, as everybody at a table sees it.
 *
 * <p><b>What a walk risks</b> ({@link #exposure}). Each threat whose reach the walk leaves is expected to deal its
 * weapon's average damage times the chance that it hits, however often the walk leaves that reach, since a creature has one
 * reaction. A walk is <b>acceptable</b> when that, summed over the threats, is at most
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
 * <p><b>The Dash</b> ({@link #closeInOrDash}). The plain move is asked first. When no walk the creature accepts
 * brings it into range, whatever keeps it (the distance, a wall, other creatures, a strike it will not take), and
 * nothing it has works from where its move would end, the same rule of closing in is asked with the movement a Dash
 * would add. The creature takes the Dash action and walks that walk when it needs more movement than the creature
 * has without, and when it ends out of reach of every opponent that can act: farther from each than that opponent
 * could walk and strike. A creature does not Dash to deliver itself: one that would end its Dash where its
 * opponents can get at it makes its plain move and keeps its action. The whole walk of a Dash turn is one walk,
 * planned and weighed as one. And a creature that has walked for an ally this turn ({@link #walkToHelp}) does not
 * Dash on it: the Dash would take it back the way it came.
 *
 * <p><b>What it asks of the planner.</b> Laying out the ground costs something and every question is a search, so:
 * a creature in range asks nothing; the ground is laid out once from where the creature stands and serves every
 * question until the creature has walked; a target that the straight distance already puts out of reach is not
 * asked about; and the answer for the creature attacked is kept for the walk to it. The ground is laid out for the
 * movement left. It is laid out for a Dash at once, with the plain move read from that, when the straight distance
 * already says that the creature the turn has in mind is out of reach; otherwise for a Dash only when the plain
 * move turns out not to arrive, which is the one case in which a creature that has not walked lays it out twice.
 * After a walk the creature stands elsewhere with less movement and those it passed may have reacted, so what was
 * laid out is dropped, as it is when ground that hurts has been laid or lifted. A turn that asks again after walking (a monster that closed in for its breath and did not
 * use it) lays it out again from there.
 *
 * <p><b>Ground that hurts</b> ({@link TurnApi#hurtfulGround}). A creature walks as if it could not enter such ground, unless it
 * already stands in it, or {@value #SHRUGGED_OFF} damage is at most a quarter of the Hit Points it has left: then the ground is
 * nothing to it. When no walk round leads to a target at all, however long, and one through does, it takes the way through if
 * nothing it has works from where it would else stand, or if it does more up close, less what the walk is expected to cost it,
 * than from there. Otherwise it keeps out and fights from afar. A walk to help an ally goes through only if the help is worth
 * more than what the walk costs.
 *
 * <p>What it does not do: retreat, keep its distance, step back after attacking, spread out, block a doorway on
 * purpose, guard an ally or flank. It does not weigh what a better target is worth against the attack that leaving
 * costs: it only asks whether it can afford the attack. A walk is weighed against the creatures that can react when
 * it is planned, and not for the concentration a strike may cost the walker.
 */
final class MovementTactics {

    /** The same amounts added up in another order differ by less than this. */
    private static final double ROUNDING = 1e-9;

    /** A creature walks through ground that hurts when this much damage is at most a quarter of the Hit Points it has left. */
    private static final int SHRUGGED_OFF = 20;

    /** An answer of the planner that is kept: the walk that brings the creature within {@code rangeFt} of a target. */
    private record Arrival(Combatant target, int rangeFt, Approach approach) {}

    /**
     * The walk through ground that hurts to within {@code rangeFt} of a target that no walk round it leads to; empty when some
     * walk round does, or none at all does.
     */
    private record Across(Combatant target, int rangeFt, Optional<Approach> walk) {}

    /**
     * What the creature knows of the ground from the cell it stands on, good until it walks: who would strike at it
     * for leaving their reach, where the movement it has left takes it, and, once a Dash is asked about, where that
     * movement and a Dash take it. The passage and the threats are asked of the turn once.
     */
    private static final class Ground {

        private final List<Threat> threats;
        private final List<Zone> zones;
        private final Passage passage;
        /** The ground that hurt when this was laid out: another once any is laid or lifted. */
        private final Map<Cell, Double> harm;
        /** Whether {@link #passage} has the ground that hurts closed. */
        private final boolean wary;
        private final Cell from;
        private final int dashBudgetFt;
        private final Reachable plain;
        private final List<Arrival> arrivals = new ArrayList<>();

        /** Null until a Dash is asked about. */
        private Reachable withADash;

        /**
         * @param passage how the creature would walk
         * @param wary whether that keeps out of ground that hurts
         * @param movementFt the movement the creature can walk with
         * @param dashFt the movement a Dash would add
         * @param forADashAtOnce lay the ground out for the Dash now, and read the plain move from it
         */
        Ground(TurnApi api, Passage passage, boolean wary, int movementFt, int dashFt, boolean forADashAtOnce) {
            this.harm = api.hurtfulGround();
            this.threats = api.threats();
            this.zones = threats.stream().map(Threat::zone).toList();
            this.passage = passage;
            this.wary = wary;
            this.from = api.self().position();
            this.dashBudgetFt = movementFt + dashFt;
            if (forADashAtOnce) {
                this.withADash = Reachable.from(passage, from, dashBudgetFt, zones);
                this.plain = withADash.within(movementFt);
            } else {
                this.plain = Reachable.from(passage, from, movementFt, zones);
            }
        }

        /** Where the movement left and a Dash take the creature: laid out when first asked, if it was not at once. */
        Reachable dashing() {
            if (withADash == null) {
                withADash = Reachable.from(passage, from, dashBudgetFt, zones);
            }
            return withADash;
        }

        Optional<Approach> arrival(Combatant target, int rangeFt) {
            return arrivals.stream().filter(a -> a.target() == target && a.rangeFt() == rangeFt).map(Arrival::approach).findFirst();
        }
    }

    private final TurnApi api;
    private final TacticsWeights weights;
    /** What the creature could walk further than it can; 0 except to ask what it could do with another Speed. */
    private final int furtherFt;

    /** What is laid out from where the creature stands; null until the planner is asked, and again once it has walked. */
    private Ground laidOut;

    /** The same with the ground that hurts open to it, for a target that it shuts the creature off from. */
    private Ground through;

    /** What has been asked from where the creature stands about targets it is shut off from. */
    private final List<Across> shutOff = new ArrayList<>();

    /** Whom the creature attacks with its weapon or routine this turn; null until it is worked out. */
    private Combatant attacked;

    /**
     * Whether the creature the turn has in mind is out of reach of the movement left even in a straight line, and the
     * creature could Dash: the ground is then laid out for the Dash at once.
     */
    private boolean dashInSight;

    /** Whether the creature has walked for an ally this turn ({@link #walkToHelp}): it then does not Dash this turn. */
    private boolean walkedToHelp;

    MovementTactics(TurnApi api, TacticsWeights weights) {
        this(api, weights, 0);
    }

    /**
     * The movement of the creature if its Speed were another: to be asked where it could get, not to walk with.
     *
     * @param furtherFt how much further it could then walk; negative for less far
     */
    MovementTactics(TurnApi api, TacticsWeights weights, int furtherFt) {
        this.api = api;
        this.weights = weights;
        this.furtherFt = furtherFt;
    }

    // ---- what a walk risks ---------------------------------------------------------------------

    /**
     * The damage a creature expects from walking {@code route}: for each of {@code threats}, in order, whose reach
     * the walk leaves at least once, its weapon's average damage to the creature times its chance to hit it; summed left to
     * right.
     */
    static double exposure(Combatant walker, Route route, List<Threat> threats, Grid grid) {
        double expected = 0;
        for (Threat threat : threats) {
            if (leaves(route, threat.zone(), grid)) {
                int unseen = WeaponKnowledge.unseenBonus(threat.creature(), threat.weapon(), walker);
                expected += Footing.chanceToHit(threat.weapon().attackBonus() - unseen, walker)
                        * Math.max(0, threat.weapon().averageDamageTo(walker) - unseen);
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
        double expected = exposure(api.self(), approach.route().get(), threats, api.grid());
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
        attacked = wouldAttack(preferred, rangeFt, enemies);
        return attacked;
    }

    /**
     * Whom {@link #weaponTarget} would name from where the creature stands. It settles nothing: a creature that weighs its
     * attacks against something else may still walk elsewhere first, and then attack somebody else.
     */
    Combatant wouldAttack(Combatant preferred, int rangeFt, List<Combatant> enemies) {
        if (attacked != null) {
            return attacked;
        }
        dashInSight = mayDash() && beyond(preferred, rangeFt, movementFt());
        return inHand(preferred, rangeFt) ? preferred : bestInHand(preferred, rangeFt, enemies).orElse(preferred);
    }

    /**
     * The same worked out anew: the creature stands elsewhere, has movement that it had not before, or is no longer held, so
     * somebody else may be in hand.
     */
    Combatant weaponTargetAnew(Combatant preferred, int rangeFt, List<Combatant> enemies) {
        planAfresh();
        attacked = null;
        return weaponTarget(preferred, rangeFt, enemies);
    }

    /**
     * Whether {@code moreFt} of movement beside what it has left would take the creature farther: within {@code rangeFt} of one of
     * {@code enemies}, none of whom it has in hand without, or on a longer walk towards {@code preferred} than it makes now. A
     * creature that is shut in, or stands as near as it can get, gains nothing by it.
     */
    boolean walksFartherWith(int moreFt, Combatant preferred, int rangeFt, List<Combatant> enemies) {
        Ground farther = groundFrom(movementFt() + moreFt, 0, false);
        return enemies.stream().anyMatch(enemy -> afterAWalk(farther, enemy, rangeFt).isPresent())
                || feet(planned(farther, farther.plain, Optional.empty(), preferred, rangeFt)) > feet(plan(preferred, rangeFt, false));
    }

    /**
     * Dash for a Bonus Action, if the movement of it brings one of {@code enemies} within {@code rangeFt} on a walk the creature
     * accepts. Returns whether it did; whom it attacks is then worked out anew, on the ground that was laid out for this.
     */
    boolean dashesToAttack(int rangeFt, List<Combatant> enemies) {
        int speedFt = Conditions.effectiveSpeedFt(api.self());
        int budgetFt = movementFt() + speedFt;
        Ground farther = groundFrom(budgetFt, mayDash() ? speedFt : 0, false);
        boolean arrives = enemies.stream()
                .anyMatch(enemy -> !beyond(enemy, rangeFt, budgetFt) && afterAWalk(farther, enemy, rangeFt).isPresent());
        if (!arrives || !api.dashForBonusAction()) {
            return false;
        }
        attacked = null;
        laidOut = farther;
        through = null;
        return true;
    }

    private static int feet(Optional<Approach> walk) {
        return walk.map(Approach::feet).orElse(0);
    }

    /**
     * The nearest cell within {@code jumpFt}, to be teleported to, from which a walk that the creature accepts, with the movement
     * it has left, brings it within {@code rangeFt} of {@code target}.
     */
    Optional<Cell> landingToWalkFrom(int jumpFt, Combatant target, int rangeFt) {
        Ground here = ground();
        int leftFt = movementFt();
        return Landing.all(here.passage, api.self().position(), jumpFt, target.position(), rangeFt + leftFt).stream()
                .filter(cell -> Reachable.from(here.passage, cell, leftFt, here.zones).arrive(target.position(), rangeFt)
                        .filter(walk -> acceptable(walk, here.threats)).isPresent())
                .findFirst();
    }

    /**
     * An opponent that can be attacked with a walk of its own.
     *
     * @param walk the walk to where it is attacked from; null when it can be attacked from where the creature stands
     */
    record Attackable(Combatant target, Route walk) {}

    /**
     * The best-scored of {@code enemies} that the creature has within {@code rangeFt}, or brings within it by a walk of up to
     * {@code walkFt} that is not of the turn's movement and that it accepts; the first of equals.
     */
    Optional<Attackable> attackableWith(int walkFt, int rangeFt, List<Combatant> enemies) {
        int budgetFt = api.self().hasCondition(Condition.PRONE) ? 0 : walkFt;
        Ground here = groundFrom(budgetFt, 0, false);
        return enemies.stream()
                .sorted(Comparator.comparingDouble(e -> -TacticalPolicy.scoreTarget(api, e, weights)))
                .map(enemy -> inRange(enemy, rangeFt) ? Optional.of(new Attackable(enemy, null)) : afterAWalk(here, enemy, rangeFt))
                .flatMap(Optional::stream)
                .findFirst();
    }

    private Optional<Attackable> afterAWalk(Ground here, Combatant enemy, int rangeFt) {
        return here.plain.arrive(enemy.position(), rangeFt)
                .filter(approach -> acceptable(approach, here.threats))
                .flatMap(Approach::route)
                .map(walk -> new Attackable(enemy, walk));
    }

    /**
     * The creature attacked has dropped, attacks are left, and nobody else can be attacked from where the creature
     * stands: close in on the best-scored of {@code others} in hand, and answer it. With nobody in hand the creature stays
     * where it is and the answer is empty: it does not walk for an attack that it cannot make this turn. What was laid out
     * before is dropped first, since a creature that lies where one stood can be walked over.
     */
    Optional<Combatant> closeInOnAnother(int rangeFt, List<Combatant> others) {
        if (movementFt() < api.grid().cellFt()) {
            return Optional.empty();
        }
        planAfresh();
        Optional<Combatant> next = bestInHand(null, rangeFt, others);
        next.ifPresent(target -> closeIn(target, rangeFt));
        return next;
    }

    /** The best-scored opponent in hand other than {@code preferred}. Opponents are asked about best first. */
    private Optional<Combatant> bestInHand(Combatant preferred, int rangeFt, List<Combatant> enemies) {
        int movementFt = movementFt();
        List<Combatant> others = new ArrayList<>(enemies.stream()
                .filter(e -> e != preferred && !beyond(e, rangeFt, movementFt))
                .toList());
        while (!others.isEmpty()) {
            Combatant best = Picks.firstMax(others, e -> TacticalPolicy.scoreTarget(api, e, weights)).orElseThrow();
            if (inHand(best, rangeFt)) {
                return Optional.of(best);
            }
            others.remove(best);
        }
        return Optional.empty();
    }

    /**
     * Whether the creature can bring something of this range to bear on {@code target} this turn: it is in range
     * already, or a walk the creature accepts brings it there with the movement it has.
     */
    boolean reachesThisTurn(Combatant target, int rangeFt) {
        return inHand(target, rangeFt);
    }

    /**
     * Whether one of {@code others} can still be attacked with something of this range, as things stand now: what was laid
     * out before is dropped first.
     */
    boolean canStillReach(int rangeFt, List<Combatant> others) {
        planAfresh();
        return others.stream().anyMatch(other -> inHand(other, rangeFt));
    }

    /** Whether the creature can attack {@code opponent} this turn: it is in range, or an acceptable walk arrives. */
    private boolean inHand(Combatant opponent, int rangeFt) {
        if (inRange(opponent, rangeFt)) {
            return true;
        }
        if (beyond(opponent, rangeFt, movementFt())) {
            return false;
        }
        Ground here = groundTo(opponent, rangeFt);
        Optional<Approach> arriving = here.plain.arrive(opponent.position(), rangeFt);
        arriving.ifPresent(approach -> here.arrivals.add(new Arrival(opponent, rangeFt, approach)));
        return arriving.isPresent() && acceptable(arriving.get(), here.threats);
    }

    // ---- walking -------------------------------------------------------------------------------

    /**
     * Move towards {@code target} until within {@code rangeFt}, as far as this turn's movement goes and the creature
     * will go: see the class comment. A creature in range, or without movement for a step, asks nothing and stays.
     */
    void closeIn(Combatant target, int rangeFt) {
        if (inRange(target, rangeFt) || movementFt() < api.grid().cellFt()) {
            return;
        }
        plan(target, rangeFt, false).flatMap(Approach::route).ifPresent(this::walk);
    }

    /** How far from {@code target} the creature will stand once it has closed in on it ({@link #closeIn}), in feet. */
    int distanceOnceClosedIn(Combatant target, int rangeFt) {
        Optional<Approach> plain = inRange(target, rangeFt) ? Optional.empty() : plainMove(target, rangeFt);
        return api.grid().distanceFt(endOf(plain), target.position());
    }

    /** Where the creature stands after this plain move, or without one. */
    private Cell endOf(Optional<Approach> plain) {
        return plain.map(Approach::destination).orElse(api.self().position());
    }

    /**
     * Make the plain move towards {@code target} if the creature can use its action from where that ends, though it does not
     * bring it within {@code rangeFt}: a fighter that cannot come to blows this turn walks as near as it can and throws.
     * Returns whether it can; if not, it has not moved.
     *
     * @param actsFrom whether the creature can do something with its action from this cell
     */
    boolean closeInIf(Combatant target, int rangeFt, Predicate<Cell> actsFrom) {
        Optional<Approach> plain = plainMove(target, rangeFt);
        if (!actsFrom.test(endOf(plain))) {
            return false;
        }
        plain.flatMap(Approach::route).ifPresent(this::walk);
        return true;
    }

    /**
     * {@link #closeIn}, or the Dash action and a longer walk, for what the creature means to use its action on.
     * Returns whether it Dashed: its action is then spent, and it attacks nobody this turn.
     *
     * <p>The plain move is asked first. A creature Dashes only when all of this holds: its action is unspent and its
     * Speed is not 0; no walk it accepts brings it into range with the movement it has, whatever keeps it (the
     * distance, a wall, other creatures, a strike it will not take); nothing it has works from where its move would
     * end ({@code actsFromFt}); closing in with the movement of a Dash added gives a walk that needs more movement
     * than it has without; and the Dash is worth taking ({@link #worthADash}). That walk is planned from where the
     * creature stands, as one walk, and is held to the same rule as any other: it keeps out of reaches where it can, a
     * safe advance comes before one that provokes, and it is not made when the creature will not take what it
     * provokes. A creature that does not Dash makes its plain move and keeps its action.
     *
     * <p>When the straight distance already puts the target out of reach, and nothing the creature has could work
     * from as near as its movement can bring it, the plain move cannot matter unless the Dash is not taken, so the
     * Dash is asked about first and the plain move only then.
     *
     * @param actsFromFt whether the creature can use its action on the target from this many feet; asked only of
     *     distances of a cell or more, and true of every such distance shorter than one it is true of
     * @param enemies the turn's opponents, as {@link TurnApi#enemies()} gave them
     */
    boolean closeInOrDash(Combatant target, int rangeFt, IntPredicate actsFromFt, List<Combatant> enemies) {
        if (inRange(target, rangeFt)) {
            return false;
        }
        if (!mayDash()) {
            closeIn(target, rangeFt);
            return false;
        }
        dashInSight = beyond(target, rangeFt, movementFt());
        if (dashInSight && !actsFromFt.test(nearestFt(target))) {
            if (dashes(target, rangeFt, enemies)) {
                return true;
            }
            closeIn(target, rangeFt);
            return false;
        }
        Optional<Approach> plain = plainMove(target, rangeFt);
        if (!actsAfter(plain, target, actsFromFt) && dashes(target, rangeFt, enemies)) {
            return true;
        }
        plain.flatMap(Approach::route).ifPresent(this::walk);
        return false;
    }

    /** The plain move towards {@code target}, planned and not yet made; empty when the creature stays where it is. */
    private Optional<Approach> plainMove(Combatant target, int rangeFt) {
        return movementFt() < api.grid().cellFt() ? Optional.empty() : plan(target, rangeFt, false);
    }

    /**
     * Whether the creature can use its action once it has made this plain move: the move brings it into range, or
     * something it has works from where the move ends (a monster that throws or shoots when it cannot reach).
     */
    private boolean actsAfter(Optional<Approach> plain, Combatant target, IntPredicate actsFromFt) {
        if (plain.filter(Approach::arrives).isPresent()) {
            return true;
        }
        return actsFromFt.test(api.grid().distanceFt(endOf(plain), target.position()));
    }

    /** The nearest the movement left could bring the creature to {@code target}, in a straight line, in feet. */
    private int nearestFt(Combatant target) {
        int cellFt = api.grid().cellFt();
        return (GridMath.stepDistance(api.self().position(), target.position()) - movementFt() / cellFt) * cellFt;
    }

    /**
     * Take the Dash action and walk towards {@code target}, if closing in with the movement of a Dash added gives a
     * walk that needs more movement than the creature has without, and the Dash is worth taking. Returns whether it
     * did.
     */
    private boolean dashes(Combatant target, int rangeFt, List<Combatant> enemies) {
        int movementFt = movementFt();
        Optional<Route> route = plan(target, rangeFt, true)
                .filter(walk -> walk.feet() > movementFt && worthADash(walk.destination(), enemies))
                .flatMap(Approach::route);
        if (route.isPresent() && api.dash()) {
            walk(route.get());
            return true;
        }
        return false;
    }

    /**
     * Whether a Dash that ends on {@code end} is worth the action. A creature that Dashes up to its opponents ends
     * its turn near them with no attack made, ahead of its own side, and is struck by all of them before anybody
     * else arrives: measured on the libraries, the side that Dashed whenever its action would otherwise go unused
     * lost more fights for it. So a creature Dashes only when the walk ends beyond the reach of every opponent that
     * can act: farther from each, as the crow flies, than that opponent's Speed and the reach of its strongest melee
     * attack together, so that none can walk up and strike it with a plain move. An opponent with no melee attack, an
     * archer with a sword at its side (it shoots and does not walk up), or one that cannot act, does not keep it from
     * Dashing. It is read off straight distances and asks the planner nothing.
     */
    private boolean worthADash(Cell end, List<Combatant> enemies) {
        Grid grid = api.grid();
        return enemies.stream().noneMatch(o -> Conditions.canAct(o) && walksUpAndStrikes(o, grid.distanceFt(end, o.position())));
    }

    /** Whether a plain move brings {@code opponent} within reach of a creature this many feet off, as the crow flies. */
    private static boolean walksUpAndStrikes(Combatant opponent, int distanceFt) {
        List<AttackProfile> melee = opponent.activeAttacks().stream().filter(a -> a.kind() == AttackKind.MELEE && a.isInHand()).toList();
        return Picks.firstMax(melee, AttackProfile::averageDamage)
                .filter(weapon -> distanceFt <= Conditions.effectiveSpeedFt(opponent) + weapon.reachFtOrDefault())
                .isPresent();
    }

    /**
     * The walk towards {@code target} that the creature makes, with its movement or with a Dash added to it; empty
     * when it stays where it is because it will not take what the only walk provokes.
     */
    private Optional<Approach> plan(Combatant target, int rangeFt, boolean dashing) {
        Ground here = groundTo(target, rangeFt);
        Reachable within = dashing ? here.dashing() : here.plain;
        return planned(here, within, dashing ? Optional.empty() : here.arrival(target, rangeFt), target, rangeFt);
    }

    /** The same on ground that is laid out, with the movement of {@code within}; {@code known} is the walk that arrives, if it was asked for before. */
    private Optional<Approach> planned(Ground here, Reachable within, Optional<Approach> known, Combatant target, int rangeFt) {
        Approach direct = known.orElseGet(() -> within.toward(target.position(), rangeFt));
        if (direct.exits() == 0 || (direct.arrives() && acceptable(direct, here.threats))) {
            return Optional.of(direct);
        }
        Approach safe = within.towardWithoutExits(target.position(), rangeFt);
        if (safe.route().isPresent() || direct.arrives()) {
            return Optional.of(safe);
        }
        return Optional.of(direct).filter(walk -> acceptable(walk, here.threats));
    }

    /**
     * The walk of a creature that means to help an ally with something it must be near for (a heal that is a touch, a
     * buff of short range): towards {@code ally} until within {@code rangeFt}, by the rule of {@link #closeIn}, with
     * two limits of its own.
     *
     * <p><b>The walk must be worth the help.</b> It is made only when what the creature expects to suffer on it
     * ({@link #exposure}) is less than {@code worth}; a walk that leaves no reach is expected to cost nothing and is
     * always worth it. Whoever asks says what the help is worth; {@link Double#POSITIVE_INFINITY} leaves the rule of
     * {@link #closeIn} alone to decide.
     *
     * <p><b>A turn that walked to help does not Dash.</b> The action step closes in on an opponent, and a creature
     * that could do nothing to it would otherwise Dash towards it: back along the walk it has just made for its ally,
     * and the same again next round. So once a creature has walked for an ally it takes no Dash that turn; it may
     * still attack or cast from where it stands.
     *
     * @param onlyIfItArrives make the walk only if it brings the creature within range this turn; otherwise a walk
     *     that gets it nearer is made as well
     * @return whether the creature is within range of the ally afterwards
     */
    boolean walkToHelp(Combatant ally, int rangeFt, double worth, boolean onlyIfItArrives) {
        if (inRange(ally, rangeFt)) {
            return true;
        }
        if (movementFt() < api.grid().cellFt()) {
            return false;
        }
        Ground here = groundTo(ally, rangeFt, walk -> harmOn(walk) < worth);
        Optional<Route> route = planned(here, here.plain, here.arrival(ally, rangeFt), ally, rangeFt)
                .filter(walk -> walk.arrives() || !onlyIfItArrives)
                .flatMap(Approach::route)
                .filter(steps -> exposure(api.self(), steps, here.threats, api.grid()) < worth);
        if (route.isEmpty()) {
            return false;
        }
        walk(route.get());
        walkedToHelp = true;
        return inRange(ally, rangeFt);
    }

    /**
     * Walk to the cell from which something is worth the most, by {@code worth}, of those the creature gets to with the movement it has without leaving
     * anybody's reach, the one with the best walk of equals. It stays where it is unless that is more than {@code fromHere}.
     */
    void walkToTheBest(ToDoubleFunction<Cell> worth, double fromHere) {
        if (movementFt() < api.grid().cellFt()) {
            return;
        }
        Cell here = api.self().position();
        double atLeast = fromHere + ROUNDING;
        ground().plain.toLeast(cell -> cell.equals(here) ? -atLeast : -worth.applyAsDouble(cell), true).route().ifPresent(this::walk);
    }

    /** Walk the route. A creature knocked down on the way stands up again at once if it can, and goes no further. */
    private void walk(Route route) {
        api.move(route);
        api.standUp();
        planAfresh();
    }

    /** What was laid out no longer holds: the creature stands elsewhere, or has the movement now that it had not before. */
    private void planAfresh() {
        laidOut = null;
        through = null;
        shutOff.clear();
        dashInSight = false;
    }

    /** The creature has another form, and so another Speed and other attacks: whom it can get at with them is worked out anew. */
    void afterAChangeOfForm() {
        planAfresh();
        attacked = null;
    }

    /**
     * The creature's action is spent, on a save action, on a spell or on breaking free of what held it: whom it can get at with
     * the movement it has now is worked out anew. It stands up if it lies Prone, and closes in on that creature.
     */
    void closeInAnew(Combatant preferred, int rangeFt, List<Combatant> enemies) {
        api.standUp();
        closeIn(weaponTargetAnew(preferred, rangeFt, enemies), rangeFt);
    }

    /** The movement the creature can walk with: none while it lies Prone, since it does not crawl. */
    private int movementFt() {
        return api.self().hasCondition(Condition.PRONE) ? 0 : api.resources().movementFt() + furtherFt;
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

    /** Whether the creature may take the Dash action now: the engine would let it, and it has not walked for an ally. */
    private boolean mayDash() {
        Combatant self = api.self();
        return !walkedToHelp && api.resources().action() && Conditions.canAct(self) && Conditions.effectiveSpeedFt(self) > 0
                && !self.hasCondition(Condition.PRONE);
    }

    /**
     * What is laid out from where the creature stands: for the Dash at once when the creature the turn has in mind
     * is already known to be out of reach of the movement left, else for the plain move, with the Dash laid out
     * only if it comes to be asked about.
     */
    private Ground ground() {
        if (laidOut != null && laidOut.harm != api.hurtfulGround()) {
            planAfresh();
        }
        if (laidOut == null) {
            laidOut = groundFrom(movementFt(), dashFt(), dashInSight);
        }
        return laidOut;
    }

    private int dashFt() {
        return mayDash() ? Conditions.effectiveSpeedFt(api.self()) : 0;
    }

    /** The ground as the creature would walk it: with what hurts closed to it, unless it does not mind. */
    private Ground groundFrom(int movementFt, int dashFt, boolean forADashAtOnce) {
        Map<Cell, Double> harm = api.hurtfulGround();
        Combatant self = api.self();
        boolean wary = !harm.isEmpty() && !harm.containsKey(self.position()) && self.hp() < 4 * SHRUGGED_OFF * shareTaken(self);
        Passage passage = wary ? api.passage().blocking(harm.keySet()) : api.passage();
        return new Ground(api, passage, wary, movementFt, dashFt, forADashAtOnce);
    }

    // ---- ground that hurts ----------------------------------------------------------------------

    /** The ground to plan a walk on that is to bring the creature within {@code rangeFt} of an opponent. */
    private Ground groundTo(Combatant target, int rangeFt) {
        return groundTo(target, rangeFt, walk -> paysAgainst(target, rangeFt, walk));
    }

    /**
     * The creature's own way, or the way through the ground that hurts when nothing else leads to the target and
     * {@code pays} says that walk is worth it.
     */
    private Ground groundTo(Combatant target, int rangeFt, Predicate<Approach> pays) {
        Ground own = ground();
        if (!own.wary || own.plain.arrive(target.position(), rangeFt).isPresent()
                || wayAcross(own, target, rangeFt).filter(pays).isEmpty()) {
            return own;
        }
        if (through == null) {
            through = new Ground(api, api.passage(), false, movementFt(), dashFt(), dashInSight);
        }
        return through;
    }

    private Optional<Approach> wayAcross(Ground own, Combatant target, int rangeFt) {
        for (Across known : shutOff) {
            if (known.target() == target && known.rangeFt() == rangeFt) {
                return known.walk();
            }
        }
        Optional<Approach> walk = atAnyDistance(own.passage, own.zones, target, rangeFt).isPresent()
                ? Optional.empty()
                : atAnyDistance(api.passage(), own.zones, target, rangeFt);
        shutOff.add(new Across(target, rangeFt, walk));
        return walk;
    }

    /** The walk that brings the creature within range of the target, however many turns it would take. */
    private Optional<Approach> atAnyDistance(Passage passage, List<Zone> zones, Combatant target, int rangeFt) {
        return Reachable.from(passage, api.self().position(), Integer.MAX_VALUE, zones).arrive(target.position(), rangeFt);
    }

    /**
     * Whether an opponent that ground that hurts shuts the creature off from is worth the walk through it: the creature can do
     * nothing from where it would else stand, or does more up close, less what the walk costs it.
     */
    private boolean paysAgainst(Combatant target, int rangeFt, Approach walk) {
        Grid grid = api.grid();
        Cell stays = ground().plain.toward(target.position(), rangeFt).destination();
        double fromAfar = TacticalPolicy.worthFrom(api, target, grid.distanceFt(stays, target.position()));
        return fromAfar <= 0
                || TacticalPolicy.worthFrom(api, target, grid.distanceFt(walk.destination(), target.position())) - harmOn(walk)
                        > fromAfar;
    }

    private double harmOn(Approach walk) {
        return walk.route().map(this::harmOn).orElse(0.0);
    }

    /** What the creature takes of the damage of ground that hurts, all of which is Piercing: 0 for one immune to it. */
    private static double shareTaken(Combatant self) {
        return switch (self.damageResponseFor(DamageType.PIERCING)) {
            case IMMUNE -> 0;
            case RESISTANT -> 0.5;
            default -> 1;
        };
    }

    /** The damage the ground is expected to do to a creature that walks this route. */
    private double harmOn(Route route) {
        Map<Cell, Double> harm = api.hurtfulGround();
        return shareTaken(api.self()) * route.cells().stream().skip(1).mapToDouble(cell -> harm.getOrDefault(cell, 0.0)).sum();
    }
}
