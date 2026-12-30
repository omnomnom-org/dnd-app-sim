package org.omnomnom.dnd.sim.application.evaluation;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.omnomnom.dnd.sim.application.content.ContentCatalogs;
import org.omnomnom.dnd.sim.application.error.UnprocessableException;
import org.omnomnom.dnd.sim.application.execution.SimLimits;
import org.omnomnom.dnd.sim.application.execution.SimulationExecutor;
import org.omnomnom.dnd.sim.domain.content.build.Role;
import org.omnomnom.dnd.sim.domain.core.Coded;
import org.omnomnom.dnd.sim.domain.opt.campaign.Campaign;
import org.omnomnom.dnd.sim.domain.opt.evaluation.EvalResult;
import org.omnomnom.dnd.sim.domain.opt.evaluation.Interval;
import org.omnomnom.dnd.sim.domain.opt.evaluation.Objectives;
import org.omnomnom.dnd.sim.domain.opt.evaluation.PartyEvalResult;
import org.omnomnom.dnd.sim.domain.opt.evaluation.PartyEvaluator;
import org.omnomnom.dnd.sim.domain.opt.evaluation.SoloEvaluator;
import org.omnomnom.dnd.sim.domain.opt.genome.Genome;
import org.omnomnom.dnd.sim.domain.opt.genome.Genomes;
import org.omnomnom.dnd.sim.domain.opt.report.Engine;
import org.omnomnom.dnd.sim.domain.opt.report.Reports;
import org.omnomnom.dnd.sim.domain.opt.report.RolePresets;
import org.omnomnom.dnd.sim.domain.rng.Seeds;
import org.omnomnom.dnd.sim.domain.scenario.PartyTemplate;

/**
 * Evaluates one build across the level's scenario library (the CLI {@code eval}) and scores its adventuring day (the
 * CLI {@code campaign} for a single build).
 *
 * <p>The evaluators' random seeds depend only on the scenario and run index (common random numbers), so a request
 * {@code seed} only drives the completion of an under-specified genome; it is echoed so the exact build can be
 * reproduced.
 */
public final class EvaluationService {

    public enum Context implements Coded {
        SOLO("solo"),
        PARTY("party");

        private final String code;

        Context(String code) {
            this.code = code;
        }

        @Override
        public String code() {
            return code;
        }
    }

    /**
     * @param role labels the result and picks the party slot; null or {@code equal} for none
     * @param runsPerScenario null for the default: 16 solo; 12 party, or 24 at a level whose party libraries have one
     *     difficulty
     */
    public record EvalCommand(int level, GenomeInput genome, Context context, String role, Integer runsPerScenario, Long seed) {}

    /**
     * @param winRate 95% interval (Wilson)
     * @param objectives the named objective vector, higher is better
     * @param ci present for the solo context only
     * @param metrics what the objectives do not show: real rounds, and for a party how its other members ended
     * @param engine the rules and libraries that played the fights
     */
    public record EvalOutcome(
            String description,
            int level,
            Context context,
            long seed,
            Genome genome,
            int runs,
            Interval winRate,
            Map<String, Double> objectives,
            Confidence ci,
            Metrics metrics,
            Engine engine,
            List<String> warnings) {}

    public record Confidence(Interval damage, Interval hpRetained) {}

    /**
     * The figures of an evaluation that are no objective. A figure the context does not have is null.
     *
     * @param avgRounds mean rounds the fights lasted, won or lost
     * @param avgRoundsEffective mean rounds with a loss counted as the round cap (the efficiency objective, negated)
     * @param avgHpFracOnWin solo only: mean Hit Point fraction the hero kept in the fights it won
     * @param avgAlliesAliveFrac party only: mean share of the hero's allies not dead at the end; one at 0 Hit Points
     *     is alive
     * @param avgAlliesStandingFrac party only: mean share of the hero's allies standing at the end, that is conscious
     * @param avgBuffAssists party only: mean count of attack rolls the hero's buffs added to and attacks its Haste gave,
     *     whatever came of them; no part of the support objective
     * @param avgBuffTaken party only: mean Hit Points those attacks took away that would have missed, or not been made, without
     *     the buff; a part of the support objective, the rest being the Hit Points the hero restored
     */
    public record Metrics(
            double avgRounds, double avgRoundsEffective, Double avgHpFracOnWin, Double avgAlliesAliveFrac, Double avgAlliesStandingFrac,
            Double avgBuffAssists, Double avgBuffTaken) {}

    public record CampaignCommand(int level, GenomeInput genome, int days, Long seed) {}

    /** @param engine the rules and libraries that played the days */
    public record CampaignOutcome(
            long seed, Genome genome, Interval dayWinRate, double avgEncountersCleared, int encountersPerDay, int days, Engine engine) {}

