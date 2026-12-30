package org.omnomnom.dnd.sim.domain.content.feature;

import java.util.Optional;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.EffectSpec;
import org.omnomnom.dnd.sim.domain.combat.Ending;
import org.omnomnom.dnd.sim.domain.combat.Feature;
import org.omnomnom.dnd.sim.domain.combat.Limits;

/**
 * Studied Attacks (fighter, level 13). The seed: "If you make an attack roll against a creature and miss, you have Advantage on your
 * next attack roll against that creature before the end of your next turn."
 */
public record StudiedAttacksFeature() implements Feature {

    @Override
    public String id() {
        return "studied-attacks";
    }

    @Override
    public Optional<EffectSpec> onMiss(Combatant self) {
        return Optional.of(EffectSpec.of(self.id(), id(), Ending.endOfTurnOf(self.id()))
                .limiting(Limits.NONE.withNextAttack(Limits.NextAttack.FROM_ITS_SOURCE_WITH_ADVANTAGE)));
    }
}
