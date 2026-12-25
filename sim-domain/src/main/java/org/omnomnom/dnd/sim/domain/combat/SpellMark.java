package org.omnomnom.dnd.sim.domain.combat;

import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;

/**
 * What tells that an attack or a save action of a monster is a spell that it casts, and has the name of. The spell is played as
 * the attack or the action it amounts to, with the DC and the attack bonus of the stat block and no spell slot; the mark adds
 * what goes with every spell: a creature proof against magic takes less of it, the log has a cast and neither an attack nor an
 * ability, and what it leaves behind may last only as long as its caster concentrates.
 *
 * @param level the level it is cast at; at least 1 (no monster is played with a cantrip)
 * @param concentration what it leaves on a creature is held by the caster's concentration
 * @param later the damage that a creature it hit, or that failed its save, takes at the end of its next turn; null for none
 */
public record SpellMark(int level, boolean concentration, ExtraDamage later) {

    public SpellMark {
        if (level < 1) {
            throw new IllegalArgumentException("a spell is cast at level 1 or higher, got " + level);
        }
    }

    /** A spell that is over when it is cast, or that nobody concentrates on. */
    public static SpellMark at(int level) {
        return new SpellMark(level, false, null);
    }

    /** A spell that lasts as long as its caster concentrates. */
    public static SpellMark heldAt(int level) {
        return new SpellMark(level, true, null);
    }

    /** The same, with this damage at the end of the next turn of whom it hits or who fails the save. */
    public SpellMark hurtingLater(ExtraDamage v) {
        return new SpellMark(level, concentration, v);
    }

    /**
     * What the log has of the cast. What it cost is told of a legendary action alone, which no turn of the caster's shows.
     *
     * @param name the name of the attack or the save action that carries the mark
     * @param targets how many creatures it did something to
     */
    CombatEvent castBy(Combatant caster, String name, SaveAction.Cost cost, int targets, Dealt dealt) {
        String legendary = cost == SaveAction.Cost.LEGENDARY ? cost.code() : null;
        return new CombatEvent.SpellCast(caster.id(), name, level, targets, dealt.damage(), dealt.taken(), 0, legendary);
    }
}
