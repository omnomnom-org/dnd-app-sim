package org.omnomnom.dnd.sim.domain.opt.evaluation;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.function.Predicate;
import org.omnomnom.dnd.sim.domain.ai.TacticalPolicy;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.Encounter;
import org.omnomnom.dnd.sim.domain.content.build.Fillers;
import org.omnomnom.dnd.sim.domain.content.build.Role;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterCatalog;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.rng.LabeledRandom;
import org.omnomnom.dnd.sim.domain.rng.Seeds;
import org.omnomnom.dnd.sim.domain.scenario.PartyScenario;
import org.omnomnom.dnd.sim.domain.scenario.PartyScenarios;
import org.omnomnom.dnd.sim.domain.scenario.PartyTemplate;

/**
 * Runs a hero inside the reference parties against party-scaled encounters, under common random numbers, and
 * attributes metrics to the hero, including the support signal (Hit Points restored, and those its buffs took away) and
 * control that a solo evaluation cannot produce. Aggregated across the party templates (R6, R4, R3).
 */
public final class PartyEvaluator {

    /** The runs of a scenario when nobody asks for a number, at a level whose party libraries have two difficulties. */
    public static final int DEFAULT_RUNS_PER_SCENARIO = 12;
    public static final int ROUND_CAP = 50;

    /** The default runs of one shape at a level, shared among the difficulties that the level's party libraries have. */
    private static final int DEFAULT_RUNS_PER_SHAPE = 2 * DEFAULT_RUNS_PER_SCENARIO;

    private PartyEvaluator() {}

    /**
     * The runs of a scenario of a level when nobody asks for a number. Where a party's library has one difficulty in
     * place of two it has half the scenarios, and each is played twice as often: a build is compared on as many fights.
     */
    public static int defaultRunsPerScenario(int level) {
        return DEFAULT_RUNS_PER_SHAPE / PartyScenarios.difficulties(level).size();
    }

    /** The harness assets for one hero level, built once and immutable afterwards. */
    public record Harness(Map<Role, Fillers.Filler> fillers, Map<Integer, List<PartyScenario>> scenariosByPartySize) {

        public Harness {
            fillers = Map.copyOf(fillers);
            scenariosByPartySize = Map.copyOf(scenariosByPartySize);
        }

        /** @param xpByCr XP by challenge rating value, from the content source: the encounters are sized by it */
        public static Harness load(Map<Role, Fillers.Filler> fillers, MonsterCatalog monsters, Map<Double, Integer> xpByCr, int level) {
            Map<Integer, List<PartyScenario>> bySize = new java.util.HashMap<>();
            for (PartyTemplate t : PartyTemplate.ALL) {
                bySize.computeIfAbsent(t.roles().size(), size -> PartyScenarios.load(monsters, xpByCr, size, level));
            }
            return new Harness(fillers, bySize);
        }

        /** The default runs of the level that the scenarios were built for. A harness without scenarios has no runs at all. */
        private int defaultRuns() {
            return scenariosByPartySize.values().stream().flatMap(List::stream).findFirst()
                    .map(s -> defaultRunsPerScenario(s.level()))
                    .orElse(DEFAULT_RUNS_PER_SCENARIO);
        }
    }

    public static PartyEvalResult evaluate(Function<String, Combatant> heroFactory, Harness harness) {
        return evaluate(heroFactory, harness, Role.CONTROLLER, PartyTemplate.ALL, harness.defaultRuns());
    }

    public static PartyEvalResult evaluate(
            Function<String, Combatant> heroFactory, Harness harness, Role heroRole, List<PartyTemplate> templates, int runsPerScenario) {
        List<Run> runs = new ArrayList<>();
        for (PartyTemplate template : templates) {
            for (PartyScenario scenario : harness.scenariosByPartySize().getOrDefault(template.roles().size(), List.of())) {
                for (int i = 0; i < runsPerScenario; i++) {
                    runs.add(fight(heroFactory, harness, heroRole, template, scenario, i));
                }
            }
        }
        return summarize(runs);
    }

    /** What one fight contributes to the evaluation, attributed to the hero. */
    private record Run(
            boolean won, double damage, double healing, double assists, double boosted, double denied, double heroHp, double rounds,
            double roundsEffective, double alliesAlive, double alliesStanding) {}

    private static Run fight(
            Function<String, Combatant> heroFactory, Harness harness, Role heroRole, PartyTemplate template, PartyScenario scenario,
            int runIndex) {
        LabeledRandom rng = new LabeledRandom(Seeds.seedFrom("party", template.id(), scenario.id(), runIndex));
        Combatant hero = heroFactory.apply(SoloEvaluator.HERO_ID);
        List<Combatant> party = PartyScenarios.assemble(harness.fillers(), template, hero, heroRole, scenario.partyCells());
        List<Combatant> all = new ArrayList<>(party);
        all.addAll(scenario.spawnEnemies());
        HeroTally tally = new HeroTally(SoloEvaluator.HERO_ID);
        Encounter.RunResult res = Encounter.builder(scenario.grid(), all, rng)
                .policyFor(c -> TacticalPolicy.DEFAULT)
                .sink(tally)
                .build()
                .run(ROUND_CAP);
        boolean won = res.winner() == Side.PARTY;
        double heroHp = hero.isStillStanding() ? (double) hero.hp() / hero.maxHp() : 0;
        return new Run(won, tally.taken(), tally.healing(), tally.buffAssists(), tally.boosted(), tally.actionsDenied(), heroHp, res.rounds(),
                won ? res.rounds() : ROUND_CAP, fractionOfAllies(party, hero, Combatant::isAlive),
                fractionOfAllies(party, hero, Combatant::isStillStanding));
    }

    /**
     * The share of the hero's allies, the other creatures of its side when the fight ends, that are in a state; 1 when
     * it has none. Alive is not dead, so an ally at 0 Hit Points is alive. Standing is in the fight: not dead, above 0
     * Hit Points and not of stone.
     */
    private static double fractionOfAllies(List<Combatant> party, Combatant hero, Predicate<Combatant> state) {
        long allies = party.stream().filter(c -> c != hero).count();
        long inState = party.stream().filter(c -> c != hero && state.test(c)).count();
        return allies > 0 ? (double) inState / allies : 1.0;
    }

    private static PartyEvalResult summarize(List<Run> runs) {
        int count = runs.size();
        int winCount = (int) runs.stream().filter(Run::won).count();
        double avgHealing = Stats.mean(Samples.column(runs, Run::healing));
        double avgBoosted = Stats.mean(Samples.column(runs, Run::boosted));
        return new PartyEvalResult(
                count > 0 ? (double) winCount / count : 0,
                Stats.mean(Samples.column(runs, Run::damage)),
                avgHealing,
                Stats.mean(Samples.column(runs, Run::assists)),
                avgBoosted,
                avgHealing + avgBoosted,
                Stats.mean(Samples.column(runs, Run::denied)),
                Stats.mean(Samples.column(runs, Run::heroHp)),
                Stats.mean(Samples.column(runs, Run::rounds)),
                Stats.mean(Samples.column(runs, Run::roundsEffective)),
                Stats.mean(Samples.column(runs, Run::alliesAlive)),
                Stats.mean(Samples.column(runs, Run::alliesStanding)),
                count,
                Stats.wilsonInterval(winCount, count));
    }
}
