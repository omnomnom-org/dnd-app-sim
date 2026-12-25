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
 * ({@link TurnApi#wakingGivesATurn}).
 */
final class WakingTactics {

    /** How near a creature has to be to wake another. */
    private static final int REACH_FT = 5;

    /** An ally that waking gives a turn, and what it is expected to do with it. */
    private record Sleeper(Combatant ally, double worth, int distanceFt) {

        static Sleeper of(Combatant ally, Combatant self) {
            return new Sleeper(ally, TacticalPolicy.threatOf(ally), GridMath.distanceFt(self.position(), ally.position()));
        }
    }

    private WakingTactics() {}

    /**
     * Wake the ally that is worth most, the nearest of equals, if it is worth at least as much as {@code ownAction}. The creature
     * walks to one that is not beside it when the walk brings it there this turn and is expected to cost it nothing, or less than
     * what it gains ({@link MovementTactics#walkToHelp}); else the next one is asked about. Returns whether the action went to it.
     *
     * @param ownAction what the creature's own action is expected to do; asked for only when somebody can be woken
     */
    static boolean wokeAnAlly(TurnApi api, MovementTactics moves, DoubleSupplier ownAction) {
        List<Combatant> asleep = api.allies().stream().filter(api::wakingGivesATurn).toList();
        if (asleep.isEmpty()) {
            return false;
        }
        double own = Math.max(0, ownAction.getAsDouble());
        List<Sleeper> worthIt = asleep.stream()
                .map(ally -> Sleeper.of(ally, api.self()))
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
}
