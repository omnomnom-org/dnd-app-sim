package org.omnomnom.dnd.sim.domain.content.build;

import java.util.List;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellcastingSpec;

/**
 * Mage Armor as a caster that wears no armor uses it: cast before the first fight and lasting through it. The seed's
 * text: "You touch a willing creature who isn't wearing armor. Until the spell ends, the target's base AC becomes 13
 * plus its Dexterity modifier. The spell ends early if the target dons armor." It is a level 1 spell that lasts 8 hours
 * without concentration, so it is not cast during a fight: the hero starts with the Armor Class and with one level 1
 * slot already spent.
 */
public final class MageArmor {

    /** The spell's slug in the seed; a class has the spell when its spell list holds this. */
    public static final String SPELL_ID = "mage-armor";

    private static final int BASE_AC = 13;
    private static final int SLOT_LEVEL = 1;

    private MageArmor() {}

    /** Armor Class under the spell, before a shield. */
    static int armorClass(int dexMod) {
        return BASE_AC + dexMod;
    }

    /** Whether there is a slot to cast it with. */
    static boolean canBeCastWith(List<SpellcastingSpec.Slot> slots) {
        return slots.stream().anyMatch(s -> s.level() == SLOT_LEVEL && s.count() > 0);
    }

    /** The slots a caster has left for the day after casting it: one level 1 slot fewer. */
    static List<SpellcastingSpec.Slot> slotsAfterCasting(List<SpellcastingSpec.Slot> slots) {
        return slots.stream()
                .map(s -> s.level() == SLOT_LEVEL ? new SpellcastingSpec.Slot(s.level(), s.count() - 1) : s)
                .filter(s -> s.count() > 0)
                .toList();
    }
}
