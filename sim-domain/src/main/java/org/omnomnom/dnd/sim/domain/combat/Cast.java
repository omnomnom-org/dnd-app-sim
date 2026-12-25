package org.omnomnom.dnd.sim.domain.combat;

import java.util.List;
import org.omnomnom.dnd.sim.domain.combat.spell.Spell;
import org.omnomnom.dnd.sim.domain.rng.Rng;

/**
 * The facts of one legal cast of a spell that every kind's handler needs.
 *
 * @param target whom the spell is aimed at
 * @param thenAt whom the rest of its attack rolls go at when the target has dropped, in this order
 * @param slotLevel the level it is cast at; 0 for a cantrip
 * @param damageStream where the dice of its damage or healing are drawn from
 */
record Cast(Combatant self, Spell spell, Combatant target, List<Combatant> thenAt, int slotLevel, Rng damageStream) {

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

        int damage() {
            return dealt.damage();
        }

        int taken() {
            return dealt.taken();
        }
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
