package org.omnomnom.dnd.sim.application.encounter;

import org.omnomnom.dnd.sim.domain.scenario.Difficulty;
import org.omnomnom.dnd.sim.domain.scenario.Shape;

/**
 * A fight asked for by its size, instead of by its monsters. The budget is the XP of {@code cr}, else {@code xp}, else
 * the party's budget of {@code difficulty}.
 *
 * @param cr a Challenge Rating some monster has, or null
 * @param difficulty low, moderate or high; null for moderate
 * @param xp a budget named outright, or null
 * @param percent how much more XP than the budget, or less for a negative figure
 * @param shape null for the usual one: one monster with {@code cr}, else a mixed group, or what fits
 * @param variant which of several monsters of equal XP is taken
 */
public record ChallengeSpec(Double cr, Difficulty difficulty, Integer xp, int percent, Shape shape, int variant) {

    /** The fewest XP worth naming: a monster of 10 XP or fewer is never picked. */
    public static final int MIN_XP = 11;
}
