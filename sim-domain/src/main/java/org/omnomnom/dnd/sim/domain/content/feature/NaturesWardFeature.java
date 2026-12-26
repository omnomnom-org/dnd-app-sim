package org.omnomnom.dnd.sim.domain.content.feature;

import java.util.Set;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.Feature;
import org.omnomnom.dnd.sim.domain.core.Condition;

/**
 * Nature's Ward (Druid of the Circle of the Land, level 10+). The seed: "You are immune to the Poisoned condition, and you have Resistance
 * to a damage type associated with your current land choice". The Resistance is not played. A druid in the form of a Beast keeps it, as it
 * keeps its other class features.
 */
public final class NaturesWardFeature implements Feature {

    private static final Set<Condition> POISON = Set.of(Condition.POISONED);

    @Override
    public String id() {
        return "natures-ward";
    }

    @Override
    public Set<Condition> wards(Combatant self) {
        return POISON;
    }
}
