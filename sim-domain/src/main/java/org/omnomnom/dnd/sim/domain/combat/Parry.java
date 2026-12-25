package org.omnomnom.dnd.sim.domain.combat;

/**
 * A Reaction to a hit that may turn it into a miss. The bandit captain's: "Trigger: The bandit is hit by a melee attack roll
 * while holding a weapon. Response: The bandit adds 2 to its AC against that attack, possibly causing it to miss."
 *
 * @param name what the stat block calls it
 * @param acBonus what it adds to the Armor Class against that one attack
 * @param counter the attack it makes at the creature it made miss, as part of the same Reaction (the pirate captain's
 *     Riposte); null for none
 */
public record Parry(String name, int acBonus, AttackProfile counter) {}
