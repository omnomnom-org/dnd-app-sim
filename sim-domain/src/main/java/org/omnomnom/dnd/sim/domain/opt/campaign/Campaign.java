package org.omnomnom.dnd.sim.domain.opt.campaign;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.IntToLongFunction;
import java.util.function.UnaryOperator;
import org.omnomnom.dnd.sim.domain.ai.TacticalPolicy;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.Encounter;
import org.omnomnom.dnd.sim.domain.combat.event.EventSink;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.opt.evaluation.Interval;
import org.omnomnom.dnd.sim.domain.opt.evaluation.SoloEvaluator;
import org.omnomnom.dnd.sim.domain.opt.evaluation.Stats;
import org.omnomnom.dnd.sim.domain.opt.genome.Genome;
import org.omnomnom.dnd.sim.domain.opt.genome.Genomes;
import org.omnomnom.dnd.sim.domain.opt.genome.MartialCatalog;
import org.omnomnom.dnd.sim.domain.opt.report.Reports;
import org.omnomnom.dnd.sim.domain.rng.LabeledRandom;
import org.omnomnom.dnd.sim.domain.rng.Seeds;
import org.omnomnom.dnd.sim.domain.scenario.Scenario;

/**
 * Campaign-path scoring: the adventuring day. Where the solo and party evaluators score a single encounter (the nova
 * view), this runs a sequence of encounters on one hero without a long rest, only short rests between, so long-rest
 * resources (spell slots, Rage, Sorcery Points) and its {@link HitDice} deplete across the day while short-rest resources
 * (Warlock Pact slots, Monk Focus) and at-will options carry the build. That separates a nova build from a sustained one.
 */
public final class Campaign {

    private Campaign() {}

    public static final int DEFAULT_DAYS = 16;
    /** The stream of the day that the hero's Hit Dice are rolled from. */
    private static final String HIT_DICE = SoloEvaluator.HERO_ID + ":hit-dice";

    /**
     * @param dayWinRate fraction of days the hero cleared every encounter and survived
     * @param avgEncountersCleared mean encounters cleared before the hero fell
     * @param encountersPerDay encounters in a day
     */
    public record Result(double dayWinRate, double avgEncountersCleared, int encountersPerDay, int days, Interval dayWinRateCi) {}

    public static Result evaluateAdventuringDay(Genome genome, MartialCatalog catalog) {
        return evaluateAdventuringDay(genome, catalog, DEFAULT_DAYS);
    }

    /**
     * Run the catalog's day ({@code MartialCatalog.dayScenarios}: one fight of each shape of the level's library, at its
     * lowest difficulty), in order, on one persisted hero per day with a short rest between encounters.
     *
     * @param days simulated days, each a fresh hero running the sequence
     */
    public static Result evaluateAdventuringDay(Genome genome, MartialCatalog catalog, int days) {
        return evaluateAdventuringDay(genome, catalog, days, null);
    }

    /**
     * As above, with a root seed. With a null seed fight {@code i} of day {@code d} is seeded from {@code ("day", d, i)},
     * as upstream does; with a seed it is seeded from {@code ("day", seed, d, i)}, so different seeds sample different
     * days while every build under one seed still faces the same enemy rolls (common random numbers).
     */
    public static Result evaluateAdventuringDay(Genome genome, MartialCatalog catalog, int days, Long seed) {
        List<Scenario> scenarios = catalog.dayScenarios();
        int perDay = scenarios.size();
        List<Double> cleared = new ArrayList<>();
        int wins = 0;

        for (int day = 0; day < days; day++) {
            int clearedCount = playDay(genome, catalog, day, seed);
            cleared.add((double) clearedCount);
            if (clearedCount == perDay) {
                wins++;
            }
        }
        return new Result(days > 0 ? (double) wins / days : 0, Stats.mean(cleared), perDay, days, Stats.wilsonInterval(wins, days));
    }

    /** One day of a fresh hero: how many of its fights it cleared. */
    private static int playDay(Genome genome, MartialCatalog catalog, int day, Long seed) {
        Combatant hero = Genomes.build(genome, catalog, SoloEvaluator.HERO_ID);
        HitDice hitDice = new HitDice(hero.level(), catalog.classByName(genome.classSlug()).hitDieSides(),
                new LabeledRandom(seedOf(seed, day)).stream(HIT_DICE));
        return clearedInOrder(hero, hitDice, catalog.dayScenarios(), i -> seedFor(seed, day, i));
    }

