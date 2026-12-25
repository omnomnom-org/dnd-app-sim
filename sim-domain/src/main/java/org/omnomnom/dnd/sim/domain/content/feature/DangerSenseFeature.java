package org.omnomnom.dnd.sim.domain.content.feature;

import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.Conditions;
import org.omnomnom.dnd.sim.domain.combat.Feature;
import org.omnomnom.dnd.sim.domain.combat.SavingThrow;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.dice.Circumstances;

/**
 * Danger Sense (barbarian, level 2). The seed: "You have Advantage on Dexterity saving throws unless you have the Incapacitated
 * condition."
 */
public record DangerSenseFeature() implements Feature {

    @Override
    public String id() {
        return "danger-sense";
    }

    @Override
    public Circumstances incomingSave(Combatant self, SavingThrow save) {
        return Circumstances.advantageIf(save.ability() == Ability.DEX && Conditions.canAct(self));
    }
}
