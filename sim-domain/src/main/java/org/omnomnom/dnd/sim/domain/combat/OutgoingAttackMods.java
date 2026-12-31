package org.omnomnom.dnd.sim.domain.combat;

import org.omnomnom.dnd.sim.domain.dice.Advantage;
import org.omnomnom.dnd.sim.domain.dice.Circumstances;

/** Modifiers a feature contributes to its owner's outgoing attack roll, or all of its features and the attack itself together. */
public record OutgoingAttackMods(boolean advantage, boolean disadvantage, int toHit) {

    public static final OutgoingAttackMods NONE = new OutgoingAttackMods(false, false, 0);

    /**
     * What the attack brings of itself ("with Advantage if the target doesn't have all its Hit Points"), what the
     * attacker's features do (Reckless Attack, Pack Tactics), and any flat to-hit bonus.
     */
    static OutgoingAttackMods of(Combatant self, Combatant target, AttackProfile profile, AttackSituation situation) {
        boolean hasAdvantage = profile.advantageWhen() != null && profile.advantageWhen().holds(self, target, situation, Advantage.NORMAL);
        boolean hasDisadvantage = false;
        int toHit = 0;
        for (Feature f : self.features()) {
            OutgoingAttackMods mods = f.outgoingAttack(self, target, profile, situation);
            hasAdvantage |= mods.advantage();
            hasDisadvantage |= mods.disadvantage();
            toHit += mods.toHit();
        }
        return new OutgoingAttackMods(hasAdvantage, hasDisadvantage, toHit);
    }

    Circumstances circumstances() {
        return new Circumstances(advantage, disadvantage);
    }
}
