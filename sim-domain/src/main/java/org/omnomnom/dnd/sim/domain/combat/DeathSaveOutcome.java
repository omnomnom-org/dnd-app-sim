package org.omnomnom.dnd.sim.domain.combat;

/**
 * What a death saving throw came to.
 *
 * @param d20 the roll; 0 when none was made
 * @param bonus what was added to it
 */
public record DeathSaveOutcome(int d20, int bonus, boolean success, boolean stabilized, boolean died, boolean revived) {}
