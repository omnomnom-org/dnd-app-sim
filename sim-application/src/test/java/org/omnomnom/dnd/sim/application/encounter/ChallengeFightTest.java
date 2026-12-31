package org.omnomnom.dnd.sim.application.encounter;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.assertj.core.api.InstanceOfAssertFactories.type;

import java.util.List;
import java.util.stream.IntStream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.omnomnom.dnd.sim.adapter.out.content.SqliteContentSource;
import org.omnomnom.dnd.sim.application.content.ContentCatalogs;
import org.omnomnom.dnd.sim.application.encounter.EncounterCommand.EnemyGroup;
import org.omnomnom.dnd.sim.application.error.BadRequestException;
import org.omnomnom.dnd.sim.application.error.SimException;
import org.omnomnom.dnd.sim.application.error.UnprocessableException;
import org.omnomnom.dnd.sim.application.evaluation.GenomeInput;
import org.omnomnom.dnd.sim.application.execution.SimulationExecutor;
import org.omnomnom.dnd.sim.domain.content.build.Role;
import org.omnomnom.dnd.sim.domain.opt.genome.BuildClass;
import org.omnomnom.dnd.sim.domain.scenario.Difficulty;
import org.omnomnom.dnd.sim.domain.scenario.EncounterDifficulty.Budget;
import org.omnomnom.dnd.sim.domain.scenario.Shape;

/** A request that names how big its fight is: the monsters are picked, played, and said. */
class ChallengeFightTest {

    static ContentCatalogs catalogs;
    static SimulationExecutor executor;
    static EncounterService service;

    @BeforeAll
    static void load() {
        try (SqliteContentSource source = SqliteContentSource.open()) {
            catalogs = ContentCatalogs.load(source);
        }
        executor = new SimulationExecutor(1, 4);
        service = new EncounterService(catalogs, executor);
    }

    @AfterAll
    static void close() {
        executor.close();
    }

    // ---- helpers -------------------------------------------------------------------------------

    private static List<PartyMemberSpec> heroes(int... levels) {
        BuildClass[] classes = {BuildClass.FIGHTER, BuildClass.ROGUE, BuildClass.CLERIC, BuildClass.WIZARD};
        return IntStream.range(0, levels.length)
                .<PartyMemberSpec>mapToObj(i -> new PartyMemberSpec.Hero(null, null, levels[i], null, null,
                        GenomeInput.of(classes[i % classes.length])))
                .toList();
    }

    private static EncounterResult fight(Integer level, List<PartyMemberSpec> party, List<EnemyGroup> enemies, String scenario, String map,
            ChallengeSpec challenge) {
        return service.simulate(new EncounterCommand(level, party, enemies, scenario, map, 20, 5L, 50, true, 0, challenge));
    }

    private static EncounterResult challenged(List<PartyMemberSpec> party, ChallengeSpec challenge) {
        return fight(null, party, null, null, null, challenge);
    }

    private static ChallengeSpec of(Difficulty difficulty, int percent, Shape shape) {
        return new ChallengeSpec(null, difficulty, null, percent, shape, 0);
    }

    private static ChallengeSpec rating(double cr, Shape shape) {
        return new ChallengeSpec(cr, null, null, 0, shape, 0);
    }

    private static List<EnemyGroup> sentBack(ChallengeView view) {
        return view.enemies().stream().map(e -> new EnemyGroup(e.monsterSlug(), e.count())).toList();
    }

    // ---- tests ---------------------------------------------------------------------------------

    @Test
    void thePickedMonstersSentBackAsEnemiesGiveTheSameFight() {
        List<PartyMemberSpec> party = heroes(5, 5, 5, 5);
        EncounterResult picked = challenged(party, of(Difficulty.HIGH, 25, Shape.MIXED));
        EncounterResult named = fight(null, party, sentBack(picked.challenge()), null, null, null);

        assertThat(picked.challenge().enemies()).hasSize(2);
        assertThat(named.challenge()).isNull();
        assertThat(named).usingRecursiveComparison().ignoringFields("challenge").isEqualTo(picked);
        assertThat(picked.log().events()).isNotEmpty();
    }

