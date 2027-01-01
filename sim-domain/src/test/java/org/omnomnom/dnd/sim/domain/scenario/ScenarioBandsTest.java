package org.omnomnom.dnd.sim.domain.scenario;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.omnomnom.dnd.sim.adapter.out.content.SqliteContentSource;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterCatalog;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterTemplate;
import org.omnomnom.dnd.sim.domain.opt.evaluation.PartyEvaluator;
import org.omnomnom.dnd.sim.domain.opt.evaluation.SoloEvaluator;
import org.omnomnom.dnd.sim.testsupport.ReferenceBuilds;

/**
 * The check of the scenario libraries against measurement. The rule that sizes an encounter never looks at an outcome;
 * this test does: it plays the spread of {@link Spread} on the libraries and asserts that they still tell heroes
 * apart. The fights use the evaluators' own seeds, so the same engine gives the same figures and the test cannot
 * flicker.
 *
 * <p>The bands, and what was measured inside them when they were fixed, are in docs/scenarios.md. <b>When a band
 * fails</b> after a change to a fight, do not edit a monster, a count, a map, the roster or the band: run
 * {@code ./gradlew :sim-domain:scenarioCensus}, read which level left its band, and follow "When a band fails" there.
 * The one thing that may change is the set of difficulties a kind of library is built at, for each level, by the rule
 * given there.
 */
class ScenarioBandsTest {

    /** Runs a scenario: no more than the evaluators' defaults, enough for bands this wide (see docs/scenarios.md). */
    static final int SOLO_RUNS = 16;
    static final int PARTY_RUNS = 8;

    /** The runs of a party scenario, shared among the difficulties of the level: {@link #PARTY_RUNS} where there are two. */
    private static int partyRuns(int level) {
        return PARTY_RUNS * 2 / PartyScenarios.difficulties(level).size();
    }

    private static final String ADVICE = ": see \"When a band fails\" in docs/scenarios.md";

    static SqliteContentSource source;
    static MonsterCatalog monsters;
    static Spread spread;

    @BeforeAll
    static void open() {
        source = SqliteContentSource.open();
        monsters = MonsterCatalog.load(source);
        spread = new Spread(source);
    }

    @AfterAll
    static void close() {
        source.close();
    }

    @ParameterizedTest
    @ValueSource(ints = {3, 5, 11, 17})
    void theSoloLibraryTellsTheTwelveClassBuildsApart(int level) {
        Spread.Summary solo = Spread.summarize(spread.solo(level, SOLO_RUNS));
        String at = "solo, level " + level + ", " + solo + ADVICE;
        assertThat(solo.heroes()).isEqualTo(12);
        assertThat(solo.mean()).as("the mean win rate of the spread, " + at).isBetween(0.30, 0.70);
        assertThat(solo.span()).as("the strongest build's library mean less the weakest's, " + at).isGreaterThanOrEqualTo(0.40);
        assertThat(solo.heroesInside()).as("builds that neither always nor never win, " + at).isGreaterThanOrEqualTo(10);
        assertThat(solo.deadCells()).as("scenarios every build wins or every build loses, " + at).isLessThanOrEqualTo(1);
    }

    @ParameterizedTest
    @ValueSource(ints = {3, 5, 11, 17})
    void thePartyLibrariesTellTheReferencePartyAndTheTwelveBuildsApart(int level) {
        Spread.Summary party = Spread.summarize(spread.party(level, partyRuns(level)));
        String at = "party, level " + level + ", the three templates pooled, " + party + ADVICE;
        assertThat(party.heroes()).isEqualTo(13);
        int cells = PartyTemplate.ALL.stream()
                .mapToInt(template -> PartyScenarios.load(monsters, source.xpByChallengeRating(), template.roles().size(), level).size())
                .sum();
        assertThat(party.cells()).as("one cell for each template and scenario, " + at).isEqualTo(cells);
        assertThat(party.mean()).as("the mean win rate of the spread, " + at).isBetween(0.35, 0.85);
        assertThat(party.span()).as("the strongest hero's library mean less the weakest's, " + at).isGreaterThanOrEqualTo(0.10);
        assertThat(party.heroesInside()).as("heroes that neither always nor never win, " + at).isEqualTo(13);
        assertThat(party.deadCells()).as("cells of template and scenario every hero wins or every hero loses, " + at)
                .isLessThanOrEqualTo(cells / 3);
    }

