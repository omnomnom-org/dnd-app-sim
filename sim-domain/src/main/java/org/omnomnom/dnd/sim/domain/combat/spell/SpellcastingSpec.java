package org.omnomnom.dnd.sim.domain.combat.spell;

import java.util.List;
import org.omnomnom.dnd.sim.domain.core.Ability;

/**
 * @param slots spell slots by spell level
 * @param shortRestSlots Warlock Pact Magic: slots recharge on a Short Rest, not only a Long Rest
 * @param ways what the caster does otherwise than ordinarily; null for nothing
 */
public record SpellcastingSpec(
        Ability ability, List<Slot> slots, List<Spell> cantrips, List<Spell> spells, boolean shortRestSlots, CastingWays ways) {

    public record Slot(int level, int count) {}

    public SpellcastingSpec {
        slots = List.copyOf(slots);
        cantrips = List.copyOf(cantrips);
        spells = List.copyOf(spells);
    }

    /** The spellcasting of a creature that casts the ordinary way. */
    public SpellcastingSpec(Ability ability, List<Slot> slots, List<Spell> cantrips, List<Spell> spells, boolean shortRestSlots) {
        this(ability, slots, cantrips, spells, shortRestSlots, null);
    }

    /** See {@link CastingWays#slotsByNeed}. */
    public boolean picksSlotsByNeed() {
        return ways != null && ways.slotsByNeed();
    }

    /** See {@link CastingWays#marksByWeapons}. */
    public boolean marksByWeapons() {
        return ways != null && ways.marksByWeapons();
    }

    /** See {@link CastingWays#keepsTheKillingWord}. */
    public boolean keepsTheKillingWord() {
        return ways != null && ways.keepsTheKillingWord();
    }

    /** Whether the caster needs a free hand for the spell and has none while its weapon is out ({@link CastingWays.FullHands}). */
    public boolean needsAHandFor(Spell spell) {
        return ways != null && ways.fullHands() != null && ways.fullHands().spellsNeedingAHand().contains(spell.id());
    }

    /** Whether this is the attack with the weapon that fills one of two full hands. */
    public boolean fillsAHand(String attack) {
        return ways != null && ways.fullHands() != null && ways.fullHands().weapon().equals(attack);
    }
}
