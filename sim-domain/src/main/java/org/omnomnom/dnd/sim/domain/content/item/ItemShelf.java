package org.omnomnom.dnd.sim.domain.content.item;

import java.util.List;
import java.util.Optional;

/** Every magic item, found by the name a request gives it. */
public record ItemShelf(List<MagicItem> items) {

    /**
     * An item a request named.
     *
     * @param kind null for an item of one kind, and for one of several kinds named without saying which
     */
    public record Named(MagicItem item, ItemKind kind) {

        /** Whether the item comes in kinds and the request did not say which. */
        public boolean lacksItsKind() {
            return kind == null && !item.play().kinds().isEmpty();
        }
    }

    public ItemShelf {
        items = List.copyOf(items);
    }

    /** The item with this slug, or the item and the kind of it that has; empty for a name there is no item under. */
    public Optional<Named> find(String slug) {
        for (MagicItem item : items) {
            if (item.slug().equals(slug)) {
                return Optional.of(new Named(item, null));
            }
            Optional<ItemKind> kind = item.play().kinds().stream().filter(one -> one.slug().equals(slug)).findFirst();
            if (kind.isPresent()) {
                return Optional.of(new Named(item, kind.get()));
            }
        }
        return Optional.empty();
    }
}
