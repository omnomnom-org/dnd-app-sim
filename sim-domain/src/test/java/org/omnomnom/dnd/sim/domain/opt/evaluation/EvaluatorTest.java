package org.omnomnom.dnd.sim.domain.opt.evaluation;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.omnomnom.dnd.sim.adapter.out.content.SqliteContentSource;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.HeroHabits;
import org.omnomnom.dnd.sim.domain.content.build.ClassKit;
import org.omnomnom.dnd.sim.domain.content.build.Fillers;
import org.omnomnom.dnd.sim.domain.content.build.Role;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterCatalog;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.opt.genome.BuildClass;
import org.omnomnom.dnd.sim.domain.opt.genome.Genomes;
import org.omnomnom.dnd.sim.domain.opt.genome.MartialCatalog;
import org.omnomnom.dnd.sim.domain.scenario.Difficulty;
import org.omnomnom.dnd.sim.domain.scenario.MapLayout;
import org.omnomnom.dnd.sim.domain.scenario.Maps;
import org.omnomnom.dnd.sim.domain.scenario.PartyScenario;
import org.omnomnom.dnd.sim.domain.scenario.PartyScenarios;
import org.omnomnom.dnd.sim.domain.scenario.PartyTemplate;
import org.omnomnom.dnd.sim.domain.scenario.Scenario;
import org.omnomnom.dnd.sim.domain.scenario.ScenarioLibrary;
import org.omnomnom.dnd.sim.domain.scenario.Shape;
import org.omnomnom.dnd.sim.testsupport.ReferenceBuilds;

/** Edge cases and invariants of the evaluators that the comparison with the golden file does not reach. */
class EvaluatorTest {

    static SqliteContentSource source;
    static MonsterCatalog monsters;
    static Map<Role, Fillers.Filler> fillers;
    static List<Scenario> level3;

    @BeforeAll
    static void open() {
        source = SqliteContentSource.open();
        monsters = MonsterCatalog.load(source);
        fillers = Fillers.load(source, 5);
        level3 = ScenarioLibrary.load(monsters, source.xpByChallengeRating(), 3);
    }

    @AfterAll
    static void close() {
        source.close();
    }

    private static Function<String, Combatant> tank() {
        return id -> fillers.get(Role.TANK).make(id, Side.PARTY, Cell.of(0, 0));
    }

    @Test
    void defaultsAreSixteenSoloRunsAndTwelvePartyRunsPerScenario() {
        EvalResult solo = SoloEvaluator.evaluate(tank(), level3.subList(0, 2));
        assertThat(solo.runs()).isEqualTo(2 * 16);

        List<PartyScenario> alone = PartyScenarios.load(monsters, source.xpByChallengeRating(), 1, 5);
        PartyEvaluator.Harness harness = new PartyEvaluator.Harness(fillers, Map.of(1, alone));
        PartyTemplate single = new PartyTemplate("solo", List.of(Role.TANK), Role.TANK, 1);
        PartyEvalResult party = PartyEvaluator.evaluate(tank(), harness, Role.TANK, List.of(single), 12);
        assertThat(party.runs()).isPositive().isEqualTo(alone.size() * 12);
        assertThat(PartyEvaluator.evaluate(tank(), new PartyEvaluator.Harness(fillers, Map.of()))).extracting(PartyEvalResult::runs)
                .isEqualTo(0);
        // The default evaluation spans all three reference parties, six scenarios each at level 3, 12 runs each.
        PartyEvaluator.Harness full = PartyEvaluator.Harness.load(fillers, monsters, source.xpByChallengeRating(), 3);
        assertThat(PartyEvaluator.evaluate(tank(), full).runs()).isEqualTo(3 * 6 * 12);
    }

    /**
     * Where a level's party libraries have one difficulty in place of two: half the scenarios, twice the runs, as many fights. A
     * shape is played 24 times at every level.
     */
    @Test
    void aLevelWithHalfTheScenariosPlaysEachTwiceAsOften() {
        for (int level = 1; level <= 20; level++) {
            assertThat(PartyEvaluator.defaultRunsPerScenario(level) * PartyScenarios.difficulties(level).size()).as("level %d", level)
                    .isEqualTo(24);
        }
        PartyEvaluator.Harness full = PartyEvaluator.Harness.load(fillers, monsters, source.xpByChallengeRating(), 5);
        int scenarios = PartyTemplate.ALL.stream().mapToInt(t -> full.scenariosByPartySize().get(t.roles().size()).size()).sum();
        assertThat(PartyEvaluator.evaluate(tank(), full).runs()).isPositive().isEqualTo(scenarios * PartyEvaluator.defaultRunsPerScenario(5));
        assertThat(PartyEvaluator.evaluate(tank(), full, Role.TANK, PartyTemplate.ALL, 2).runs()).isPositive().isEqualTo(scenarios * 2);
    }

