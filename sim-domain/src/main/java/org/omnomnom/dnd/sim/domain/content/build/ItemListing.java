package org.omnomnom.dnd.sim.domain.content.build;

import org.omnomnom.dnd.sim.domain.content.spell.SpellGrade;

/**
 * What the list of items says of one for heroes of a class and level. The list and the answer about a hero both ask
 * {@link ItemRules}, so the list never promises more than an answer does: where the hero's gear or scores decide, the
 * list's text names the condition.
 *
 * @param fits whether a hero of the class and level may have the item
 * @param needs why not; null if it may
 */
public record ItemListing(boolean fits, String needs, SpellGrade grade, String text) {}