    @Test
    void theRosterIsBuiltWithTheContentAndNotForARequest() {
        assertThat(catalogs.challengeRoster()).isSameAs(catalogs.challengeRoster());
    }

    @Test
    void theBudgetIsThatOfEveryCharactersOwnLevel() {
        EncounterResult result = challenged(heroes(1, 5, 20), of(null, 0, null));

        assertThat(result.difficulty().budget()).isEqualTo(new Budget(6_950, 14_025, 23_200));
        assertThat(result.challenge().budget()).isEqualTo(14_025);
        assertThat(result.challenge().xp()).isEqualTo(result.difficulty().xp()).isPositive().isLessThanOrEqualTo(14_025);
    }

    @Test
    void aMemberThatNamesNoLevelCountsAtTheRequestsLevel() {
        List<PartyMemberSpec> party = List.of(new PartyMemberSpec.Build(null, GenomeInput.of(BuildClass.FIGHTER)),
                new PartyMemberSpec.Filler("aid", Role.HEALER, null, null),
                new PartyMemberSpec.Filler("shield", Role.TANK, null, 3));

        EncounterResult result = fight(5, party, null, null, null, of(Difficulty.LOW, 0, null));

        // Two of level 5 at 500 and one of level 3 at 150.
        assertThat(result.challenge().budget()).isEqualTo(1_150);
    }

    @ParameterizedTest
    @CsvSource({"0.125,25", "0.25,50", "0.5,100", "1,200", "2,450", "3,700", "4,1100", "5,1800", "6,2300", "7,2900", "8,3900", "9,5000",
            "10,5900", "11,7200", "12,8400", "13,10000", "14,11500", "15,13000", "16,15000", "17,18000", "19,22000", "20,25000",
            "21,33000", "22,41000", "23,50000", "24,62000", "30,155000"})
    void everyRatingThePageOffersIsOneMonsterOfThatRating(double cr, int xp) {
        ChallengeView view = challenged(heroes(5, 5, 5, 5), rating(cr, Shape.SINGLE)).challenge();

        assertThat(view.enemies()).singleElement().satisfies(enemy -> assertThat(enemy).extracting(ChallengeView.Enemy::cr,
                ChallengeView.Enemy::count).containsExactly(cr, 1));
        assertThat(view).extracting(ChallengeView::budget, ChallengeView::xp, ChallengeView::reachedPercent, ChallengeView::percent,
                ChallengeView::shape, ChallengeView::sameAsUnchanged).containsExactly(xp, xp, 0, 0, Shape.SINGLE, true);
    }

    @Test
    void aRatingWithoutAShapeIsOneMonster() {
        ChallengeView view = challenged(heroes(5, 5, 5, 5), rating(5, null)).challenge();

        assertThat(view.shape()).isEqualTo(Shape.SINGLE);
        assertThat(view.xp()).isEqualTo(1_800);
    }

    @ParameterizedTest
    @CsvSource({"5,PACK,1800,1800,0", "5,SWARM,1800,1800,0", "5,MIXED,1800,1700,-6", "3,PACK,700,600,-14", "8,MIXED,3900,3600,-8"})
    void withARatingAGroupSpendsUpToTheXpOfOneMonsterOfItAndSaysHowFarItIsFromThat(
            double cr, Shape shape, int budget, int xp, int reached) {
        ChallengeView view = challenged(heroes(5, 5, 5, 5), rating(cr, shape)).challenge();

        assertThat(view).extracting(ChallengeView::shape, ChallengeView::budget, ChallengeView::xp, ChallengeView::reachedPercent)
                .containsExactly(shape, budget, xp, reached);
    }

    @ParameterizedTest
    @CsvSource({"18", "25", "29", "0", "5.5"})
    void aRatingNoMonsterHasIsRefusedWithThoseThatSomeHave(double cr) {
        List<PartyMemberSpec> party = heroes(5);

        assertThatThrownBy(() -> challenged(party, rating(cr, null)))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("1/8, 1/4, 1/2, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16, 17, 19, 20, 21, 22,"
                        + " 23, 24, 30")
                .asInstanceOf(type(BadRequestException.class))
                .satisfies(e -> assertThat(e.errors()).extracting(SimException.FieldError::field).containsExactly("challenge.cr"));
    }

