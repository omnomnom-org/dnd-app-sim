package org.omnomnom.dnd.sim.domain.ai;

import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.Conditions;
import org.omnomnom.dnd.sim.domain.combat.SpecialMove;
import org.omnomnom.dnd.sim.domain.combat.TurnApi;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.grid.GridMath;
import org.omnomnom.dnd.sim.domain.grid.Landing;

/**
 * When the shared policy makes a creature's {@link SpecialMove}s, and when it Dashes for a Bonus Action.
 *
 * <p><b>A charge or a teleport</b> is for a turn on which the creature could attack nobody by walking ({@link #comeWithin}): no
 * opponent is in hand, as {@link MovementTactics#weaponTarget} has it. A creature that can walk up to somebody else attacks that
 * one and keeps the move. A charge is made whether or not it then brings anybody in reach, as long as it makes the walk longer. A teleport is made only to a cell
 * from which it does; a hero's (Cloud's Jaunt, Misty Step) also to one from which its walk then does, and a hero jumps only
 * while no friend of it stands or one is beside an opponent already: ahead of them it would be alone with everybody. One that costs the action leaves no attack this turn; the creature then stands where the next turn needs
 * it.
 *
 * <p><b>A Dash for a Bonus Action</b> (a monk's, a rogue's, a vampire spawn's, an orc's) is for the same turn, by a creature that
 * has no friend standing, and only if it then gets to attack somebody. An orc's also gives Temporary Hit Points and is taken for
 * those at the end of a turn ({@link TacticalPolicy}).
 *
 * <p><b>A rampage</b> is made whenever it may be ({@link #rampage}), after the action, on the best-scored opponent that is in
 * reach or that its own walk brings in reach. That walk is held to what any other is: a creature does not take more on it than
 * it tolerates.
 *
 * <p>What it does not do: charge or teleport to a better target than the one it can walk to, away from anybody or out of a hold
 * that leaves it somebody to attack; walk first and teleport then, or put a monster's walk and teleport together at all; or save a limited one for later. A use
 * of a save action does not wait for it either: the creature closes in for a breath on foot.
 */
final class SpecialMoveTactics {

    private static final int BESIDE_FT = 5;

    private SpecialMoveTactics() {}

    /**
     * Whom the creature attacks this turn with a routine or a weapon that needs it within {@code rangeFt}:
     * {@link MovementTactics#weaponTarget}, worked out again when that is nobody it can attack and a charge, a teleport or a Dash for
     * its Bonus Action has changed what it can.
     */
    static Combatant comeWithin(
            TurnApi api, MovementTactics moves, Combatant preferred, int rangeFt, List<Combatant> enemies, TacticsWeights weights) {
        Combatant target = moves.weaponTarget(preferred, rangeFt, enemies);
        List<SpecialMove> ready = api.availableMoves();
        boolean mayHurry = mayHurry(api);
        if (ready.isEmpty() && !mayHurry || moves.reachesThisTurn(target, rangeFt)) {
            return target;
        }
        Comparator<Combatant> bestFirst = Comparator.comparingDouble(e -> -TacticalPolicy.scoreTarget(api, e, weights));
        List<Combatant> targets = Stream.concat(Stream.of(target), enemies.stream().filter(e -> e != target).sorted(bestFirst)).toList();
        boolean moved = ready.stream().anyMatch(move -> switch (move) {
            case SpecialMove.Charge charge ->
                    moves.walksFartherWith(charge.feet(Conditions.effectiveSpeedFt(api.self())), target, rangeFt, enemies) && api.charge(charge);
            case SpecialMove.Teleport teleport -> targets.stream().anyMatch(near -> teleports(api, moves, teleport, near, rangeFt));
            case SpecialMove.Rampage rampage -> false;
        });
        if (moved) {
            return moves.weaponTargetAnew(preferred, rangeFt, enemies);
        }
        return mayHurry && moves.dashesToAttack(rangeFt, enemies) ? moves.weaponTarget(preferred, rangeFt, enemies) : target;
    }

    /**
     * Whether the creature would Dash for its Bonus Action to get at somebody: it can, and no friend of it stands. One with friends
     * goes at their pace: ahead of them it would be alone with everybody.
     */
    private static boolean mayHurry(TurnApi api) {
        return api.resources().bonus() && api.allies().isEmpty()
                && api.self().features().stream().anyMatch(f -> f.dashesForABonusAction(api.self()));
    }

    /** Whether no friend stands, or one is within 5 feet of an opponent already. */
    private static boolean jumpsNobodyAhead(TurnApi api) {
        return api.allies().isEmpty() || api.allies().stream().anyMatch(friend -> api.enemies().stream()
                .anyMatch(foe -> GridMath.distanceFt(friend.position(), foe.position(), api.grid().cellFt()) <= BESIDE_FT));
    }

    /**
     * Teleport to the nearest cell from which {@code target} is within {@code rangeFt}, if there is one and the engine allows it.
     * One that {@link SpecialMove.Teleport#walksOn walks on} also jumps, where there is no such cell, to the nearest one from which
     * the movement left still gets there.
     */
    private static boolean teleports(
            TurnApi api, MovementTactics moves, SpecialMove.Teleport teleport, Combatant target, int rangeFt) {
        if (teleport.walksOn() && !jumpsNobodyAhead(api)) {
            return false;
        }
        Cell from = api.self().position();
        Optional<Cell> landing = Landing.nearest(api.passage(), from, teleport.rangeFt(), target.position(), rangeFt)
                .or(() -> teleport.walksOn() ? moves.landingToWalkFrom(teleport.rangeFt(), target, rangeFt) : Optional.empty());
        return landing.isPresent() && api.teleport(teleport, landing.get());
    }

    /** After the action: a rampage, if an attack of the turn has made it one the creature may go on. */
    static void rampage(TurnApi api, MovementTactics moves) {
        if (!api.resources().bonus() || !api.resources().hurtTheBloodied()) {
            return;
        }
        for (SpecialMove move : api.availableMoves()) {
            if (move instanceof SpecialMove.Rampage rampage) {
                moves.attackableWith(Conditions.effectiveSpeedFt(api.self()) / 2, rampage.attack().reachFtOrDefault(),
                                TacticalPolicy.worthAttacking(api.enemies()))
                        .ifPresent(attackable -> api.rampage(rampage, attackable.target(), attackable.walk()));
            }
        }
    }
}
