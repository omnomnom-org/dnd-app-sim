package org.omnomnom.dnd.sim.domain.content.build;

import org.omnomnom.dnd.sim.domain.combat.ResourceSpec;
import org.omnomnom.dnd.sim.domain.combat.spell.Spell;

/**
 * A spell a caster casts once without a slot, at the spell's own level and with the caster's own save DC, and again after a Long
 * Rest: a warlock's Mystic Arcanum, and what a feat or an item gives in the same way.
 *
 * @param source the slug of what gives it
 */
public record FreeCast(Spell spell, String source) {

    /** The one use of it: a pool that bears the spell's id is what a cast without a slot is paid from. */
    ResourceSpec use() {
        return ResourceSpec.longRest(spell.id(), 1);
    }
}
