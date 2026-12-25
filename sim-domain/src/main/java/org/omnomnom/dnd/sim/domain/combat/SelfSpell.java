package org.omnomnom.dnd.sim.domain.combat;

import java.util.Objects;

/**
 * A spell that a monster casts on itself and that does nothing to anybody else (the blue dragon's Invisibility).
 *
 * @param name the name of the spell, which is that of its effect too
 * @param effect what it does to its caster
 */
public record SelfSpell(String name, SpellMark mark, Rider effect) {

    public SelfSpell {
        Objects.requireNonNull(mark, "a spell is marked as one");
        if (!effect.onAttacker() || effect.save() != null || effect.repeatSave() != null || effect.move() != null || effect.charge() != null) {
            throw new IllegalArgumentException("a spell on its own caster comes to the caster, without a save and without a move");
        }
    }
}
