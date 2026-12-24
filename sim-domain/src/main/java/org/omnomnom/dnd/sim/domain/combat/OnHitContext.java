package org.omnomnom.dnd.sim.domain.combat;

import org.omnomnom.dnd.sim.domain.dice.Advantage;

/**
 * Context for an on-hit damage rider.
 *
 * @param rollAdvantage the advantage state the attack roll was actually made with
 * @param allyAdjacentToTarget an ally of the attacker (not incapacitated) is within 5 ft of the target
 * @param reaction the attack was made as a Reaction (an opportunity attack), not on the attacker's own turn
 * @param turn the attacker's own turn, for a rider that costs something of it (Divine Smite takes the Bonus Action
 *     and the turn's spell slot); null for an attack made outside it (a reaction, a legendary action)
 */
public record OnHitContext(
        Combatant self,
        Combatant target,
        AttackProfile weapon,
        boolean crit,
        Advantage rollAdvantage,
        boolean allyAdjacentToTarget,
        boolean reaction,
        TurnResources turn) {}
