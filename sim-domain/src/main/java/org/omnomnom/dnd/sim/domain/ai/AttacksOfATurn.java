package org.omnomnom.dnd.sim.domain.ai;

import org.omnomnom.dnd.sim.domain.combat.AttackProfile;
import org.omnomnom.dnd.sim.domain.combat.Combatant;

/**
 * Adds up what the attacks of one turn are worth, made one after the other on one footing: each of them, and once in the turn what
 * comes with the first that hits (a Sneak Attack, a smite, a Frenzy) at the chance that one of them does.
 */
final class AttacksOfATurn {

    private final Combatant attacker;
    private final Footing here;
    private double each;
    private double once;
    private double noneHasHit = 1;

    AttacksOfATurn(Combatant attacker, Footing here) {
        this.attacker = attacker;
        this.here = here;
    }

    /**
     * So many attacks with the weapon.
     *
     * @param worth what one of them is worth on this footing ({@link Footing#worth}): whoever chose the weapon has weighed it already
     */
    AttacksOfATurn with(AttackProfile weapon, double worth, int attacks) {
        each += worth * attacks;
        double onTop = here.onceATurn(attacker, weapon);
        if (onTop != 0) {
            double hits = here.chanceOf(weapon);
            for (int made = 0; made < attacks; made++) {
                once += noneHasHit * hits * onTop;
                noneHasHit *= 1 - hits;
            }
        }
        return this;
    }

    /** Something else in the place of an attack. */
    void withInstead(double worth) {
        each += worth;
    }

    /** All of it; as if every attack hit where that is the scale ({@link Footing#feared}), so that both parts are on the same. */
    double worth() {
        return each + (here.feared() ? once / TacticalPolicy.ASSUMED_HIT : once);
    }
}
