package org.omnomnom.dnd.sim.domain.content.feature;

import org.omnomnom.dnd.sim.domain.combat.AttackProfile;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.Feature;
import org.omnomnom.dnd.sim.domain.combat.OnHitContext;
import org.omnomnom.dnd.sim.domain.content.equipment.WeaponInfo;

/**
 * The feat Savage Attacker. The seed: "Once per turn when you hit a target with a weapon, you can roll the weapon's damage dice
 * twice and use either roll against the target." The first such hit of a turn, anybody's turn, is the one: it does not wait for
 * a Critical Hit. A spell, an Unarmed Strike and the attack of a Beast's form are no weapon.
 */
public final class SavageAttackerFeature implements Feature {

    private boolean usedThisTurn;

    @Override
    public String id() {
        return "savage-attacker";
    }

    @Override
    public void onAnyTurnStart() {
        usedThisTurn = false;
    }

    @Override
    public boolean rollsWeaponDiceTwice(OnHitContext hit) {
        if (usedThisTurn || !isAWeapon(hit.self(), hit.weapon())) {
            return false;
        }
        usedThisTurn = true;
        return true;
    }

    private static boolean isAWeapon(Combatant owner, AttackProfile attack) {
        return attack.wielding() != null && !attack.isASpell() && !WeaponInfo.UNARMED_STRIKE.equals(attack.name())
                && owner.activeForm() == null;
    }
}