    @ParameterizedTest
    @CsvSource({"Infinity", "-Infinity", "1e300"})
    void aNumberFarFromEveryRatingIsNotWrittenOut(double cr) {
        List<PartyMemberSpec> party = heroes(5);

        assertThatThrownBy(() -> challenged(party, rating(cr, null)))
                .isInstanceOf(BadRequestException.class)
                .hasMessageStartingWith("no monster to pick has that Challenge Rating; there are monsters of");
    }

    @ParameterizedTest
    @CsvSource({"SINGLE,single monster", "PACK,pack", "SWARM,swarm", "MIXED,mixed group"})
    void aNamedShapeThatDoesNotFitIsCalledByItsName(Shape shape, String called) {
        // Low less three quarters is 12 XP for one hero of level 1, below the cheapest monster to pick.
        List<PartyMemberSpec> alone = heroes(1);
        ChallengeSpec tiny = of(Difficulty.LOW, -75, shape);

        assertThatThrownBy(() -> challenged(alone, tiny))
                .hasMessage("No " + called + " fits a budget of 12 XP for this party. Ask for a bigger fight or another kind of group.");
    }

    @Test
    void theShapesAreTriedOnlyForACallerWhoNamesNone() {
        // One hero of level 1 at Low has 50 XP: two monsters of 25 fit, a leader with followers does not.
        List<PartyMemberSpec> alone = heroes(1);
        ChallengeSpec mixed = of(Difficulty.LOW, 0, Shape.MIXED);

        assertThat(challenged(alone, of(Difficulty.LOW, 0, null)).challenge().shape()).isEqualTo(Shape.PACK);
        assertThatThrownBy(() -> challenged(alone, mixed))
                .isInstanceOf(UnprocessableException.class)
                .hasMessage("No mixed group fits a budget of 50 XP for this party. Ask for a bigger fight or another kind of group.")
                .asInstanceOf(type(UnprocessableException.class))
                .satisfies(e -> assertThat(e.errors()).extracting(SimException.FieldError::field, SimException.FieldError::code)
                        .containsExactly(tuple("challenge.shape", "no-fitting-monsters")));
    }

    @Test
    void aBudgetNoMonsterFitsIsRefusedWithTheBudget() {
        List<PartyMemberSpec> alone = heroes(1);
        ChallengeSpec tiny = of(Difficulty.LOW, -75, null);

        assertThatThrownBy(() -> challenged(alone, tiny))
                .isInstanceOf(UnprocessableException.class)
                .hasMessage("No monsters fit a budget of 12 XP for this party. Ask for a bigger fight.")
                .asInstanceOf(type(UnprocessableException.class))
                .satisfies(e -> assertThat(e.errors()).extracting(SimException.FieldError::field).containsExactly("challenge"));
    }

    @Test
    void thePercentageSaysWhetherItChangedTheFight() {
        List<PartyMemberSpec> party = heroes(5, 5, 5, 5);
        // 3,000 XP at Moderate: the one monster is of 2,900, and the next is of 3,900.
        ChallengeView plain = challenged(party, of(Difficulty.MODERATE, 0, Shape.SINGLE)).challenge();
        ChallengeView tenMore = challenged(party, of(Difficulty.MODERATE, 10, Shape.SINGLE)).challenge();
        ChallengeView halfMore = challenged(party, of(Difficulty.MODERATE, 50, Shape.SINGLE)).challenge();

        assertThat(plain).extracting(ChallengeView::xp, ChallengeView::reachedPercent, ChallengeView::sameAsUnchanged)
                .containsExactly(2_900, -3, true);
        assertThat(tenMore).extracting(ChallengeView::percent, ChallengeView::budget, ChallengeView::xp, ChallengeView::sameAsUnchanged)
                .containsExactly(10, 3_000, 2_900, true);
        assertThat(halfMore).extracting(ChallengeView::budget, ChallengeView::xp, ChallengeView::reachedPercent,
                ChallengeView::sameAsUnchanged).containsExactly(3_000, 3_900, 30, false);
    }

