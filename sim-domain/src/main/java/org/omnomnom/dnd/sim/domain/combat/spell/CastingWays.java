package org.omnomnom.dnd.sim.domain.combat.spell;

/**
 * How a caster goes about its spells where that is not the ordinary way. The engine and the policy play what stands here; a
 * creature that has nothing here casts as every creature did before there was such a thing.
 *
 * @param slotsByNeed a heal is cast from the slot that what the patient misses calls for, not always from the lowest
 */
public record CastingWays(boolean slotsByNeed) {

    /** The ordinary way of every creature that has none of its own. */
    public static final CastingWays NONE = new CastingWays(false);
}
