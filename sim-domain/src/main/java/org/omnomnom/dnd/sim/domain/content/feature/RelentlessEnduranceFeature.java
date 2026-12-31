package org.omnomnom.dnd.sim.domain.content.feature;

import java.util.Optional;
import java.util.Set;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.Feature;
import org.omnomnom.dnd.sim.domain.combat.LastStand;
import org.omnomnom.dnd.sim.domain.combat.ResourceIds;
import org.omnomnom.dnd.sim.domain.core.DamageType;

/**
 * Relentless Endurance (orc). The SRD 5.2.1: "When you are reduced to 0 Hit Points but not killed outright, you can drop to 1
 * Hit Point instead. Once you use this trait, you can't do so again until you finish a Long Rest." The orc uses it the first
 * time it can, and not in the form of a Beast.
 */
public record RelentlessEnduranceFeature() implements Feature {

    /** What the log calls it. */
    public static final String NAME = "Relentless Endurance";

    @Override
    public String id() {
        return ResourceIds.RELENTLESS_ENDURANCE;
    }

    @Override
    public Optional<LastStand> saveAgainstDropping(Combatant self, int dealt, Set<DamageType> types, boolean critical) {
        return self.activeForm() == null && !LastStand.diesOutright(self, dealt, types)
                && self.spendResource(ResourceIds.RELENTLESS_ENDURANCE, 1)
                        ? Optional.of(LastStand.unfailing(NAME, 1))
                        : Optional.empty();
    }
}
