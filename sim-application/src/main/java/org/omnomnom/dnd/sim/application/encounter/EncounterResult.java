package org.omnomnom.dnd.sim.application.encounter;

import java.util.List;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.opt.evaluation.Interval;
import org.omnomnom.dnd.sim.domain.opt.report.Engine;
import org.omnomnom.dnd.sim.domain.opt.genome.Genome;

/**
 * Aggregate results of an encounter simulation.
 *
 * @param avgRoundsEffective a loss counts as the round cap
 * @param members every combatant, party first then enemies
 * @param log one run's full event log, or null when not requested
 * @param engine the rules and libraries that played the runs
 */
public record EncounterResult(
        long seed,
        int level,
        String map,
        int runs,
        int roundCap,
        Interval winRate,
        double avgRounds,
        double avgRoundsEffective,
        List<MemberStats> members,
        CombatLog log,
        Engine engine) {

    /**
     * Per-combatant means over all runs, attributed from the event log.
     *
     * @param genome the effective (repaired) genome for build members, else null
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
