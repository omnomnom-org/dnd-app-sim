package org.omnomnom.dnd.sim.domain.content.item;

import org.omnomnom.dnd.sim.domain.core.Coded;

/** The place on a hero an item takes; a hero has one of each, and the weapon place is one for each weapon it carries. */
public enum ItemPlace implements Coded {
    WEAPON("weapon", "weapon"),
    ARMOR("armor", "suit of armor"),
    SHIELD("shield", "shield"),
    CLOAK("cloak", "cloak"),
    HEAD("head", "thing on the head"),
    HANDS("hands", "pair of gloves or gauntlets"),
    WRISTS("wrists", "pair of bracers"),
    FEET("feet", "pair of boots or shoes");

    private final String code;
    private final String one;

    ItemPlace(String code, String one) {
        this.code = code;
        this.one = one;
    }

    @Override
    public String code() {
        return code;
    }

    /** What a hero has one of in this place, in words. */
    public String one() {
        return one;
    }
}