    private static Set<MonsterRoster.Kind> kinds(List<List<MonsterTemplate>> plans) {
        return plans.stream().flatMap(List::stream).map(MonsterRoster::kindOf).collect(Collectors.toSet());
    }

    /** A party library of a level and a size. */
    private record PartyLibrary(int level, int partySize) {}

    /**
     * The party libraries without a monster that attacks an area, written down so that they are seen. Four characters of
     * level 5 have a budget at High, and of level 17 at Moderate, that buys no monster with an area from the roster
     * (docs/scenarios.md, "What stays weak"). The parties of one and two are in no evaluation.
     */
    private static final Set<PartyLibrary> WITHOUT_AN_AREA = Set.of(new PartyLibrary(5, 4), new PartyLibrary(17, 4),
            new PartyLibrary(3, 1), new PartyLibrary(5, 1), new PartyLibrary(11, 1), new PartyLibrary(3, 2), new PartyLibrary(17, 2));

    @Test
    void thePartyLibrariesWithoutAnAreaAreTheseAndNoOthers() {
        Map<Double, Integer> xpByCr = source.xpByChallengeRating();
        Set<PartyLibrary> without = Stream.of(3, 5, 11, 17)
                .flatMap(level -> IntStream.rangeClosed(1, 6).mapToObj(size -> new PartyLibrary(level, size)))
                .filter(library -> !kinds(PartyScenarios.load(monsters, xpByCr, library.partySize(), library.level()).stream()
                        .map(PartyScenario::plan).toList()).contains(MonsterRoster.Kind.AREA))
                .collect(Collectors.toSet());
        assertThat(without).as("say it in docs/scenarios.md when one closes or opens").isEqualTo(WITHOUT_AN_AREA);
    }

    /** A library of melee monsters only would reward armor and nothing else; one without an area never tests a save. */
    @ParameterizedTest
    @ValueSource(ints = {3, 5, 11, 17})
    void everyLibraryHasItsShapesAndItsKindsOfMonster(int level) {
        Map<Double, Integer> xpByCr = source.xpByChallengeRating();
        List<Scenario> solo = ScenarioLibrary.load(monsters, xpByCr, level);
        assertThat(solo).extracting(Scenario::shape).containsOnly(Shape.SINGLE, Shape.PACK, Shape.SWARM, Shape.MIXED)
                .contains(Shape.SINGLE, Shape.PACK, Shape.SWARM, Shape.MIXED);
        Set<MonsterRoster.Kind> soloKinds = kinds(solo.stream().map(Scenario::plan).toList());
        assertThat(soloKinds).as("solo, level %d", level).contains(MonsterRoster.Kind.MELEE, MonsterRoster.Kind.RANGED);
        if (level >= 11) {
            assertThat(soloKinds).as("solo, level %d", level).contains(MonsterRoster.Kind.AREA);
        }
        for (PartyTemplate template : PartyTemplate.ALL) {
            List<PartyScenario> party = PartyScenarios.load(monsters, xpByCr, template.roles().size(), level);
            assertThat(party).extracting(PartyScenario::shape).as("%s, level %d", template.id(), level)
                    .containsOnly(Shape.PACK, Shape.SWARM, Shape.MIXED).contains(Shape.PACK, Shape.SWARM, Shape.MIXED);
            Set<MonsterRoster.Kind> partyKinds = kinds(party.stream().map(PartyScenario::plan).toList());
            assertThat(partyKinds).as("%s, level %d", template.id(), level).contains(MonsterRoster.Kind.MELEE, MonsterRoster.Kind.RANGED);
            if (WITHOUT_AN_AREA.contains(new PartyLibrary(level, template.roles().size()))) {
                assertThat(partyKinds).as("%s, level %d: the gap closed, say so in docs/scenarios.md", template.id(), level)
                        .isNotEmpty().doesNotContain(MonsterRoster.Kind.AREA);
            } else {
                assertThat(partyKinds).as("%s, level %d", template.id(), level).contains(MonsterRoster.Kind.AREA);
            }
        }
    }

