package org.omnomnom.dnd.sim.domain.ai;

import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.Healing;
import org.omnomnom.dnd.sim.domain.combat.TurnApi;
import org.omnomnom.dnd.sim.domain.combat.spell.CastingWays;
import org.omnomnom.dnd.sim.domain.combat.spell.Spell;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellKind;
import org.omnomnom.dnd.sim.domain.core.Picks;

/**
 * Which heal a caster would cast on a creature that needs one: of those of one casting time that it has a slot for, the one that
 * really heals the most, a heal of several counting everybody it heals; of equals the one from the lowest slot.
 *
 * <p>Each spell is weighed at one slot, the lowest that carries it. A caster that picks its slots by need
 * ({@link CastingWays#slotsByNeed}) does so only for a creature that is down. For one that is up it takes the lowest slot whose
 * average gives the patient all they miss, and where none does, the one that restores the most for each level of the slot.
 */
final class HealChoice {

    private HealChoice() {}

    /**
     * A heal and what it takes.
     *
     * @param slot the slot it would be cast from
     * @param restores the Hit Points it really gives back on average: to nobody more than they miss
     */
    record Offer(Spell spell, int slot, double restores) {}

    static Optional<Offer> best(TurnApi api, List<Spell> heals, Spell.CastingTime time, Combatant patient) {
        List<Offer> offers = heals.stream()
                .filter(spell -> spell.action() == time)
                .flatMap(spell -> offer(api, spell, patient).stream())
                .sorted(Comparator.comparingInt(Offer::slot))
                .toList();
        return Picks.firstMax(offers, Offer::restores);
    }

    /** What a heal spell restores on average at a slot: its dice and, where the spell adds it, the caster's modifier. */
    static double average(Combatant self, Spell spell, int slot) {
        if (!(spell.kind() instanceof SpellKind.Heal heal)) {
            return 0;
        }
        int modifier = heal.addSpellMod() && self.spellAbility() != null ? self.abilityMod(self.spellAbility()) : 0;
        return heal.dice().at(slot, self.level()).mean() + modifier;
    }

    private static Optional<Offer> offer(TurnApi api, Spell spell, Combatant patient) {
        Combatant self = api.self();
        List<Integer> slots = self.availableSlotLevels().stream().filter(slot -> slot >= spell.level()).toList();
        if (slots.isEmpty()) {
            return Optional.empty();
        }
        int slot = self.castingWays().slotsByNeed() && !patient.isDying() ? slotNeeded(api, spell, slots, patient) : slots.get(0);
        return Optional.of(new Offer(spell, slot, restores(api, spell, slot, patient)));
    }

    /** Of these slots, lowest first, the one for a patient who is up. */
    private static int slotNeeded(TurnApi api, Spell spell, List<Integer> slots, Combatant patient) {
        int missing = Healing.missing(patient);
        return slots.stream()
                .filter(slot -> average(api.self(), spell, slot) >= missing)
                .findFirst()
                .orElseGet(() -> Picks.firstMax(slots, slot -> restores(api, spell, slot, patient) / slot).orElseThrow());
    }

    private static double restores(TurnApi api, Spell spell, int slot, Combatant patient) {
        if (!(spell.kind() instanceof SpellKind.Heal heal)) {
            return 0;
        }
        double average = average(api.self(), spell, slot);
        double left = average;
        double restored = 0;
        for (Combatant one : Healing.reached(api.self(), api.allAllies(), spell, heal, patient, api.grid().cellFt())) {
            double share = Math.min(heal.divided() ? left : average, Healing.missing(one));
            left -= share;
            restored += share;
        }
        return restored;
    }
}
