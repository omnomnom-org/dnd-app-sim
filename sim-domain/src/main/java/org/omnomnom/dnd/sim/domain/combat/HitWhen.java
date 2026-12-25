package org.omnomnom.dnd.sim.domain.combat;

import org.omnomnom.dnd.sim.domain.dice.Advantage;

/** What a monster's attack may ask of the moment to deal damage that it does not always deal. */
public sealed interface HitWhen permits AttackWhen, AfterCharge {

    /** @param rolled how the attack roll was made */
    boolean holds(Combatant self, Combatant target, AttackSituation situation, Advantage rolled);
}
