package org.omnomnom.dnd.sim.domain.content.feature;

import java.util.Collections;
import java.util.EnumSet;
import java.util.Optional;
import java.util.Set;
import org.omnomnom.dnd.sim.domain.combat.Blunting;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.Feature;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.dice.Dice;

/**
 * Deflect Attacks (monk, level 3). The seed: "When an attack roll hits you and its damage includes Bludgeoning, Piercing, or
 * Slashing damage, you can take a Reaction to reduce the attack's total damage against you. The reduction equals 1d10 plus your
 * Dexterity modifier and Monk level." And from level 13, Deflect Energy: "You can now use your Deflect Attacks feature against
 * attacks that deal any damage type". The monk deflects the first such hit of a round. That it has to see the attacker the text
 * does not say. Not played: at 0 damage it could send the attack on to another creature for 1 Focus Point.
 *
 * @param level the monk's level
 * @param anyType it has Deflect Energy
 */
public record DeflectAttacksFeature(int level, boolean anyType) implements Feature {

    private static final Set<DamageType> OF_A_WEAPON =
            Collections.unmodifiableSet(EnumSet.of(DamageType.BLUDGEONING, DamageType.PIERCING, DamageType.SLASHING));

    @Override
    public String id() {
        return "deflect";
    }

    @Override
    public Optional<Blunting> bluntsHit(Combatant self, Combatant attacker, Set<DamageType> types) {
        return anyType || !Collections.disjoint(types, OF_A_WEAPON)
                ? Optional.of(Blunting.by("Deflect Attacks", Dice.of(1, 10, self.abilityMod(Ability.DEX) + level)))
                : Optional.empty();
    }
}
