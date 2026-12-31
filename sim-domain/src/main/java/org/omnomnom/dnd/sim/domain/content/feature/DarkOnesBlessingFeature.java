package org.omnomnom.dnd.sim.domain.content.feature;

import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.Feature;
import org.omnomnom.dnd.sim.domain.core.Ability;

/**
 * Dark One's Blessing (Fiend Warlock): when the warlock reduces an enemy to 0 HP it gains temporary Hit Points equal to
 * its Charisma modifier plus its Warlock level.
 */
public final class DarkOnesBlessingFeature implements Feature {

    private final int warlockLevel;

    /** @param warlockLevel the hero's levels as a warlock */
    public DarkOnesBlessingFeature(int warlockLevel) {
        this.warlockLevel = warlockLevel;
    }

    @Override
    public String id() {
        return "dark-ones-blessing";
    }

    @Override
    public void onKill(Combatant self, Combatant victim) {
        self.grantTempHp(Math.max(1, self.abilityMod(Ability.CHA) + warlockLevel));
    }
}
