package org.omnomnom.dnd.sim.domain.ai;

/**
 * Tunable weights for the tactical AI. The defaults are a sensible generalist; roles can bias target selection and
 * positioning by supplying other weights.
 *
 * @param woundedPreference preference for already-wounded targets (focus fire)
 * @param threatPreference preference for removing high-damage threats
 * @param distancePenalty penalty per 5 ft of distance to a target (prefer closer, less movement)
 * @param finishBonus bonus when this turn's expected damage can drop the target (secure the kill)
 * @param assumedHitChance nominal hit chance used to estimate this turn's damage, and what an opportunity attack does
 * @param provokeTolerance the share of the Hit Points it has left that a creature will risk on the opportunity
 *     attacks of one walk: it makes the walk when the damage it expects of them is no more than that. 0 keeps it
 *     from ever provoking; 1 or more lets it walk through anything it expects to survive
 */
public record TacticsWeights(
        double woundedPreference,
        double threatPreference,
        double distancePenalty,
        double finishBonus,
        double assumedHitChance,
        double provokeTolerance) {

    /** A creature takes the opportunity attacks of a walk that it expects to cost it a quarter of its Hit Points or less. */
    public static final double DEFAULT_PROVOKE_TOLERANCE = 0.25;

    public static final TacticsWeights DEFAULT = new TacticsWeights(2, 1, 0.1, 5, 0.6);

    /** The weights with the default tolerance for opportunity attacks. */
    public TacticsWeights(
            double woundedPreference, double threatPreference, double distancePenalty, double finishBonus, double assumedHitChance) {
        this(woundedPreference, threatPreference, distancePenalty, finishBonus, assumedHitChance, DEFAULT_PROVOKE_TOLERANCE);
    }
}
