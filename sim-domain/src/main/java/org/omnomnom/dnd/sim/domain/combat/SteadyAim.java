package org.omnomnom.dnd.sim.domain.combat;

import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;

/**
 * Steady Aim (Rogue). The seed: "As a Bonus Action, you give yourself Advantage on your next attack roll on the current turn.
 * You can use this feature only if you haven't moved during this turn, and after you use it, your Speed is 0 until the end of
 * the current turn." The Advantage and the Speed are two effects on the creature itself that end with the turn; the Advantage
 * is used up by the attack roll if one is made before.
 */
final class SteadyAim {

    /** What it is called in the log, and the name of its effects. */
    private static final String NAME = "Steady Aim";

    private SteadyAim() {}

    /** Take aim, if the creature has the feature, its Bonus Action and has not moved this turn; else change nothing. */
    static boolean take(Combatant self, TurnResources turn, Effects effects, FightContext ctx) {
        if (!turn.bonus || turn.moved() || self.features().stream().noneMatch(Feature::steadyAim)) {
            return false;
        }
        turn.spendBonus();
        ctx.log(new CombatEvent.AbilityUse(self.id(), NAME, SaveAction.Cost.BONUS_ACTION.code(), 0, 0));
        EffectSpec untilTheTurnEnds = EffectSpec.of(self.id(), NAME, Ending.END_OF_THIS_TURN);
        effects.apply(self, untilTheTurnEnds.limiting(Limits.NONE.withNextAttack(Limits.NextAttack.OWN_WITH_ADVANTAGE)));
        effects.apply(self, untilTheTurnEnds.limiting(Limits.NONE.withSpeed(Limits.Speed.ZERO)));
        turn.spendMovement(turn.movementFt());
        return true;
    }
}
