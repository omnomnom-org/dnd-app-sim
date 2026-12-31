package org.omnomnom.dnd.sim.domain.combat;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Predicate;

/**
 * One way a creature can spend its Attack action when a stat block spells it out: an ordered list of attacks, each
 * with the profiles it may be made with and the save actions that may take its place. A monster's Multiattack ("two attacks,
 * using Longsword or Longbow in any combination", "one Bite attack and uses Constrict") becomes one routine; a monster with
 * several ways to attack carries several, and whoever plays it picks one each turn. Creatures without routines simply repeat
 * their best weapon, as player characters do.
 *
 * @param slots the parts of the routine, in the order the stat block lists them
 */
public record AttackRoutine(List<Slot> slots) {

    public AttackRoutine {
        slots = List.copyOf(slots);
        if (slots.isEmpty()) {
            throw new IllegalArgumentException("an attack routine needs at least one attack");
        }
    }

    /**
     * The routine with only the attack profiles that {@code made} keeps. A part that is left with neither a profile nor a save action
     * goes; empty when every part does.
     */
    public Optional<AttackRoutine> keeping(Predicate<AttackProfile> made) {
        List<Slot> left = new ArrayList<>();
        for (Slot slot : slots) {
            List<AttackProfile> options = slot.options().stream().filter(made).toList();
            if (!options.isEmpty() || !slot.saveActions().isEmpty()) {
                left.add(new Slot(options, slot.saveActions()));
            }
        }
        return left.isEmpty() ? Optional.empty() : Optional.of(new AttackRoutine(left));
    }

    /** Whether some part of the routine may be {@code action}. */
    boolean mayUse(SaveAction action) {
        return slots.stream().anyMatch(slot -> slot.saveActions().contains(action));
    }

    /**
     * One part of a routine: an attack, or a save action in place of one. It is one or the other each time.
     *
     * @param options the profiles this attack may be made with (a melee and a thrown use of the same weapon are two); empty
     *     for a part that is never an attack ("and uses Constrict")
     * @param saveActions the creature's save actions that this part may be instead ("It can replace one attack with a use of
     *     Roar"); empty for a part that is always an attack
     */
    public record Slot(List<AttackProfile> options, List<SaveAction> saveActions) {
        public Slot {
            options = List.copyOf(options);
            saveActions = List.copyOf(saveActions);
            if (options.isEmpty() && saveActions.isEmpty()) {
                throw new IllegalArgumentException("a part of a routine needs at least one attack profile or save action");
            }
        }

        /** A part that is always an attack. */
        public Slot(List<AttackProfile> options) {
            this(options, List.of());
        }
    }
}
