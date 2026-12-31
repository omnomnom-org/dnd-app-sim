package org.omnomnom.dnd.sim.domain.content.item;

import org.omnomnom.dnd.sim.domain.core.Coded;

/** Why the simulator does not play an item, or why it does nothing: a closed list, each with the one sentence a person reads. */
public enum ItemGap implements Coded {
    CHARGES("charges", "It works by charges, and those are not counted."),
    POTION("potion", "Potions and oils are not used in a fight yet."),
    SCROLL("scroll", "Scrolls are not read in a fight yet."),
    SUMMONS("summons", "It calls a creature, and no creature is added to a fight."),
    MOVEMENT("movement", "The movement it gives is not played."),
    RESISTANCE("resistance", "The resistance or immunity it gives is not played."),
    EXTRA_DAMAGE("extra-damage", "The extra damage it deals is not played."),
    WEAPON("weapon", "What it does in an attack is not played."),
    ARMOR("armor", "The protection it gives is not played."),
    SAVES("saves", "What it does to saving throws is not played."),
    SCORE("score", "What it does to ability scores is not played."),
    POWER("power", "The power it gives is not played."),
    CURSE("curse", "It is cursed, and curses are not played."),
    NOTHING("nothing", "It does nothing in a fight.");

    private final String code;
    private final String sentence;

    ItemGap(String code, String sentence) {
        this.code = code;
        this.sentence = sentence;
    }

    @Override
    public String code() {
        return code;
    }

    public String sentence() {
        return sentence;
    }
}
