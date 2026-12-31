package org.omnomnom.dnd.sim.domain.scenario;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.ToDoubleFunction;
import java.util.stream.Collectors;
import org.omnomnom.dnd.sim.adapter.out.content.SqliteContentSource;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterCatalog;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterTemplate;
import org.omnomnom.dnd.sim.domain.core.RulesVersion;
import org.omnomnom.dnd.sim.domain.opt.campaign.Campaign;
import org.omnomnom.dnd.sim.domain.opt.genome.MartialCatalog;
import org.omnomnom.dnd.sim.testsupport.ReferenceBuilds;

/**
 * Writes what the scenario libraries are worth as tests of a hero, as Markdown: the figures the bands of
 * {@link ScenarioBandsTest} are asserted on, every scenario with how the spread did in it, every build's library mean,
 * and the adventuring day. docs/scenarios.md holds the tables of one such run and says when to make another.
 *
 * <pre>
 * ./gradlew :sim-domain:scenarioCensus                               400 runs a solo scenario, 200 a party scenario
 * ./gradlew :sim-domain:scenarioCensus -PsoloRuns=16 -PpartyRuns=8   the run counts of the band test
 * </pre>
 *
 * <p>The fights use the evaluators' seeds, so the same engine and the same run counts write the same file.
 */
public final class ScenarioCensus {

    static final List<Integer> LEVELS = List.of(3, 5, 11, 17);

    private static final String ROW_END = " |\n";
    private static final String SEPARATOR = " | ";

    private final SqliteContentSource source;
    private final Spread spread;
    private final int soloRuns;
    private final int partyRuns;
    private final StringBuilder out = new StringBuilder();

    private ScenarioCensus(SqliteContentSource source, int soloRuns, int partyRuns) {
        this.source = source;
        this.spread = new Spread(source);
        this.soloRuns = soloRuns;
        this.partyRuns = partyRuns;
    }

    public static void main(String[] args) throws IOException {
        if (args.length != 3) {
            throw new IllegalArgumentException("usage: <file to write> <runs a solo scenario> <runs a party scenario>");
        }
        Path file = Path.of(args[0]);
        try (SqliteContentSource source = SqliteContentSource.open()) {
            ScenarioCensus census = new ScenarioCensus(source, Integer.parseInt(args[1]), Integer.parseInt(args[2]));
            Files.createDirectories(file.toAbsolutePath().getParent());
            Files.writeString(file, census.write());
        }
    }

    private static String f(double value) {
        return String.format(Locale.ROOT, "%.2f", value);
    }

    private static String monsters(List<MonsterTemplate> plan) {
        Map<String, Long> counts = plan.stream().collect(Collectors.groupingBy(MonsterTemplate::slug, LinkedHashMap::new, Collectors.counting()));
        return counts.entrySet().stream().map(e -> e.getValue() + " " + e.getKey()).collect(Collectors.joining(", "));
    }

    private void row(Object... cells) {
        out.append("| ");
        for (int i = 0; i < cells.length; i++) {
            out.append(i > 0 ? SEPARATOR : "").append(cells[i]);
        }
        out.append(ROW_END);
    }

    private void header(String... columns) {
        row((Object[]) columns);
        out.append("|").append("---|".repeat(columns.length)).append('\n');
    }

    private String write() {
        out.append("# Scenario census\n\n");
        out.append("Rules version ").append(RulesVersion.CURRENT).append(", library version ").append(LibraryVersion.CURRENT).append("; ")
                .append(soloRuns).append(" runs a solo scenario, ").append(partyRuns).append(" a party scenario. Solo: the twelve class builds of ")
                .append("`ReferenceBuilds`. Party: the reference party and each of the twelve builds in the slot of its role.\n\n");
        Map<Integer, List<Spread.Played>> solo = new LinkedHashMap<>();
        Map<Integer, List<Spread.Played>> party = new LinkedHashMap<>();
        for (int level : LEVELS) {
            solo.put(level, spread.solo(level, soloRuns));
            party.put(level, spread.party(level, partyRuns));
        }
        bands(solo, party);
        for (int level : LEVELS) {
            soloTable(level, solo.get(level));
            partyTable(level, party.get(level));
            builds(level, solo.get(level), party.get(level));
        }
        day();
        return out.toString();
    }

    private void bands(Map<Integer, List<Spread.Played>> solo, Map<Integer, List<Spread.Played>> party) {
        out.append("## The figures of the bands\n\n");
        header("Level", "Library", "Mean win rate", "Weakest hero", "Strongest hero", "Span", "Heroes inside 0.05 to 0.95", "Dead cells");
        for (int level : LEVELS) {
            bandRow(level, "solo", Spread.summarize(solo.get(level)));
            bandRow(level, "party, three templates pooled", Spread.summarize(party.get(level)));
            for (PartyTemplate template : PartyTemplate.ALL) {
                bandRow(level, "party " + template.id(),
                        Spread.summarize(party.get(level).stream().filter(p -> p.library().equals(template.id())).toList()));
            }
        }
        out.append('\n');
    }

    private void bandRow(int level, String library, Spread.Summary s) {
        row(level, library, f(s.mean()), f(s.weakestMean()) + " " + s.weakest(), f(s.strongestMean()) + " " + s.strongest(), f(s.span()),
                s.heroesInside() + " of " + s.heroes(), s.deadCells() + " of " + s.cells());
    }

