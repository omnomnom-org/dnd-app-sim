package org.omnomnom.dnd.sim.domain.combat;

import java.util.List;

/**
 * One way a creature can spend its Attack action when a stat block spells it out: an ordered list of attacks, each
 * with the profiles it may be made with. A monster's Multiattack ("two attacks, using Longsword or Longbow in any
 * combination") becomes one routine; a monster with several ways to attack carries several, and whoever plays it
 * picks one each turn. Creatures without routines simply repeat their best weapon, as player characters do.
 *
 * @param slots the attacks of the routine, in the order the stat block lists them
 */
public record AttackRoutine(List<Slot> slots) {

    public AttackRoutine {
        slots = List.copyOf(slots);
        if (slots.isEmpty()) {
            throw new IllegalArgumentException("an attack routine needs at least one attack");
        }
    }

    /**
     * One attack of a routine.
     *
     * @param options the profiles this attack may be made with (a melee and a thrown use of the same weapon are two)
     */
    public record Slot(List<AttackProfile> options) {
        public Slot {
            options = List.copyOf(options);
            if (options.isEmpty()) {
                throw new IllegalArgumentException("an attack of a routine needs at least one profile");
            }
        }
    }
}
