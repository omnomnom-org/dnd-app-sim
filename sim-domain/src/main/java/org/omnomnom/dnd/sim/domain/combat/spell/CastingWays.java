package org.omnomnom.dnd.sim.domain.combat.spell;

import java.util.Set;

/**
 * How a caster goes about its spells where that is not the ordinary way. The engine and the policy play what stands here; a
 * creature that has nothing here casts as every creature did before there was such a thing.
 *
 * @param slotsByNeed the slot is picked by what is needed: a heal is cast from the one that what the patient misses calls
 *     for, not always from the lowest, and a ward from the lowest there is, not from one of its own level alone
 * @param marksByWeapons what a mark is worth a slot is reckoned by the caster's weapon attacks as well, not by its
 *     attack cantrips alone
 * @param fullHands for a caster whose weapon and Shield fill both its hands; null where no hand is counted or one is free
 * @param keepsTheKillingWord a word that kills at so many Hit Points is spoken only at a creature it kills, while another
 *     spell of a level is worth casting
 */
public record CastingWays(boolean slotsByNeed, boolean marksByWeapons, FullHands fullHands, boolean keepsTheKillingWord) {

    /** The ways of a caster that keeps no word back. */
    public CastingWays(boolean slotsByNeed, boolean marksByWeapons, FullHands fullHands) {
        this(slotsByNeed, marksByWeapons, fullHands, false);
    }

    /** The ordinary way of every creature that has none of its own. */
    public static final CastingWays NONE = new CastingWays(false, false, null);

    /**
     * Both hands full, and what that asks of a spell. On its own turn the caster puts the weapon away to cast such a spell,
     * and makes no Opportunity Attack with it until an attack of its own draws it again. As a Reaction it can free no hand,
     * so it casts none while the weapon is out.
     *
     * @param weapon the name of the attack that is made with the weapon in the one hand
     * @param spellsNeedingAHand the ids of the spells the caster needs a free hand for
     */
    public record FullHands(String weapon, Set<String> spellsNeedingAHand) {

        public FullHands {
            spellsNeedingAHand = Set.copyOf(spellsNeedingAHand);
        }
    }
}