    private static Spread.Played lowest(List<Spread.Played> cell) {
        return cell.stream().min((a, b) -> Double.compare(a.winRate(), b.winRate())).orElseThrow();
    }

    private static Spread.Played highest(List<Spread.Played> cell) {
        return cell.stream().max((a, b) -> Double.compare(a.winRate(), b.winRate())).orElseThrow();
    }

    private static double mean(List<Spread.Played> cell, ToDoubleFunction<Spread.Played> figure) {
        return cell.stream().mapToDouble(figure).average().orElseThrow();
    }

    private static Map<String, List<Spread.Played>> byCell(List<Spread.Played> played) {
        return played.stream().collect(Collectors.groupingBy(p -> p.library() + " " + p.scenario(), LinkedHashMap::new, Collectors.toList()));
    }

    private void soloTable(int level, List<Spread.Played> played) {
        out.append("## Level ").append(level).append(", solo\n\n");
        header("Scenario", "Monsters", "XP of budget", "Mean win rate", "Weakest build", "Strongest build", "Mean rounds");
        for (List<Spread.Played> cell : byCell(played).values()) {
            Spread.Played first = cell.get(0);
            row(first.scenario(), monsters(first.monsters()), first.xp() + " of " + first.budget(), f(mean(cell, Spread.Played::winRate)),
                    f(lowest(cell).winRate()) + " " + lowest(cell).hero(), f(highest(cell).winRate()) + " " + highest(cell).hero(),
                    String.format(Locale.ROOT, "%.1f", mean(cell, Spread.Played::rounds)));
        }
        out.append('\n');
    }

    private void partyTable(int level, List<Spread.Played> played) {
        out.append("## Level ").append(level).append(", party\n\n");
        header("Party", "Scenario", "Monsters", "XP of budget", "Reference party", "Mean of the spread", "Weakest hero", "Strongest hero",
                "Mean rounds", "Allies alive", "Allies standing");
        for (List<Spread.Played> cell : byCell(played).values()) {
            Spread.Played first = cell.get(0);
            Spread.Played reference = cell.stream().filter(p -> p.hero().equals(Spread.REFERENCE_PARTY)).findFirst().orElseThrow();
            row(first.library(), first.scenario(), monsters(first.monsters()), first.xp() + " of " + first.budget(), f(reference.winRate()),
                    f(mean(cell, Spread.Played::winRate)), f(lowest(cell).winRate()) + " " + lowest(cell).hero(),
                    f(highest(cell).winRate()) + " " + highest(cell).hero(),
                    String.format(Locale.ROOT, "%.1f", mean(cell, Spread.Played::rounds)), f(mean(cell, Spread.Played::alliesAlive)),
                    f(mean(cell, Spread.Played::alliesStanding)));
        }
        out.append('\n');
    }

    private void builds(int level, List<Spread.Played> solo, List<Spread.Played> party) {
        out.append("## Level ").append(level).append(", each hero's library mean\n\n");
        header("Hero", "Solo", "Party, pooled", "R6", "R4", "R3");
        Map<String, List<Spread.Played>> partyByHero = party.stream().collect(Collectors.groupingBy(Spread.Played::hero, LinkedHashMap::new, Collectors.toList()));
        Map<String, Double> soloByHero = solo.stream().collect(Collectors.groupingBy(Spread.Played::hero, Collectors.averagingDouble(Spread.Played::winRate)));
        for (Map.Entry<String, List<Spread.Played>> hero : partyByHero.entrySet()) {
            Object[] cells = new Object[3 + PartyTemplate.ALL.size()];
            cells[0] = hero.getKey();
            cells[1] = soloByHero.containsKey(hero.getKey()) ? f(soloByHero.get(hero.getKey())) : "";
            cells[2] = f(mean(hero.getValue(), Spread.Played::winRate));
            for (int i = 0; i < PartyTemplate.ALL.size(); i++) {
                String template = PartyTemplate.ALL.get(i).id();
                cells[3 + i] = f(mean(hero.getValue().stream().filter(p -> p.library().equals(template)).toList(), Spread.Played::winRate));
            }
            row(cells);
        }
        out.append('\n');
    }

    /** The day of each level: its four fights, and how many of the default number of days each class build clears. */
    private void day() {
        out.append("## The adventuring day\n\n").append(Campaign.DEFAULT_DAYS).append(" days a build, a short rest with Hit Dice before every fight but the first.\n\n");
        header("Level", "The day's fights", "Builds that clear a day", "Day win rate of each build");
        MonsterCatalog monsters = MonsterCatalog.load(source);
        for (int level : LEVELS) {
            MartialCatalog catalog = MartialCatalog.load(source, monsters, level);
            Map<String, Double> rates = new LinkedHashMap<>();
            for (ReferenceBuilds.Build build : ReferenceBuilds.ALL) {
                rates.put(build.name(), Campaign.evaluateAdventuringDay(build.genome(), catalog).dayWinRate());
            }
            row(level, catalog.dayScenarios().stream().map(Scenario::id).collect(Collectors.joining(", ")),
                    rates.values().stream().filter(rate -> rate > 0).count() + " of " + rates.size(),
                    rates.entrySet().stream().map(e -> e.getKey() + " " + f(e.getValue())).collect(Collectors.joining(", ")));
        }
    }
}
