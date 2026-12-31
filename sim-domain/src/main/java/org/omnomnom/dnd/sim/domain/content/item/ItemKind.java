package org.omnomnom.dnd.sim.domain.content.item;

import java.util.List;

/**
 * One of the kinds of an item the SRD describes under one heading, as a request names it.
 *
 * @param label what tells it from the other kinds, for example {@code +2} or {@code Hill Giant}
 */
public record ItemKind(String slug, String label, String rarity, List<ItemEffect> effects) {

    public ItemKind {
        effects = List.copyOf(effects);
    }
}
