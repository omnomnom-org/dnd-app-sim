package org.omnomnom.dnd.sim.domain.content.item;

import java.util.List;
import org.omnomnom.dnd.sim.domain.content.spell.SpellGrade;

/**
 * A magic item of the SRD.
 *
 * @param slug the name a request gives it
 * @param name the heading of its text
 */
public record MagicItem(String slug, String name, Printed printed, Limits limits, Play play) {

    private static final String EVERY_BONUS = ", +1, +2, or +3";

    /** What the SRD prints of the item beside its name: the page, the type and the rarity. */
    public record Printed(int page, String type, String rarity) {}

    /**
     * Who may have it, and where.
     *
     * @param by the classes that may attune to it, {@code spellcaster}, or the item whose wearer may; empty for anybody
     * @param place null for an item that takes no place
     */
    public record Limits(boolean attunement, List<String> by, ItemPlace place) {

        public Limits {
            by = by == null ? List.of() : List.copyOf(by);
        }
    }

    /**
     * What the simulator makes of it.
     *
     * @param why null for an item the simulator plays
     * @param kinds empty for an item of one kind
     * @param effects what an item of one kind does; empty for one with kinds, and for one that is not played
     */
    public record Play(SpellGrade grade, ItemGap why, List<ItemKind> kinds, List<ItemEffect> effects) {

        public Play {
            kinds = List.copyOf(kinds);
            effects = List.copyOf(effects);
        }
    }

    /** The name of one of its kinds; the item's own for null. */
    public String nameOf(ItemKind kind) {
        if (kind == null) {
            return shortName();
        }
        return kind.label().startsWith("+") ? shortName() + ", " + kind.label() : shortName() + " (" + kind.label() + ")";
    }

    /** The name without the bonuses its heading lists and without what it is also called. */
    public String shortName() {
        String plain = name.replace(EVERY_BONUS, "");
        int alsoCalled = plain.indexOf(" (");
        return alsoCalled < 0 ? plain : plain.substring(0, alsoCalled);
    }

    /** The effects of the item and of its kinds, those of the first kind standing for the family. */
    public List<ItemEffect> effectsOfFamily() {
        return play.kinds().isEmpty() ? play.effects() : play.kinds().getFirst().effects();
    }
}
