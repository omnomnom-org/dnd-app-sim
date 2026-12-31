package org.omnomnom.dnd.sim.domain.content;

/**
 * How many spells a class table gives at a level.
 *
 * @param cantrips the cantrips known; 0 for a class without the column
 * @param prepared the spells of level 1 and higher prepared; 0 for a class without the column
 */
public record SpellCounts(int cantrips, int prepared) {}