    /**
     * The hero runs the scenarios in order, resting briefly between them, until one is not cleared: the day ends when it falls, is
     * turned to stone or fails to clear a fight, and there is no rest after that.
     *
     * @param seeds what each fight is seeded with, by its place in the day
     * @return how many it cleared
     */
    static int clearedInOrder(Combatant hero, HitDice hitDice, List<Scenario> scenarios, IntToLongFunction seeds) {
        int clearedCount = 0;
        for (Scenario scenario : scenarios) {
            if (clearedCount > 0) {
                rest(hero, hitDice, clearedCount == scenarios.size() - 1);
            }
            if (!clears(hero, scenario, seeds.applyAsLong(clearedCount))) {
                break;
            }
            clearedCount++;
        }
        return clearedCount;
    }

    /**
     * The hour between two fights. The fight is over first, with all it did to the hero: what kept it from regaining Hit
     * Points does not outlast the fight, and it rests in its own form. Then a Short Rest: its resources come back, and it
     * spends Hit Dice; long-rest resources stay depleted.
     *
     * @param lastOfTheDay whether only one fight is left: a recovery that comes once a day is used now or never
     */
    static void rest(Combatant hero, HitDice hitDice, boolean lastOfTheDay) {
        hero.leaveTheFight();
        hero.clearForm();
        hero.shortRest(lastOfTheDay);
        hitDice.spendOn(hero);
    }

    /** Day {@code day} itself, apart from its fights: what is rolled between them. */
    static long seedOf(Long seed, int day) {
        return seed == null ? Seeds.seedFrom("day", day) : Seeds.seedFrom("day", seed, day);
    }

    /** Fight {@code i} of day {@code day}: upstream's seeding without a root seed, else keyed by it too. */
    static long seedFor(Long seed, int day, int i) {
        return seed == null ? Seeds.seedFrom("day", day, i) : Seeds.seedFrom("day", seed, day, i);
    }

    /** Whether the hero wins the fight and is still standing. */
    private static boolean clears(Combatant hero, Scenario scenario, long seed) {
        hero.setPosition(scenario.heroStart());
        List<Combatant> all = new ArrayList<>();
        all.add(hero);
        all.addAll(scenario.spawnEnemies());
        Encounter.RunResult res = Encounter.builder(scenario.grid(), all, new LabeledRandom(seed))
                .policyFor(c -> TacticalPolicy.DEFAULT)
                .sink(EventSink.NOOP)
                .build()
                .run(SoloEvaluator.ROUND_CAP);
        return res.winner() == Side.PARTY && hero.isStillStanding();
    }

    /**
     * Annotate a report with each build's adventuring-day win rate, so the one-shot ranking can be read against
     * campaign viability. Only the reported builds (front and leaderboard) are simulated, keyed by genome so a build in
     * both is run once.
     */
    public static Reports.Report annotate(Reports.Report report, MartialCatalog catalog, int days) {
        return annotate(report, catalog, days, null);
    }

    /**
     * As above, with a root seed for the days (null for upstream's seeding); see {@link #evaluateAdventuringDay}. The
     * day rates are played by the running engine and written beside the report's stored numbers, so the caller has to
     * make sure the report was made by the running engine: the report keeps the engine it has.
     */
    public static Reports.Report annotate(Reports.Report report, MartialCatalog catalog, int days, Long seed) {
        Map<String, Double> cache = new HashMap<>();
        UnaryOperator<List<Reports.Entry>> annotateAll = entries -> entries.stream()
                .map(e -> {
                    double rate = cache.computeIfAbsent(e.key(),
                            k -> evaluateAdventuringDay(e.genome(), catalog, days, seed).dayWinRate());
                    return new Reports.Entry(e.key(), e.rank(), e.genome(), e.description(), e.metrics(), e.objectives(),
                            e.weightedScore(), rate);
                })
                .toList();
        return new Reports.Report(report.version(), report.runKey(), report.config(), report.objectiveNames(),
                report.objectiveBounds(), report.weights(), annotateAll.apply(report.paretoFront()), annotateAll.apply(report.leaderboard()),
                report.engine());
    }
}
