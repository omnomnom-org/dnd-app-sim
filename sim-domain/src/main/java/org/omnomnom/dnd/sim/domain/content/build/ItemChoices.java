package org.omnomnom.dnd.sim.domain.content.build;

import java.util.List;

/**
 * The magic items a person named for a hero.
 *
 * @param items in the order they were named
 */
public record ItemChoices(List<ItemChoice> items) {

    /** A hero for whom none was named: it is built as it always was. */
    public static final ItemChoices NONE = new ItemChoices(List.of());

    public ItemChoices {
        items = items == null ? List.of() : List.copyOf(items);
    }
}
