package org.omnomnom.dnd.sim.domain.content.build;

import java.util.List;

/**
 * The spells a person chose for a class of a hero, by their ids. Each list stands by itself: a list that is null is not
 * chosen and the standard one stays; a list that is there is the whole list, and an empty one means none.
 *
 * @param cantrips the spells of level 0
 * @param prepared the prepared spells of level 1 and higher
 * @param magicalDiscoveries the two spells a College of Lore bard may take from other classes' lists
 */
public record SpellPicks(List<String> cantrips, List<String> prepared, List<String> magicalDiscoveries) {

    public SpellPicks {
        cantrips = copy(cantrips);
        prepared = copy(prepared);
        magicalDiscoveries = copy(magicalDiscoveries);
    }

    /** Whether nothing at all was chosen. */
    public boolean choosesNothing() {
        return cantrips == null && prepared == null && magicalDiscoveries == null;
    }

    /** The list of one kind; null if it was not chosen. */
    public List<String> of(SpellList list) {
        return switch (list) {
            case CANTRIPS -> cantrips;
            case PREPARED -> prepared;
            case DISCOVERIES -> magicalDiscoveries;
        };
    }

    private static List<String> copy(List<String> list) {
        return list == null ? null : List.copyOf(list);
    }
}
