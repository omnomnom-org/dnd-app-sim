package org.omnomnom.dnd.sim.domain.content.feature;

import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.Conditions;
import org.omnomnom.dnd.sim.domain.combat.Feature;
import org.omnomnom.dnd.sim.domain.core.Ability;

/**
 * Evasion (rogue and monk, level 7). The seed: "When you're subjected to an effect that allows you to make a Dexterity saving
 * throw to take only half damage, you instead take no damage if you succeed on the saving throw and only half damage if you fail.
 * You can't use this feature if you have the Incapacitated condition." So the rogue's; the monk's ends "You don't benefit from this
 * feature if you have the Incapacitated condition", which is the same rule.
 */
public record EvasionFeature() implements Feature {

    @Override
    public String id() {
        return "evasion";
    }

    @Override
    public boolean evades(Combatant self, Ability save) {
        return save == Ability.DEX && Conditions.canAct(self);
    }
}
