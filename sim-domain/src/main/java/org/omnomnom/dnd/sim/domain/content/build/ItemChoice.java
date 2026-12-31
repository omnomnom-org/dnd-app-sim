package org.omnomnom.dnd.sim.domain.content.build;

import java.util.List;
import java.util.Optional;
import org.omnomnom.dnd.sim.domain.content.item.ItemEffect;
import org.omnomnom.dnd.sim.domain.content.item.ItemKind;
import org.omnomnom.dnd.sim.domain.content.item.MagicItem;

/**
 * A magic item named for a hero.
 *
 * @param kind which of the item's kinds; null for an item of one kind
 * @param on the weapon it is on, as it was named: {@code main} or {@code second}; null if it was not said
 * @param base the armor it is made as, as it was named; null if it was not said
 */
public record ItemChoice(MagicItem item, ItemKind kind, String on, String base) {

    public static final String MAIN = "main";
    public static final String SECOND = "second";

    /** The name of what was named: the item's, or that of its kind. */
    public String name() {
        return item.nameOf(kind);
    }

    /** The slug of what was named. */
    public String slug() {
        return kind == null ? item.slug() : kind.slug();
    }

    /** What it does; of an item of several kinds with none of them said, what the first does: all do the same sort of thing. */
    public List<ItemEffect> effects() {
        return kind == null ? item.effectsOfFamily() : kind.effects();
    }

    /** Whether it is on the second weapon; a weapon item that does not say is on the main one. */
    public boolean onSecond() {
        return SECOND.equals(on);
    }

    /** The first of its effects that is of this kind. */
    <E extends ItemEffect> Optional<E> effect(Class<E> type) {
        return effects().stream().filter(type::isInstance).map(type::cast).findFirst();
    }
}
