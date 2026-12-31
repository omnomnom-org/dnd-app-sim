package org.omnomnom.dnd.sim.domain.content.build;

import java.util.List;
import org.omnomnom.dnd.sim.domain.content.spell.SpellGrade;

/**
 * What the list of items says of one for heroes of a class and level. The list and the answer about a hero both ask
 * {@link ItemRules}, so the list never promises more than an answer does: where the hero's gear or scores decide, the
 * list's text names the condition.
 *
 * @param fits whether a hero of the class and level may have the item
 * @param needs why not; null if it may
 * @param alsoFor who may attune to it beside the classes it asks for, where a species opens it; null for any other item
 */
public record ItemListing(boolean fits, String needs, AlsoFor alsoFor, SpellGrade grade, String text) {

    /**
     * @param species the slugs of the species whose heroes may attune to it
     * @param items the slugs of the items whose wearers may attune to it
     */
    public record AlsoFor(List<String> species, List<String> items) {

        public AlsoFor {
            species = List.copyOf(species);
            items = List.copyOf(items);
        }
    }
}
