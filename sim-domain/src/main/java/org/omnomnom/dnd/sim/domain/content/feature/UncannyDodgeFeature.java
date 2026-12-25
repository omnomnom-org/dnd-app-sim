package org.omnomnom.dnd.sim.domain.content.feature;

import java.util.Optional;
import java.util.Set;
import org.omnomnom.dnd.sim.domain.combat.Blunting;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.Conditions;
import org.omnomnom.dnd.sim.domain.combat.Feature;
import org.omnomnom.dnd.sim.domain.core.DamageType;

/**
 * Uncanny Dodge (rogue, level 5). The seed: "When an attacker that you can see hits you with an attack roll, you can take a
 * Reaction to halve the attack's damage against you (round down)." The rogue dodges the first hit of a round, whatever it is
 * worth, and has no opportunity attack until its next turn.
 */
public record UncannyDodgeFeature() implements Feature {

    private static final Optional<Blunting> DODGES = Optional.of(Blunting.halving("Uncanny Dodge"));

    @Override
    public String id() {
        return "uncanny-dodge";
    }

    @Override
    public Optional<Blunting> bluntsHit(Combatant self, Combatant attacker, Set<DamageType> types) {
        return Conditions.sees(self, attacker) ? DODGES : Optional.empty();
    }
}