    @Test
    void noScenariosGivesAnEmptyResultWithTheUninformativeInterval() {
        EvalResult r = SoloEvaluator.evaluate(tank(), List.of(), 5);
        assertThat(r.runs()).isZero();
        assertThat(r.winRate()).isZero();
        assertThat(r.ci().winRate().lo()).isZero();
        assertThat(r.ci().winRate().hi()).isEqualTo(1);
    }

    @Test
    void oneRunReportsItsOwnOutcome() {
        // A level-5 Champion tank beats the first scenario of the level 3 library, one grimlock, in the first CRN run.
        Scenario grimlock = level3.get(0);
        assertThat(grimlock.id()).isEqualTo("solo-l3-single-easy");
        EvalResult r = SoloEvaluator.evaluate(tank(), List.of(grimlock), 1);
        assertThat(r.runs()).isEqualTo(1);
        assertThat(r.winRate()).isEqualTo(1.0);
        assertThat(r.avgHpFracOnWin()).isPositive();
        assertThat(r.fitness()).isGreaterThan(100 * 1.0 - 50 * 0.1 - 1);
    }

    @Test
    void aSoloPartyOfOneHasNoAlliesSoTheyAreAllAlive() {
        PartyEvaluator.Harness harness = new PartyEvaluator.Harness(fillers, Map.of(1, PartyScenarios.load(monsters, source.xpByChallengeRating(), 1, 5)));
        PartyTemplate single = new PartyTemplate("solo", List.of(Role.TANK), Role.TANK, 1);
        PartyEvalResult r = PartyEvaluator.evaluate(tank(), harness, Role.TANK, List.of(single), 2);
        assertThat(r.runs()).isPositive().isEqualTo(harness.scenariosByPartySize().get(1).size() * 2);
        assertThat(r.avgAlliesAliveFrac()).isEqualTo(1.0);
        assertThat(r.winRate()).isBetween(0.0, 1.0);
    }

    @Test
    void anUnderLeveledPartyLosesAlliesToTheBoss() {
        // Level-5 characters against the level-17 encounters: the lone ally does not always survive.
        Map<Role, Fillers.Filler> high = fillers;
        PartyTemplate duo = new PartyTemplate("duo", List.of(Role.TANK, Role.HEALER), Role.TANK, 1);
        PartyEvaluator.Harness harness = new PartyEvaluator.Harness(high, Map.of(2, PartyScenarios.load(monsters, source.xpByChallengeRating(), 2, 17)));
        Function<String, Combatant> hero = id -> high.get(Role.TANK).make(id, Side.PARTY, Cell.of(0, 0));
        PartyEvalResult r = PartyEvaluator.evaluate(hero, harness, Role.TANK, List.of(duo), 12);
        assertThat(r.runs()).isPositive().isEqualTo(harness.scenariosByPartySize().get(2).size() * 12);
        // With one ally, the fraction alive is 0 or 1 per run; the level 17 encounters kill some.
        assertThat(r.avgAlliesAliveFrac()).isLessThan(1.0).isGreaterThanOrEqualTo(0.0);
    }

    @Test
    void aFullPartyReportsTheFractionOfAlliesAlive() {
        PartyEvaluator.Harness harness = PartyEvaluator.Harness.load(fillers, monsters, source.xpByChallengeRating(), 5);
        PartyEvalResult r = PartyEvaluator.evaluate(tank(), harness, Role.TANK, List.of(PartyTemplate.R4), 2);
        assertThat(r.runs()).isPositive().isEqualTo(harness.scenariosByPartySize().get(4).size() * 2);
        assertThat(r.avgAlliesAliveFrac()).isBetween(0.0, 1.0);
    }

    /** A party scenario on the party field against so many of one monster, for a party of {@code partySize}. */
    private static PartyEvaluator.Harness against(String slug, int count, int partySize) {
        MapLayout map = Maps.PARTY_FIELD;
        PartyScenario scenario = new PartyScenario("test-" + slug, 5, Difficulty.HIGH, Shape.PACK, partySize, 0, 0, map.grid(), map.partyStarts(),
                Collections.nCopies(count, monsters.require(slug)), map.enemyStarts().subList(0, count));
        return new PartyEvaluator.Harness(fillers, Map.of(partySize, List.of(scenario)));
    }

