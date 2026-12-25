package org.omnomnom.dnd.sim.domain.opt.evaluation;

/**
 * A hero's metrics inside the reference parties.
 *
 * @param avgHeroDamage mean Hit Points the hero took away per fight, temporary ones included: offense, as {@link EvalResult} has it
 * @param avgHeroBuffAssists mean buff assists the hero delivered (boosted ally attacks plus Haste attacks)
 * @param avgHeroSupport healing done plus buff assists
 * @param avgHeroActionsDenied mean enemy actions the hero denied via control conditions
 * @param avgRounds mean rounds the fights lasted, won or lost
 * @param avgRoundsEffective mean rounds, counting a loss as the round cap
 * @param avgAlliesAliveFrac mean share of the hero's allies that were not dead when the fight ended; an ally at 0 Hit
 *     Points counts as alive. 1 for a hero without allies
 * @param avgAlliesStandingFrac mean share of the hero's allies that were standing when the fight ended: conscious,
 *     that is not dead and above 0 Hit Points, whatever conditions they had. 1 for a hero without allies
 */
public record PartyEvalResult(
        double winRate,
        double avgHeroDamage,
        double avgHeroHealing,
        double avgHeroBuffAssists,
        double avgHeroSupport,
        double avgHeroActionsDenied,
        double avgHeroHpFracRetained,
        double avgRounds,
        double avgRoundsEffective,
        double avgAlliesAliveFrac,
        double avgAlliesStandingFrac,
        int runs,
        Interval winRateCi) {}
