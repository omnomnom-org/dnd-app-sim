package org.omnomnom.dnd.sim.domain.content.feature;

import org.omnomnom.dnd.sim.domain.combat.AttackProfile;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.Feature;
import org.omnomnom.dnd.sim.domain.combat.OutgoingAttackMods;

/**
 * Reckless Attack: advantage "on attack rolls using Strength", in the hand and thrown, and advantage to attackers until the
 * owner's next turn, or until the fight is over: an hour's rest is longer than a round. Taken whenever the owner attacks
 * with Strength (the AI does not decide), as upstream.
 */
public final class RecklessAttackFeature implements Feature {

    private boolean activeUntilNextTurn;

    @Override
    public String id() {
        return "reckless-attack";
    }

    @Override
    public void onTurnStart(Combatant self) {
        // The window ("until the start of your next turn") closes as the turn begins.
        activeUntilNextTurn = false;
    }

    @Override
    public void onFightOver(Combatant self) {
        activeUntilNextTurn = false;
    }

    @Override
    public OutgoingAttackMods outgoingAttack(Combatant self, Combatant target, AttackProfile weapon) {
        if (!weapon.usesStrength()) {
            return OutgoingAttackMods.NONE;
        }
        activeUntilNextTurn = true; // attacking recklessly
        return new OutgoingAttackMods(true, false, 0);
    }

    @Override
    public boolean grantsAttackersAdvantage(Combatant self) {
        return activeUntilNextTurn;
    }
}
