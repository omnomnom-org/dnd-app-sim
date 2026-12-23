package org.omnomnom.dnd.sim.domain.content.feature;

import org.omnomnom.dnd.sim.domain.combat.AttackKind;
import org.omnomnom.dnd.sim.domain.combat.AttackProfile;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.Feature;

/**
 * The Great Weapon Fighting style. The seed's text: "When you roll damage for an attack you make with a Melee weapon
 * that you are holding with two hands, you can treat any 1 or 2 on a damage die as a 3. The weapon must have the
 * Two-Handed or Versatile property to gain this benefit."
 *
 * <p>A build has the feature only while it holds such a weapon in two hands, so the feature itself asks only that the
 * attack is a melee attack. The floor is applied to the weapon's own damage dice (doubled on a critical hit), not to
 * dice other features add to the hit: the narrower of the two readings the sentence allows.
 */
public final class GreatWeaponFightingFeature implements Feature {

    private static final int LOWEST_FACE = 3;

    @Override
    public String id() {
        return "great-weapon-fighting";
    }

    @Override
    public int minimumWeaponDamageDie(Combatant self, AttackProfile weapon) {
        return weapon.kind() == AttackKind.MELEE ? LOWEST_FACE : 1;
    }
}
