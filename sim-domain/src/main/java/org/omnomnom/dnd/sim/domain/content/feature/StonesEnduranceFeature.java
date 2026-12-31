package org.omnomnom.dnd.sim.domain.content.feature;

import java.util.Optional;
import java.util.Set;
import org.omnomnom.dnd.sim.domain.combat.Blunting;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.Feature;
import org.omnomnom.dnd.sim.domain.combat.ResourceIds;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.dice.Dice;

/**
 * Stone's Endurance (goliath). The SRD 5.2.1: "When you take damage, you can take a Reaction to roll 1d12. Add your
 * Constitution modifier to the number rolled and reduce the damage by that total." A number of times equal to the
 * Proficiency Bonus, back with a Long Rest. The goliath uses it where it is not wasted: the damage is at least what the roll
 * takes off on average, or would drop them. Not in the form of a Beast.
 */
public record StonesEnduranceFeature() implements Feature {

    /** The average of a d12, the half of it left out. */
    private static final int AVERAGE_ROLL = 6;

    @Override
    public String id() {
        return ResourceIds.GIANT_ANCESTRY;
    }

    @Override
    public Optional<Blunting> bluntsDamage(Combatant self, Combatant source, Set<DamageType> types, int coming) {
        if (self.activeForm() != null) {
            return Optional.empty();
        }
        int constitution = self.abilityMod(Ability.CON);
        boolean unwasted = coming >= AVERAGE_ROLL + constitution || coming >= self.hp() + self.tempHp();
        return unwasted && self.spendResource(ResourceIds.GIANT_ANCESTRY, 1)
                ? Optional.of(Blunting.by("Stone's Endurance", Dice.of(1, 12, constitution)))
                : Optional.empty();
    }
}
