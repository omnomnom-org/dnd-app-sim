package org.omnomnom.dnd.sim.domain.ai;

import org.omnomnom.dnd.sim.domain.combat.AttackKind;
import org.omnomnom.dnd.sim.domain.combat.AttackProfile;
import org.omnomnom.dnd.sim.domain.combat.AttackResolver;
import org.omnomnom.dnd.sim.domain.combat.AttackResolver.AttackParams;
import org.omnomnom.dnd.sim.domain.combat.AttackWhen;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.TurnApi;
import org.omnomnom.dnd.sim.domain.dice.Circumstances;

/**
 * What the attacks of a creature are worth where it stands now, when it chooses among them: the damage that is expected of
 * them, by the attack's bonus and the target's Armor Class, which is in sight. A ranged attack made with an enemy at arm's
 * length has Disadvantage ({@link TurnApi#isBeset}): two rolls that must both hit, so a blade a little weaker than the bow is
 * the better choice. One rule for heroes and monsters, for weapons, for the options of a stat block's routine and for cantrips
 * with an attack roll. A levelled spell is not weighed so: it has the price of its slot set against it.
 *
 * <p>It weighs close combat and no other source of Disadvantage, and one source of Advantage: an attack that has it against
 * whom the creature holds ({@link AttackWhen#TARGET_HELD}), where one of two rolls has to hit. An attack with both is a plain
 * roll. Nor does it weigh Critical Hits, a die that a Bless adds, or a reaction that raises the Armor Class. It is asked anew
 * whenever the creature may stand elsewhere, an enemy beside it may have dropped, or it may have taken hold of somebody.
 *
 * @param self the creature; null where nothing is asked of where it stands
 * @param beset the creature's ranged attacks have Disadvantage where it stands
 * @param target whom the attacks would go at: damage of a type that cannot hurt it is worth nothing. Null while that is open
 */
record Footing(Combatant self, boolean beset, Combatant target) {

    /** Nobody at arm's length, and nobody in mind. */
    static final Footing FREE = new Footing(null, false, null);

    static Footing of(TurnApi api) {
        return new Footing(api.self(), api.isBeset(), null);
    }

    /** The same footing, for attacks at {@code victim}. */
    Footing against(Combatant victim) {
        return new Footing(self, beset, victim);
    }

    /**
     * What one attack with the weapon is worth from here: its average damage to the target, riders included, times the chance
     * that it hits. While the target is open there is no chance to speak of, and it is what the attack deals when it hits.
     */
    double worth(AttackProfile weapon) {
        return target == null ? TacticalPolicy.weaponAverageDamage(weapon) : weapon.averageDamageTo(target) * chanceToHit(weapon);
    }

    private double chanceToHit(AttackProfile weapon) {
        boolean gains = self != null && weapon.advantageWhen() == AttackWhen.TARGET_HELD && target.isHeldBy(self);
        boolean hindered = beset && weapon.kind() == AttackKind.RANGED;
        return chanceToHit(weapon.attackBonus(), target, new Circumstances(gains, hindered));
    }

    /**
     * What a cantrip with an attack roll that is usually worth {@code usual} is worth from here: with an enemy at arm's length the
     * second roll has to hit too.
     *
     * @param chance the chance that one roll of it hits
     */
    double cantrip(double usual, double chance) {
        return beset ? usual * chance : usual;
    }

    /** The chance that a plain attack roll with this bonus hits {@code target}: at least a 20 does, and a 1 never. */
    static double chanceToHit(int attackBonus, Combatant target) {
        return chanceToHit(attackBonus, target, Circumstances.NONE);
    }

    private static double chanceToHit(int attackBonus, Combatant target, Circumstances circumstances) {
        return AttackResolver.chanceAttackHits(AttackParams.of(attackBonus, target.effectiveAc()).withAdvantage(circumstances.net()));
    }
}