    /** The bands are measured with no more runs than an evaluation plays by default; the spread is the twelve builds. */
    @Test
    void theSpreadIsTheTwelveClassBuildsAndTheBandsUseNoMoreRunsThanAnEvaluation() {
        assertThat(ReferenceBuilds.ALL).extracting(b -> b.genome().classSlug().code())
                .containsExactly("fighter", "barbarian", "rogue", "ranger", "paladin", "monk", "wizard", "cleric", "bard", "sorcerer",
                        "warlock", "druid");
        assertThat(ReferenceBuilds.ALL).extracting(ReferenceBuilds.Build::name)
                .containsExactlyElementsOf(ReferenceBuilds.ALL.stream().map(b -> b.genome().classSlug().code()).toList());
        assertThat(SOLO_RUNS).isLessThanOrEqualTo(SoloEvaluator.DEFAULT_RUNS_PER_SCENARIO);
        for (int level : new int[] {3, 5, 11, 17}) {
            assertThat(partyRuns(level)).as("level %d", level).isLessThanOrEqualTo(PartyEvaluator.defaultRunsPerScenario(level));
        }
    }

    /** The summary itself, on a hand-made spread: the figures the bands are asserted on. */
    @Test
    void aSummaryNamesTheWeakestAndStrongestHeroAndCountsDeadCells() {
        List<Spread.Played> played = List.of(
                played("a", "strong", 1.0), played("a", "middle", 0.95), played("a", "weak", 0.96),
                played("b", "strong", 0.9), played("b", "middle", 0.5), played("b", "weak", 0.0),
                played("c", "strong", 0.05), played("c", "middle", 0.0), played("c", "weak", 0.04));
        Spread.Summary s = Spread.summarize(played);
        assertThat(s.heroes()).isEqualTo(3);
        assertThat(s.cells()).isEqualTo(3);
        assertThat(s.strongest()).isEqualTo("strong");
        assertThat(s.strongestMean()).isCloseTo(0.65, within(1e-9));
        assertThat(s.weakest()).isEqualTo("weak");
        assertThat(s.weakestMean()).isCloseTo(1.0 / 3, within(1e-9));
        assertThat(s.span()).isCloseTo(0.65 - 1.0 / 3, within(1e-9));
        assertThat(s.mean()).isCloseTo((0.65 + 1.45 / 3 + 1.0 / 3) / 3, within(1e-9));
        assertThat(s.heroesInside()).isEqualTo(3);
        // "a" is won by everybody (0.95 counts), "c" lost by everybody (0.05 counts); "b" tells them apart.
        assertThat(s.deadCells()).isEqualTo(2);
        assertThat(Spread.summarize(List.of(played("a", "x", 0.95), played("a", "y", 0.05), played("a", "z", 0.5))))
                .satisfies(edge -> {
                    assertThat(edge.heroesInside()).as("a library mean of exactly 0.05 or 0.95 is not inside").isEqualTo(1);
                    assertThat(edge.deadCells()).isZero();
                });
    }

    private static Spread.Played played(String scenario, String hero, double winRate) {
        return new Spread.Played(3, Spread.SOLO, scenario, List.of(), 0, 0, hero, winRate, 0, 1, 1);
    }
}
