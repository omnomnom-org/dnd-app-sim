package org.omnomnom.dnd.sim.domain.content.feature;

import java.util.Collections;
import java.util.Set;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.Feature;
import org.omnomnom.dnd.sim.domain.combat.SavingThrow;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.dice.Circumstances;

/**
 * Advantage that a species gives on saving throws: against an effect that applies one of some conditions (Dwarven Resilience,
 * Fey Ancestry, Brave), or on every save of some abilities (Gnomish Cunning). The trait lies idle in the form of a Beast.
 *
 * @param id the trait's
 * @param against the conditions; empty for none
 * @param abilities the abilities whose saves all have Advantage; empty for none
 */
public record SaveAdvantageFeature(String id, Set<Condition> against, Set<Ability> abilities) implements Feature {

    public SaveAdvantageFeature {
        against = Set.copyOf(against);
        abilities = Set.copyOf(abilities);
    }

    @Override
    public Circumstances incomingSave(Combatant self, SavingThrow save) {
        return Circumstances.advantageIf(self.activeForm() == null
                && (abilities.contains(save.ability()) || !Collections.disjoint(against, save.conditionsAtStake())));
    }
}
