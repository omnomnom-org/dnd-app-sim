package org.omnomnom.dnd.sim.domain.scenario;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.content.ContentSource;
import org.omnomnom.dnd.sim.domain.content.build.Fillers;
import org.omnomnom.dnd.sim.domain.content.build.Role;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterCatalog;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterTemplate;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.opt.evaluation.EvalResult;
import org.omnomnom.dnd.sim.domain.opt.evaluation.PartyEvalResult;
import org.omnomnom.dnd.sim.domain.opt.evaluation.PartyEvaluator;
import org.omnomnom.dnd.sim.domain.opt.evaluation.SoloEvaluator;
import org.omnomnom.dnd.sim.domain.opt.genome.Genomes;
import org.omnomnom.dnd.sim.domain.opt.genome.MartialCatalog;
import org.omnomnom.dnd.sim.testsupport.ReferenceBuilds;

/**
 * The spread of heroes the scenario libraries are measured with, played on them through the evaluators with the
 * evaluators' own seeds. Solo: the twelve {@link ReferenceBuilds}. Party: the reference party (the tank filler in its
 * own slot, so that every member is a filler) and each of the twelve builds in the slot of its role, in each of the
 * three templates. The same engine gives the same figures every time: nothing here draws a number of its own.
 */
final class Spread {

    /** The name of the hero that makes a party the reference party. */
    static final String REFERENCE_PARTY = "reference party";

    /**
     * What one hero did in one scenario.
     *
     * @param library {@code solo}, or the party template's id
     * @param monsters the scenario's enemies
     * @param alliesAlive the share of the hero's allies not dead at the end; 1 in a solo scenario
     * @param alliesStanding the share of the hero's allies standing at the end; 1 in a solo scenario
     */
    record Played(int level, String library, String scenario, List<MonsterTemplate> monsters, int xp, int budget, String hero, double winRate,
            double rounds, double alliesAlive, double alliesStanding) {}

    /**
     * What a spread made of one library, or of the three party templates' libraries pooled. A hero's library mean is
     * its mean win rate over the cells it played; a cell is a scenario, for a party a scenario of one template.
     *
     * @param mean the mean of the heroes' library means
     * @param heroesInside the heroes whose library mean lies strictly between 0.05 and 0.95
     * @param deadCells the cells every hero wins 0.95 or more of, or every hero 0.05 or less: they tell no two heroes apart
     */
    record Summary(int heroes, int cells, double mean, String weakest, double weakestMean, String strongest, double strongestMean,
            int heroesInside, int deadCells) {

        double span() {
            return strongestMean - weakestMean;
        }
    }

    /** A win rate at or below which a cell is lost by a hero for good, and its mirror for one it always wins. */
    static final double NEVER = 0.05;
    static final double ALWAYS = 0.95;

    static Summary summarize(List<Played> played) {
        Map<String, Double> byHero = played.stream()
                .collect(Collectors.groupingBy(Played::hero, LinkedHashMap::new, Collectors.averagingDouble(Played::winRate)));
        Map<String, List<Played>> byCell = played.stream()
                .collect(Collectors.groupingBy(p -> p.library() + " " + p.scenario(), LinkedHashMap::new, Collectors.toList()));
        // On equal means the first hero of the spread is named, so the summary does not depend on the order of a map.
        String weakest = null;
        String strongest = null;
        for (Map.Entry<String, Double> hero : byHero.entrySet()) {
            if (weakest == null || hero.getValue() < byHero.get(weakest)) {
                weakest = hero.getKey();
            }
            if (strongest == null || hero.getValue() > byHero.get(strongest)) {
                strongest = hero.getKey();
            }
        }
        int inside = (int) byHero.values().stream().filter(mean -> mean > NEVER && mean < ALWAYS).count();
        int dead = (int) byCell.values().stream()
                .filter(cell -> cell.stream().allMatch(p -> p.winRate() >= ALWAYS) || cell.stream().allMatch(p -> p.winRate() <= NEVER))
                .count();
        double mean = byHero.values().stream().mapToDouble(Double::doubleValue).average().orElseThrow();
        return new Summary(byHero.size(), byCell.size(), mean, weakest, byHero.get(weakest), strongest, byHero.get(strongest), inside, dead);
    }

    /** A hero of the spread: its name, how to make it and the party slot it takes. */
    private record Hero(String name, Function<String, Combatant> factory, Role role) {}

    static final String SOLO = "solo";

    private final ContentSource source;
    private final MonsterCatalog monsters;

    Spread(ContentSource source) {
        this.source = source;
        this.monsters = MonsterCatalog.load(source);
    }

    private List<Hero> builds(MartialCatalog catalog) {
        List<Hero> out = new ArrayList<>();
        for (ReferenceBuilds.Build b : ReferenceBuilds.ALL) {
            out.add(new Hero(b.name(), id -> Genomes.build(b.genome(), catalog, id), b.role()));
        }
        return out;
    }

    /** Every class build in every solo scenario of a level, {@code runs} times each. */
    List<Played> solo(int level, int runs) {
        MartialCatalog catalog = MartialCatalog.load(source, monsters, level);
        List<Hero> heroes = builds(catalog);
        record Task(Scenario scenario, Hero hero) {}
        List<Task> tasks = new ArrayList<>();
        catalog.scenarios().forEach(s -> heroes.forEach(h -> tasks.add(new Task(s, h))));
        return tasks.parallelStream().map(t -> {
            EvalResult r = SoloEvaluator.evaluate(t.hero().factory(), List.of(t.scenario()), runs);
            return new Played(level, SOLO, t.scenario().id(), t.scenario().plan(), t.scenario().xp(), t.scenario().budget(), t.hero().name(),
                    r.winRate(), r.avgRounds(), 1, 1);
        }).toList();
    }

    /** The reference party and every class build in its slot, in every party scenario of a level for each template. */
    List<Played> party(int level, int runs) {
        MartialCatalog catalog = MartialCatalog.load(source, monsters, level);
        Map<Role, Fillers.Filler> fillers = Fillers.load(source, level);
        List<Hero> heroes = new ArrayList<>();
        Fillers.Filler tank = fillers.get(Role.TANK);
        heroes.add(new Hero(REFERENCE_PARTY, id -> tank.make(id, Side.PARTY, new Cell(0, 0)), Role.TANK));
        heroes.addAll(builds(catalog));
        record Task(PartyTemplate template, PartyScenario scenario, Hero hero) {}
        List<Task> tasks = new ArrayList<>();
        for (PartyTemplate template : PartyTemplate.ALL) {
            for (PartyScenario s : PartyScenarios.load(monsters, source.xpByChallengeRating(), template.roles().size(), level)) {
                heroes.forEach(h -> tasks.add(new Task(template, s, h)));
            }
        }
        return tasks.parallelStream().map(t -> {
            PartyEvaluator.Harness harness = new PartyEvaluator.Harness(fillers, Map.of(t.scenario().partySize(), List.of(t.scenario())));
            PartyEvalResult r = PartyEvaluator.evaluate(t.hero().factory(), harness, t.hero().role(), List.of(t.template()), runs);
            return new Played(level, t.template().id(), t.scenario().id(), t.scenario().plan(), t.scenario().xp(), t.scenario().budget(),
                    t.hero().name(), r.winRate(), r.avgRounds(), r.avgAlliesAliveFrac(), r.avgAlliesStandingFrac());
        }).toList();
    }
}