    @Test
    void aWipedPartyHasAlliesAliveAndNoneStanding() {
        // Twelve fire giants against four level-5 characters: the fight ends when the last of them drops to 0 Hit
        // Points, before anyone can fail three death saves.
        PartyEvalResult r = PartyEvaluator.evaluate(tank(), against("fire-giant", 12, 4), Role.TANK, List.of(PartyTemplate.R4), 6);
        assertThat(r.winRate()).isZero();
        assertThat(r.avgAlliesStandingFrac()).isZero();
        assertThat(r.avgAlliesAliveFrac()).isGreaterThan(0.5);
        // A loss counts as the round cap in the efficiency objective; the fights themselves were short.
        assertThat(r.avgRoundsEffective()).isEqualTo(PartyEvaluator.ROUND_CAP);
        assertThat(r.avgRounds()).isBetween(1.0, 10.0);
    }

    @Test
    void aPartyThatWinsWithAMemberDownHasFewerAlliesStandingThanAlive() {
        PartyEvalResult r = PartyEvaluator.evaluate(tank(), against("owlbear", 5, 4), Role.TANK, List.of(PartyTemplate.R4), 12);
        assertThat(r.winRate()).isGreaterThan(0.5);
        assertThat(r.avgAlliesStandingFrac()).isLessThan(r.avgAlliesAliveFrac()).isGreaterThan(0.0);
        assertThat(r.avgAlliesAliveFrac()).isLessThanOrEqualTo(1.0);
        // Every fight was won or lost well before the cap, and a won fight counts its own rounds in both figures.
        assertThat(r.avgRounds()).isLessThanOrEqualTo(r.avgRoundsEffective()).isLessThan(PartyEvaluator.ROUND_CAP);
    }

    @Test
    void aHeroWithoutAlliesHasThemAllStanding() {
        PartyTemplate single = new PartyTemplate("solo", List.of(Role.TANK), Role.TANK, 1);
        PartyEvalResult r = PartyEvaluator.evaluate(tank(), against("fire-giant", 3, 1), Role.TANK, List.of(single), 2);
        assertThat(r.winRate()).isZero();
        assertThat(r.avgAlliesStandingFrac()).isEqualTo(1.0);
        assertThat(r.avgAlliesAliveFrac()).isEqualTo(1.0);
    }

    /**
     * The bard of level 11 helps few attacks, with Bless and Haste, and each of them takes much: how many they were and what they
     * were worth cannot be taken for one another. The worth is what counts as support, beside the Hit Points it restored.
     */
    @Test
    void supportIsWhatTheHeroRestoredAndWhatItsBuffsWereWorth() {
        ReferenceBuilds.Build bard = ReferenceBuilds.ALL.stream().filter(b -> b.name().equals("bard")).findFirst().orElseThrow();
        // The spells of this bard are those of rules version 25: what its buffs are measured on is that list.
        MartialCatalog catalog = MartialCatalog.load(source, monsters, 11)
                .with(BuildClass.BARD, ClassKit.load(source, "bard", 11, HeroHabits.RULES_25));
        PartyEvaluator.Harness harness = PartyEvaluator.Harness.load(Fillers.load(source, 11), monsters, source.xpByChallengeRating(), 11);

        PartyEvalResult r = PartyEvaluator.evaluate(id -> Genomes.build(bard.genome(), catalog, id), harness, bard.role(), PartyTemplate.ALL, 2);

        assertThat(r.avgHeroBuffAssists()).isPositive();
        assertThat(r.avgHeroBoosted()).as("the Hit Points, not the count").isGreaterThan(3 * r.avgHeroBuffAssists());
        assertThat(r.avgHeroHealing()).isPositive();
        assertThat(r.avgHeroSupport()).isEqualTo(r.avgHeroHealing() + r.avgHeroBoosted());
    }

    @Test
    void objectivesAreOrientedHigherIsBetterInTheDocumentedOrder() {
        EvalResult solo = new EvalResult(0, 0.5, 0, 0.4, 30, 6, 9, 2, 10, null);
        assertThat(Objectives.of(solo)).containsExactly(0.5, 30, 0.4, -9, 2, 0);
        // Real rounds (6) and the share of allies standing (0.25) are reported and are no objective.
        // Nor is the count of buffed attacks (3); support is the 4 Hit Points restored and the 5 that buffs took.
        PartyEvalResult party = new PartyEvalResult(0.5, 30, 4, 3, 5, 9, 2, 0.4, 6, 9, 1, 0.25, 10, null);
        assertThat(Objectives.of(party)).containsExactly(0.5, 30, 0.4, -9, 2, 9);
        assertThat(Objectives.NAMES).containsExactly("reliability", "offense", "survival", "efficiency", "control", "support");
    }
}
