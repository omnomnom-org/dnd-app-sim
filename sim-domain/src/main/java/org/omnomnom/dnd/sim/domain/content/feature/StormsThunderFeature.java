package org.omnomnom.dnd.sim.domain.content.feature;

import java.util.Optional;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.Feature;
import org.omnomnom.dnd.sim.domain.combat.ResourceIds;
import org.omnomnom.dnd.sim.domain.combat.StrikeBack;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.dice.Dice;

/**
 * Storm's Thunder (goliath). The SRD 5.2.1: "When you take damage from a creature within 60 feet of you, you can take a
 * Reaction to deal 1d8 Thunder damage to that creature." A number of times equal to the Proficiency Bonus, back with a Long
 * Rest. The goliath uses it at the first such damage for which they have a Reaction, against a creature that Thunder hurts.
 * Not in the form of a Beast.
 */
public record StormsThunderFeature() implements Feature {

    private static final int RANGE_FT = 60;

    @Override
    public String id() {
        return ResourceIds.GIANT_ANCESTRY;
    }

    @Override
    public Optional<StrikeBack> strikesBack(Combatant self, Combatant source, int distanceFt) {
        boolean strikes = self.activeForm() == null && distanceFt <= RANGE_FT && !source.isUnhurtBy(DamageType.THUNDER)
                && self.spendResource(ResourceIds.GIANT_ANCESTRY, 1);
        return strikes
                ? Optional.of(StrikeBack.unsaved("Storm's Thunder", Dice.of(1, 8), DamageType.THUNDER))
                : Optional.empty();
    }
}
