package org.omnomnom.dnd.sim.domain.content.feature;

import java.util.Optional;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.Feature;
import org.omnomnom.dnd.sim.domain.combat.ResourceIds;
import org.omnomnom.dnd.sim.domain.combat.SaveReroll;

/**
 * Indomitable (fighter, level 9). The seed: "If you fail a saving throw, you can reroll it with a bonus equal to your Fighter level.
 * You must use the new roll, and you can't use this feature again until you finish a Long Rest. You can use this feature twice
 * before a Long Rest starting at level 13 and three times before a Long Rest starting at level 17."
 *
 * @param level the fighter's level
 */
public record IndomitableFeature(int level) implements Feature {

    @Override
    public String id() {
        return ResourceIds.INDOMITABLE;
    }

    @Override
    public int rerollsLeft(Combatant self) {
        return self.resourceCount(ResourceIds.INDOMITABLE);
    }

    @Override
    public Optional<SaveReroll> rerollFailedSave(Combatant self) {
        return self.spendResource(ResourceIds.INDOMITABLE, 1) ? Optional.of(new SaveReroll("Indomitable", level)) : Optional.empty();
    }
}