    private final ContentCatalogs catalogs;
    private final SimulationExecutor executor;
    private final SimLimits limits;

    public EvaluationService(ContentCatalogs catalogs, SimulationExecutor executor) {
        this(catalogs, executor, SimLimits.defaults());
    }

    public EvaluationService(ContentCatalogs catalogs, SimulationExecutor executor, SimLimits limits) {
        this.catalogs = catalogs;
        this.executor = executor;
        this.limits = limits;
    }

    /** The party slot a role's hero fills; roles with no slot (generalist, equal) fall back to the controller. */
    static Role heroRoleFor(String role) {
        for (Role r : Role.values()) {
            if (r.code().equals(role)) {
                return r;
            }
        }
        return Role.CONTROLLER;
    }

    /** Validate a role name: a preset or {@code equal}. */
    public static void requireKnownRole(String role) {
        if (role != null && !role.equals("equal") && !RolePresets.names().contains(role)) {
            throw new UnprocessableException("unknown-role", "unknown role: " + role, "role");
        }
    }

    private static int defaultRuns(Context context, int level) {
        return context == Context.PARTY ? PartyEvaluator.defaultRunsPerScenario(level) : SoloEvaluator.DEFAULT_RUNS_PER_SCENARIO;
    }

    public EvalOutcome evaluate(EvalCommand cmd) {
        ContentCatalogs.LevelContent level = catalogs.level(cmd.level());
        requireKnownRole(cmd.role());
        int runs = cmd.runsPerScenario() != null ? cmd.runsPerScenario() : defaultRuns(cmd.context(), cmd.level());
        // The effective value is checked, defaults included, as campaign and optimize do.
        SimLimits.require(runs, limits.evalRunsPerScenario(), "runs", "runs per scenario");
        long seed = cmd.seed() != null ? cmd.seed() : Seeds.randomSeed();
        Genome genome = GenomeResolver.resolve(cmd.genome(), level.martial(), seed, "genome");
        String description = Reports.describe(genome, level.martial());
        List<String> warnings = new ArrayList<>();

        if (cmd.context() == Context.PARTY) {
            PartyEvalResult r = executor.call(() -> PartyEvaluator.evaluate(
                    id -> Genomes.build(genome, level.martial(), id), level.partyHarness(), heroRoleFor(cmd.role()), PartyTemplate.ALL, runs));
            return new EvalOutcome(description, cmd.level(), Context.PARTY, seed, genome, r.runs(), r.winRateCi(),
                    named(Objectives.of(r)), null,
                    new Metrics(r.avgRounds(), r.avgRoundsEffective(), null, r.avgAlliesAliveFrac(), r.avgAlliesStandingFrac(),
                            r.avgHeroBuffAssists(), r.avgHeroBoosted()),
                    Engine.current(), warnings);
        }
        if (cmd.role() != null && RolePresets.PARTY_ONLY.contains(cmd.role())) {
            warnings.add("role '" + cmd.role() + "' draws on control and support, which only carry signal in the party context");
        }
        EvalResult r = executor.call(() -> SoloEvaluator.evaluate(id -> Genomes.build(genome, level.martial(), id), level.martial().scenarios(), runs));
        return new EvalOutcome(description, cmd.level(), Context.SOLO, seed, genome, r.runs(), r.ci().winRate(), named(Objectives.of(r)),
                new Confidence(r.ci().damage(), r.ci().hpRetained()),
                new Metrics(r.avgRounds(), r.avgRoundsEffective(), r.avgHpFracOnWin(), null, null, null, null), Engine.current(), warnings);
    }

    public CampaignOutcome campaign(CampaignCommand cmd) {
        ContentCatalogs.LevelContent level = catalogs.level(cmd.level());
        SimLimits.require(cmd.days(), limits.campaignDays(), "days", "simulated days");
        long seed = cmd.seed() != null ? cmd.seed() : Seeds.randomSeed();
        Genome genome = GenomeResolver.resolve(cmd.genome(), level.martial(), seed, "genome");
        Campaign.Result r = executor.call(() -> Campaign.evaluateAdventuringDay(genome, level.martial(), cmd.days(), seed));
        return new CampaignOutcome(seed, genome, r.dayWinRateCi(), r.avgEncountersCleared(), r.encountersPerDay(), r.days(), Engine.current());
    }

    static Map<String, Double> named(double[] objectives) {
        Map<String, Double> out = new LinkedHashMap<>();
        for (int i = 0; i < Objectives.NAMES.size(); i++) {
            out.put(Objectives.NAMES.get(i), objectives[i]);
        }
        return out;
    }
}
