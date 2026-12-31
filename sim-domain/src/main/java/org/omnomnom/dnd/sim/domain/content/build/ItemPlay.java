package org.omnomnom.dnd.sim.domain.content.build;

import org.omnomnom.dnd.sim.domain.content.spell.SpellGrade;

/**
 * How much of a magic item does something for a hero, and what a person reads of it.
 *
 * @param text whole sentences that begin with the item's name
 */
public record ItemPlay(SpellGrade grade, String text) {}
