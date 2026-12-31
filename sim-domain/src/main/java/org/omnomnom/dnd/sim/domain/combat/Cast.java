package org.omnomnom.dnd.sim.domain.combat;

import java.util.List;
import org.omnomnom.dnd.sim.domain.combat.spell.Spell;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.rng.Rng;

/**
 * The facts of one legal cast of a spell that every kind's handler needs.
 *
 * @param at where it is aimed
 * @param slotLevel the level it is cast at; 0 for a cantrip
 * @param damageStream where the dice of its damage or healing are drawn from
 */
record Cast(Combatant self, Spell spell, At at, int slotLevel, Rng damageStream) {

    /**
     * Where a spell is aimed: at a creature or, one with an area, at a point.
     *
     * @param target the creature; null for a point
     * @param cell where the creature stands, or the point
     * @param thenAt whom the rest of the spell's attack rolls go at when the target has dropped, in this order
     */
    record At(Combatant target, Cell cell, List<Combatant> thenAt) {

        static At creature(Combatant target, List<Combatant> thenAt) {
            return new At(target, target.position(), thenAt);
        }

        static At point(Cell cell) {
            return new At(null, cell, List.of());
        }
    }

    /** What a cast achieved, for the {@code SpellCast} event. */
    record Outcome(Dealt dealt, int healing, int targetsHit) {

        /** Nothing at all. */
        static final Outcome NOTHING = new Outcome(Dealt.NOTHING, 0, 0);

        /** A cast that hurts nobody and heals nobody. */
        static Outcome on(int targets) {
            return new Outcome(Dealt.NOTHING, 0, targets);
        }

        /** A cast that heals one creature. */
        static Outcome healed(int amount) {
            return new Outcome(Dealt.NOTHING, amount, 1);
        }

        /** A cast that heals so many creatures, by so much in all. */
        static Outcome healed(int amount, int targets) {
            return new Outcome(Dealt.NOTHING, amount, targets);
        }

        int damage() {
            return dealt.damage();
        }

        int taken() {
            return dealt.taken();
        }
    }

    /** Whom it is aimed at. */
    Combatant target() {
        return at.target();
    }

    /** The caster when its concentration holds the spell; else null. */
    String concentrationOwner() {
        return spell.concentration() ? self.id() : null;
    }

    /** The caster's spellcasting modifier, or 0 if it has no spellcasting ability. */
    int spellMod() {
        return self.spellAbility() == null ? 0 : self.abilityMod(self.spellAbility());
    }
}