    @Test
    void anXpBudgetIsTakenAsNamedAndAVariantTakesAnotherMonster() {
        List<PartyMemberSpec> party = heroes(5, 5, 5, 5);
        ChallengeView first = challenged(party, new ChallengeSpec(null, null, 1_800, 0, Shape.SINGLE, 0)).challenge();
        ChallengeView second = challenged(party, new ChallengeSpec(null, null, 1_800, 0, Shape.SINGLE, 1)).challenge();

        assertThat(List.of(first, second)).extracting(ChallengeView::budget, ChallengeView::xp)
                .containsOnly(tuple(1_800, 1_800));
        assertThat(first.enemies()).isNotEqualTo(second.enemies());
    }

    @Test
    void whetherThePercentageChangedTheFightIsSaidOfTheVariantAskedFor() {
        List<PartyMemberSpec> party = heroes(5, 5, 5, 5);
        // 1,890 XP buys the monster of 1,800 that 1,800 buys, for every variant.
        ChallengeView first = challenged(party, new ChallengeSpec(null, null, 1_800, 0, Shape.SINGLE, 0)).challenge();
        ChallengeView second = challenged(party, new ChallengeSpec(null, null, 1_800, 0, Shape.SINGLE, 1)).challenge();
        ChallengeView more = challenged(party, new ChallengeSpec(null, null, 1_800, 5, Shape.SINGLE, 1)).challenge();

        assertThat(more.enemies()).isEqualTo(second.enemies()).isNotEqualTo(first.enemies());
        assertThat(more.sameAsUnchanged()).isTrue();
    }

    @Test
    void moreMonstersThanTheMapHoldsAreStillRefused() {
        List<PartyMemberSpec> six = heroes(11, 11, 11, 11, 11, 11);
        ChallengeSpec swarm = of(Difficulty.MODERATE, 0, Shape.SWARM);

        assertThatThrownBy(() -> fight(null, six, null, null, "open-field", swarm))
                .isInstanceOf(UnprocessableException.class)
                .asInstanceOf(type(UnprocessableException.class))
                .satisfies(e -> assertThat(e.errors()).extracting(SimException.FieldError::field, SimException.FieldError::code)
                        .containsExactly(tuple("challenge", "over-capacity")));
    }

    @Test
    void moreNamedEnemiesThanTheMapHoldsAreLaidAtTheEnemies() {
        List<PartyMemberSpec> party = heroes(11);
        List<EnemyGroup> crowd = List.of(new EnemyGroup("goblin-minion", 18));

        assertThatThrownBy(() -> fight(null, party, crowd, null, "open-field", null))
                .asInstanceOf(type(UnprocessableException.class))
                .satisfies(e -> assertThat(e.errors()).extracting(SimException.FieldError::field).containsExactly("enemies"));
    }

    @Test
    void aChallengeBesideEnemiesOrAScenarioIsRefused() {
        List<PartyMemberSpec> party = heroes(5);
        List<EnemyGroup> troll = List.of(new EnemyGroup("troll", 1));
        ChallengeSpec moderate = of(null, 0, null);

        assertThatThrownBy(() -> fight(null, party, troll, null, null, moderate))
                .hasMessage("give exactly one of enemies, scenarioId or challenge");
        assertThatThrownBy(() -> fight(5, party, null, "solo-l5-single-low", null, moderate))
                .hasMessage("give exactly one of enemies, scenarioId or challenge");
    }

    @Test
    void theSizeOfTheFightIsSaidForNamedEnemiesAndForAScenarioToo() {
        List<PartyMemberSpec> party = heroes(5, 5, 5, 5);

        EncounterResult named = fight(null, party, List.of(new EnemyGroup("troll", 2)), null, null, null);
        EncounterResult library = fight(5, party, null, "party-l5-swarm-high", null, null);

        assertThat(named.difficulty().xp()).isEqualTo(3_600);
        assertThat(named.difficulty().rating().code()).isEqualTo("high");
        assertThat(library.difficulty().rating().code()).isEqualTo("high");
        assertThat(library.challenge()).isNull();
    }
}
