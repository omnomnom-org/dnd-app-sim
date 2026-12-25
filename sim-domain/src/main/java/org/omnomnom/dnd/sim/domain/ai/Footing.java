package org.omnomnom.dnd.sim.domain.ai;

import org.omnomnom.dnd.sim.domain.combat.AttackKind;
import org.omnomnom.dnd.sim.domain.combat.AttackProfile;
import org.omnomnom.dnd.sim.domain.combat.AttackWhen;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.TurnApi;

/**
 * What the attacks of a creature are worth where it stands now, when it chooses among them. A ranged attack made with an
 * enemy at arm's length has Disadvantage ({@link TurnApi#isBeset}): two rolls that must both hit. So it counts for its usual
 * value times the policy's assumed chance to hit, and a blade a little weaker than the bow is the better choice. One rule
 * for heroes and monsters, for weapons, for the options of a stat block's routine and for cantrips with an attack roll. A
 * levelled spell is not weighed so: it has the price of its slot set against it.
 *
 * <p>It weighs close combat and no other source of Disadvantage, and one source of Advantage: an attack that has it against
 * whom the creature holds ({@link AttackWhen#TARGET_HELD}) counts for its usual value times two less the chance to hit, since
 * one of two rolls has to hit. It is asked anew whenever the creature may stand elsewhere, an enemy beside it may have dropped,
 * or it may have taken hold of somebody.
 *
 * @param self the creature; null where nothing is asked of where it stands
 * @param beset the creature's ranged attacks have Disadvantage where it stands
 * @param shareAtDisadvantage what is left of the worth of an attack that has it: the assumed chance to hit
 * @param target whom the attacks would go at: damage of a type that cannot hurt it is worth nothing. Null while that is open
 */
record Footing(Combatant self, boolean beset, double shareAtDisadvantage, Combatant target) {

    /** Nobody at arm's length: every attack is worth what it usually is. */
    static final Footing FREE = new Footing(null, false, 1, null);

    static Footing of(TurnApi api, TacticsWeights weights) {
        return new Footing(api.self(), api.isBeset(), weights.assumedHitChance(), null);
    }

    /** The same footing, for attacks at {@code victim}. */
    Footing against(Combatant victim) {
        return new Footing(self, beset, shareAtDisadvantage, victim);
    }

    /** What one hit with the weapon is worth from here: its average damage, riders included, or the share of it. */
    double worth(AttackProfile weapon) {
        if (target == null) {
            return onThisFooting(weapon, TacticalPolicy.weaponAverageDamage(weapon));
        }
        boolean gains = self != null && weapon.advantageWhen() == AttackWhen.TARGET_HELD && target.isHeldBy(self);
        return onThisFooting(weapon, weapon.averageDamageTo(target)) * (gains ? 2 - shareAtDisadvantage : 1);
    }

    private double onThisFooting(AttackProfile weapon, double usual) {
        return weapon.kind() == AttackKind.RANGED ? ranged(usual) : usual;
    }

    /** What a ranged attack that is usually worth {@code usual} is worth from here. */
    double ranged(double usual) {
        return beset ? usual * shareAtDisadvantage : usual;
    }
}
