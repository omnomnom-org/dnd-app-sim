package org.omnomnom.dnd.sim.domain.combat;

/**
 * A Constitution save by which a creature that would drop to 0 Hit Points stays up (Undead Fortitude, Relentless Rage).
 *
 * @param name what the log calls it; null when the log does not name it
 * @param dc of the save
 * @param hitPoints what its Hit Points are after a success
 */
public record LastStand(String name, int dc, int hitPoints) {}
