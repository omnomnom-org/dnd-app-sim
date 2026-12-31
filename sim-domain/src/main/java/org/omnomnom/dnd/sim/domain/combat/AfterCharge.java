package org.omnomnom.dnd.sim.domain.combat;

import org.omnomnom.dnd.sim.domain.dice.Advantage;

/**
 * "If ... the boar moved 20+ feet straight toward it immediately before the hit": the attack is the creature's first since it
 * walked, on its own turn, and at least the last {@code feet} of the walk brought it nearer to the target with each step.
 */
public record AfterCharge(int feet) implements HitWhen {

    public AfterCharge {
        if (feet < 1) {
            throw new IllegalArgumentException("a charge is a walk of some feet: " + feet);
        }
    }

    boolean holds(AttackSituation situation) {
        return situation.chargedFt() >= feet;
    }

    @Override
    public boolean holds(Combatant self, Combatant target, AttackSituation situation, Advantage rolled) {
        return holds(situation);
    }
}
