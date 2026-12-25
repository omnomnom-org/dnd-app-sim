package org.omnomnom.dnd.sim.domain.combat;

/**
 * What the fight knows of the moment of an attack roll that neither of the two creatures does, for the features and attacks
 * that ask for it.
 *
 * @param allyAdjacentToTarget another creature of the attacker's side that can act is within 5 feet of the target
 * @param targetHeldBySelf the attacker holds the target (it is Grappled by it)
 * @param round the round of the fight, from 1
 * @param chargedFt how far the attacker has just walked straight toward the target, on its own turn and without an attack
 *     roll in between; 0 outside it
 */
public record AttackSituation(boolean allyAdjacentToTarget, boolean targetHeldBySelf, int round, int chargedFt) {}
