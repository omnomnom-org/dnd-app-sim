package org.omnomnom.dnd.sim.domain.ai;

import java.util.Comparator;
import java.util.List;
import java.util.function.DoubleSupplier;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.TurnApi;
import org.omnomnom.dnd.sim.domain.grid.GridMath;

/**
 * When the shared policy spends a creature's action on freeing an ally of what that ends: a dragon's Sleep Breath, a Hypnotic
 * Pattern. A hero does it for a hero, and a monster for a monster.
 *
 * <p>The ally has to be worth at least as much in one turn as what the creature's own action is expected to do. That ally goes on
 * acting after it, so between two equals waking gains; but what else would end the effect later, and when, nobody knows, so only
 * the next turn is counted. An ally that has its next turn anyway, or loses it to something else as well, is left as it is
 * ({@link TurnApi#wakingGivesATurn}), and so is the last that a caster holds while it could cast its spell once more
 * ({@link #bringsItBack}).
 */
final class WakingTactics {

    /** How near a creature has to be to wake another. */
    private static final int REACH_FT = 5;

    /**
     * An ally that waking gives a turn, and what it is expected to do with it to the foe that the creature itself would go for: with its
     * attacks or its spells, or with the best of its own save actions ({@link SaveActionTactics#feared}), a breath above all, if that is
     * more. One that the foe has charmed does nothing to it.
     */
    private record Sleeper(Combatant ally, double worth, int distanceFt) {

        static Sleeper of(TurnApi api, Combatant ally, Combatant foe) {
            double breath = ally.isCharmedBy(foe) ? 0 : SaveActionTactics.feared(api, ally);
            return new Sleeper(ally, Math.max(TacticalPolicy.expectedTurnAt(foe, ally), breath), GridMath.distanceFt(api.self().position(), ally.position()));
        }
    }

    private WakingTactics() {}

    /**
     * Wake the ally that is worth most, the nearest of equals, if it is worth at least as much as {@code ownAction}. The creature
     * walks to one that is not beside it when the walk brings it there this turn and is expected to cost it nothing, or less than
     * what it gains ({@link MovementTactics#walkToHelp}); else the next one is asked about. Returns whether the action went to it.
     *
     * @param foe whom the creature itself would go for
     * @param ownAction what the creature's own action is expected to do; asked for only when somebody can be woken
     */
    static boolean wokeAnAlly(TurnApi api, MovementTactics moves, Combatant foe, DoubleSupplier ownAction) {
        List<Combatant> asleep = api.allies().stream().filter(api::wakingGivesATurn).filter(ally -> !bringsItBack(api, ally)).toList();
        if (asleep.isEmpty()) {
            return false;
        }
        double own = Math.max(0, ownAction.getAsDouble());
        List<Sleeper> worthIt = asleep.stream()
                .map(ally -> Sleeper.of(api, ally, foe))
                .filter(sleeper -> sleeper.worth() >= own)
                .sorted(Comparator.comparingDouble(Sleeper::worth).reversed().thenComparingInt(Sleeper::distanceFt))
                .toList();
        for (Sleeper sleeper : worthIt) {
            if (moves.walkToHelp(sleeper.ally(), REACH_FT, sleeper.worth() - own, true) && api.wake(sleeper.ally())) {
                return true;
            }
        }
        return false;
    }

    /**
     * Whether waking {@code ally} would only bring on the spell that keeps it asleep once more, on everybody: the ally is the last
     * that its caster holds, so that waking it ends the caster's concentration, and the caster has a slot left for the spell. It makes
     * no difference who acts first: an ally that acts before the caster gains one turn by it, and the caster has the choice of whom
     * to put to sleep back. How many slots a caster has left is known to everybody.
     */
    private static boolean bringsItBack(TurnApi api, Combatant ally) {
        return api.enemies().stream()
                .filter(ally::isKeptAsleepBy)
                .filter(caster -> api.allies().stream().noneMatch(other -> other != ally && other.isKeptAsleepBy(caster)))
                .anyMatch(WakingTactics::canCastItAgain);
    }

    /** Whether the caster has a slot left for the spell that it concentrates on. */
    private static boolean canCastItAgain(Combatant caster) {
        return caster.spells().stream()
                .filter(spell -> spell.id().equals(caster.concentratingOn()))
                .anyMatch(spell -> caster.availableSlotLevels().stream().anyMatch(slot -> slot >= spell.level()));
    }
}
