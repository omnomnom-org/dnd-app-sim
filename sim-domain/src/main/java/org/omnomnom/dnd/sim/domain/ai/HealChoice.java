package org.omnomnom.dnd.sim.domain.ai;

import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.Healing;
import org.omnomnom.dnd.sim.domain.combat.TurnApi;
import org.omnomnom.dnd.sim.domain.combat.spell.Spell;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellKind;
import org.omnomnom.dnd.sim.domain.core.Picks;

/**
 * Which heal a caster would cast on a creature that needs one: of those of one casting time that it has a slot for, the one that
 * really heals the most, a heal of several counting everybody it heals; of equals the one from the lowest slot.
 */
final class HealChoice {

    private HealChoice() {}

    /**
     * A heal and what it takes.
     *
     * @param slot the lowest slot that carries it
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
        return self.availableSlotLevels().stream()
                .filter(slot -> slot >= spell.level())
                .findFirst()
                .map(slot -> new Offer(spell, slot, restores(api, spell, slot, patient)));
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
