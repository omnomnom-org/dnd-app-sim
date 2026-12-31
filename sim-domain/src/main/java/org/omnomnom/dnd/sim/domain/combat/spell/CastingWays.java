package org.omnomnom.dnd.sim.domain.combat.spell;

/**
 * How a caster goes about its spells where that is not the ordinary way. The engine and the policy play what stands here; a
 * creature that has nothing here casts as every creature did before there was such a thing.
 *
 * @param slotsByNeed the slot is picked by what is needed: a heal is cast from the one that what the patient misses calls
 *     for, not always from the lowest, and a ward from the lowest there is, not from one of its own level alone
 * @param marksByWeapons what a mark is worth a slot is reckoned by the caster's weapon attacks as well, not by its
 *     attack cantrips alone
 */
public record CastingWays(boolean slotsByNeed, boolean marksByWeapons) {

    /** The ordinary way of every creature that has none of its own. */
    public static final CastingWays NONE = new CastingWays(false, false);
}
