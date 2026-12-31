package org.omnomnom.dnd.sim.domain.content.feature;

import org.omnomnom.dnd.sim.domain.combat.Feature;

/**
 * Luck (halfling). The SRD 5.2.1: "When you roll a 1 on the d20 of a D20 Test, you can reroll the die, and you must use the new
 * roll." Which roll has it, {@code Combatant.rerollsOnes} says: none that is made in the form of a Beast.
 */
public record LuckFeature() implements Feature {

    @Override
    public String id() {
        return "luck";
    }

    @Override
    public boolean rerollsOnes() {
        return true;
    }
}
