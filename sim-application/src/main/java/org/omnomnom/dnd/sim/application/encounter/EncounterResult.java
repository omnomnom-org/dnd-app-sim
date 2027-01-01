package org.omnomnom.dnd.sim.application.encounter;

import java.util.List;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.opt.evaluation.Interval;
import org.omnomnom.dnd.sim.domain.opt.report.Engine;
import org.omnomnom.dnd.sim.domain.opt.genome.Genome;
import org.omnomnom.dnd.sim.domain.scenario.EncounterDifficulty;

/**
 * Aggregate results of an encounter simulation.
 *
 * @param level the request's level; null when it named none
 * @param avgRoundsEffective a loss counts as the round cap
 * @param members every combatant, party first then enemies
 * @param log one run's full event log, or null when not requested
 * @param engine the rules and libraries that played the runs
 * @param difficulty how big the fight is for the party by the rules' XP budgets
 * @param challenge what was made of the request's challenge; null for a request without one
 * @param story what the fights were like; null for a request that did not ask
 * @param storyFights the fights asked for round by round, in the order asked; null for a request that asked for none
 */
public record EncounterResult(
        long seed,
        Integer level,
        String map,
        int runs,
        int roundCap,
        Interval winRate,
        double avgRounds,
        double avgRoundsEffective,
        List<MemberStats> members,
        CombatLog log,
        Engine engine,
        EncounterDifficulty difficulty,
        ChallengeView challenge,
        Story story,
        List<ToldFight> storyFights) {

    /** What the runs gave, before the fight is sized. */
    EncounterResult(long seed, Integer level, String map, int runs, int roundCap, Interval winRate, double avgRounds,
            double avgRoundsEffective, List<MemberStats> members, CombatLog log, Engine engine) {
        this(seed, level, map, runs, roundCap, winRate, avgRounds, avgRoundsEffective, members, log, engine, null, null, null, null);
    }

    /** This answer with what its fights were like and with single ones round by round, each if that was asked for. */
    EncounterResult telling(Story told, List<ToldFight> fights) {
        return new EncounterResult(seed, level, map, runs, roundCap, winRate, avgRounds, avgRoundsEffective, members, log, engine,
                difficulty, challenge, told, fights);
    }

    /** This answer with the size of its fight. */
    EncounterResult sized(EncounterDifficulty size, ChallengeView picked) {
        return new EncounterResult(seed, level, map, runs, roundCap, winRate, avgRounds, avgRoundsEffective, members, log, engine,
                size, picked, story, storyFights);
    }

    /**
     * Per-combatant means over all runs, attributed from the event log.
     *
     * @param level the level the member named, else null
     * @param hero what was played, for a hero somebody put together, else null
     * @param genome the effective (repaired) genome for builds without a level, else null
     * @param avgDamageDealt attacks, opportunity attacks, spells, legendary actions and abilities that force a saving
     *     throw
     * @param avgHpFracRetained 0 when downed
     * @param survivalRate fraction of runs the combatant was not dead; one at 0 Hit Points survived
     * @param standingRate fraction of runs the combatant ended standing: conscious, not dead and above 0 Hit Points
     */
    public record MemberStats(
            String id,
            String name,
            Side side,
            Integer level,
            HeroView hero,
            Genome genome,
            double avgDamageDealt,
            double avgHealingDone,
            double avgBuffAssists,
            double avgActionsDenied,
            double avgHpFracRetained,
            double survivalRate,
            double standingRate) {}

    /** The event log of one run. */
    public record CombatLog(int runIndex, int rounds, Side winner, List<CombatEvent> events) {}
}
