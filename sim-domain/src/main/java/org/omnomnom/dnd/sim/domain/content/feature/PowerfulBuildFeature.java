package org.omnomnom.dnd.sim.domain.content.feature;

import org.omnomnom.dnd.sim.domain.combat.Feature;

/**
 * Powerful Build (goliath). The SRD 5.2.1: "You have Advantage on any ability check you make to end the Grappled condition."
 * Which check has it, {@code Combatant.advantageOnGrips} says: none that is made in the form of a Beast.
 */
public record PowerfulBuildFeature() implements Feature {

    @Override
    public String id() {
        return "powerful-build";
    }

    @Override
    public boolean advantageOnGrips() {
        return true;
    }
}
