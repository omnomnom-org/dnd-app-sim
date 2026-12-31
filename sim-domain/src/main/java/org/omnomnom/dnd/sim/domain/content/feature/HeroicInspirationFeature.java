package org.omnomnom.dnd.sim.domain.content.feature;

import java.util.Optional;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.Feature;
import org.omnomnom.dnd.sim.domain.combat.ResourceIds;
import org.omnomnom.dnd.sim.domain.combat.SaveReroll;

/**
 * Resourceful (human). The SRD 5.2.1: "You gain Heroic Inspiration whenever you finish a Long Rest", and "If you have Heroic
 * Inspiration, you can expend it to reroll any die immediately after rolling it, and you must use the new roll." Played for a
 * failed saving throw, when it is worth a reroll by the rule of the class's own, and from the second round for a weapon attack
 * that misses and is the last of its turn; not for a spell's attack or a die of damage. Of a roll with Advantage or
 * Disadvantage one die is rolled again, and it is kept where one die cannot help. Not in the form of a Beast.
 */
public record HeroicInspirationFeature() implements Feature {

    private static final String NAME = "Heroic Inspiration";

    @Override
    public String id() {
        return ResourceIds.HEROIC_INSPIRATION;
    }

    @Override
    public boolean rerollsOneDie() {
        return true;
    }

    @Override
    public int rerollsLeft(Combatant self) {
        return self.activeForm() == null ? self.resourceCount(ResourceIds.HEROIC_INSPIRATION) : 0;
    }

    @Override
    public Optional<String> rerollsAMiss(Combatant self) {
        return self.activeForm() == null && self.spendResource(ResourceIds.HEROIC_INSPIRATION, 1)
                ? Optional.of(NAME)
                : Optional.empty();
    }

    @Override
    public Optional<SaveReroll> rerollFailedSave(Combatant self) {
        return self.activeForm() == null && self.spendResource(ResourceIds.HEROIC_INSPIRATION, 1)
                ? Optional.of(new SaveReroll(NAME, 0))
                : Optional.empty();
    }
}
