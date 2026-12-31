package org.omnomnom.dnd.sim.application.encounter;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.assertj.core.api.Assertions.tuple;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.omnomnom.dnd.sim.adapter.out.content.SqliteContentSource;
import org.omnomnom.dnd.sim.application.content.ContentCatalogs;
import org.omnomnom.dnd.sim.application.error.SimException.FieldError;
import org.omnomnom.dnd.sim.application.error.UnprocessableException;
import org.omnomnom.dnd.sim.application.evaluation.GenomeInput;
import org.omnomnom.dnd.sim.application.execution.SimulationExecutor;
import org.omnomnom.dnd.sim.domain.content.build.ClassKit;
import org.omnomnom.dnd.sim.domain.content.build.HeroChoices;
import org.omnomnom.dnd.sim.domain.content.build.ItemChoices;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
import org.omnomnom.dnd.sim.domain.opt.genome.BuildClass;
import org.omnomnom.dnd.sim.domain.opt.genome.Genomes;

/** A hero who brings the six scores it was created with (rolled, or bought with points) instead of the standard array. */
class HeroBaseScoresTest {

    private static final String GRAPPLER = "grappler";

    /** The standard array from the back, which no class's own build assigns. */
    private static final List<Integer> ASSIGNMENT = List.of(5, 4, 3, 2, 1, 0);

    private static ContentCatalogs catalogs;
    private static SimulationExecutor executor;
    private static EncounterService service;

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

    private static PartyMemberSpec.Hero hero(int level, BuildClass c, AbilityScores baseScores,
            PartyMemberSpec.BackgroundPick background, PartyMemberSpec.FeatPick... feats) {
        return new PartyMemberSpec.Hero(
                null, null, level, null, null, GenomeInput.of(c), List.of(), background, List.of(feats), baseScores, List.of(), null);
    }

    private static PartyMemberSpec.Hero assigned(int level, BuildClass c, List<Integer> assignment,
            PartyMemberSpec.BackgroundPick background, PartyMemberSpec.FeatPick... feats) {
        GenomeInput genome = new GenomeInput(c, assignment, null, null, null, null, null);
        return new PartyMemberSpec.Hero(null, null, level, null, null, genome, List.of(), background, List.of(feats), null, List.of(), null);
    }

    private static PartyMemberSpec.FeatPick other(String feat, String... raise) {
        return new PartyMemberSpec.FeatPick(feat, "other", null, null, List.of(raise), null, null);
    }

    private static PartyMemberSpec.FeatPick ofClass(String feat, int level, String... raise) {
        return new PartyMemberSpec.FeatPick(feat, "class", level, null, List.of(raise), null, null);
    }

    private static EncounterResult fight(PartyMemberSpec... party) {
        return service.simulate(new EncounterCommand(null, List.of(party),
                List.of(new EncounterCommand.EnemyGroup("troll", 1)), null, null, 4, 11L, 30, true, 0));
    }

    private static HeroView view(PartyMemberSpec.Hero spec) {
        return HeroResolver.resolve(spec, "hero", "party[0]", catalogs.heroes(spec.level()).martial()).view();
    }

    private static List<FieldError> refusal(PartyMemberSpec... party) {
        return catchThrowableOfType(UnprocessableException.class, () -> fight(party)).errors();
    }

    private static AbilityScores scores(int str, int dex, int con, int intelligence, int wis, int cha) {
        return AbilityScores.of(str, dex, con, intelligence, wis, cha);
    }

    // ---- the same numbers, the same hero -------------------------------------------------------

    static Stream<Arguments> everyClassAndLevel() {
        return BuildClass.ALL_CLASSES.stream()
                .flatMap(c -> Stream.of(1, 5, 12, 20).map(level -> Arguments.of(c, level)));
    }

    @ParameterizedTest
    @MethodSource("everyClassAndLevel")
    void theStandardArrayGivenAsNumbersIsTheSameHeroAndTheSameFight(BuildClass c, int level) {
        AbilityScores numbers = Genomes.abilitiesFrom(ASSIGNMENT);
        PartyMemberSpec.BackgroundPick soldier =
                new PartyMemberSpec.BackgroundPick("soldier", List.of("str", "str", "con"));
        List<PartyMemberSpec.FeatPick> picks = new ArrayList<>(List.of(other("skilled")));
        if (level >= 4) {
            picks.add(ofClass("alert", 4));
        }
        PartyMemberSpec.FeatPick[] feats = picks.toArray(PartyMemberSpec.FeatPick[]::new);

        assertSame(hero(level, c, numbers, null), assigned(level, c, ASSIGNMENT, null));
        assertSame(hero(level, c, numbers, soldier, feats), assigned(level, c, ASSIGNMENT, soldier, feats));
    }

    private static void assertSame(PartyMemberSpec.Hero rolled, PartyMemberSpec.Hero standard) {
        EncounterResult one = fight(rolled);
        EncounterResult other = fight(standard);

        assertThat(one.members().get(0).hero()).isEqualTo(other.members().get(0).hero());
        assertThat(one.members()).isNotEmpty().isEqualTo(other.members());
        assertThat(one.log().events()).isNotEmpty().isEqualTo(other.log().events());
    }

    // ---- what the rules add --------------------------------------------------------------------

    @ParameterizedTest
    @CsvSource({
        // Strength rolled; Strength and Constitution after the background; after the increase at level 4.
        "18, 20, 15, 20, 17",
        "17, 19, 15, 20, 16",
        "16, 18, 15, 20, 15"})
    void theBackgroundComesFirstAndThenTheIncreases(int rolled, int str, int con, int laterStr, int laterCon) {
        AbilityScores base = scores(rolled, 14, 14, 10, 10, 10);

        assertThat(view(hero(1, BuildClass.FIGHTER, base, null)).abilityScores())
                .isEqualTo(scores(str, 14, con, 10, 10, 10));
        assertThat(view(hero(4, BuildClass.FIGHTER, base, null)).abilityScores())
                .isEqualTo(scores(laterStr, 14, laterCon, 10, 10, 10));
    }

    @Test
    void theCapstoneOfLevel20ComesOnTop() {
        // Strength gets the background's two points and all five increases, Constitution its one point and the capstone.
        assertThat(view(hero(20, BuildClass.BARBARIAN, scores(3, 3, 3, 3, 3, 3), null)).abilityScores())
                .isEqualTo(scores(19, 3, 8, 3, 3, 3));
    }

    @Test
    void theAnswerSaysTheScoresArePersonsOwnAndAHighRollIsNothingUnusual() {
        HeroView view = view(hero(1, BuildClass.WIZARD, scores(8, 8, 8, 18, 8, 8), null));

        assertThat(view.from().abilityScores()).isEqualTo(HeroView.Source.USER);
        assertThat(view.abilityScores()).isEqualTo(scores(8, 8, 9, 20, 8, 8));
        assertThat(view.notes()).extracting(HeroView.Note::code).containsExactly("mage-armor");
    }

    @Test
    void theIncreasesOfTheFeatListFollowTheRolledScores() {
        HeroView view = view(hero(8, BuildClass.FIGHTER, scores(8, 16, 14, 8, 8, 8), null, ofClass("alert", 4)));

        assertThat(view.abilityScores()).isEqualTo(scores(8, 20, 17, 8, 8, 8));
        assertThat(view.feats())
                .extracting(HeroView.FeatEntry::feat, HeroView.FeatEntry::raised)
                .containsExactly(
                        tuple("alert", null),
                        tuple("ability-score-improvement", List.of(Ability.DEX, Ability.DEX)),
                        tuple("ability-score-improvement", List.of(Ability.CON, Ability.CON)));
    }

    static Stream<Arguments> lowAndHigh() {
        return BuildClass.ALL_CLASSES.stream().flatMap(c -> Stream.of(1, 5, 20)
                .flatMap(level -> Stream.of(3, 18).map(score -> Arguments.of(c, level, score))));
    }

    @ParameterizedTest
    @MethodSource("lowAndHigh")
    void theWorstAndTheBestRollArePlayed(BuildClass c, int level, int score) {
        EncounterResult result = fight(hero(level, c, scores(score, score, score, score, score, score), null));

        HeroView view = result.members().get(0).hero();
        assertThat(view.maxHp()).isPositive();
        assertThat(view.abilityScores().get(Ability.CHA)).isGreaterThanOrEqualTo(score);
        assertThat(result.log().events()).isNotEmpty();
    }

    // ---- equal scores --------------------------------------------------------------------------

    @Test
    void aWizardWithTwoFifteensGetsTheTwoOnIntelligenceWhateverItNames() {
        AbilityScores base = scores(8, 15, 14, 15, 10, 8);

        assertThat(view(hero(1, BuildClass.WIZARD, base, null)).abilityScores())
                .isEqualTo(scores(8, 16, 14, 17, 10, 8))
                .isEqualTo(view(hero(1, BuildClass.WIZARD, base, null, other("skilled"))).abilityScores());
    }

    @ParameterizedTest
    @CsvSource({
        "barbarian, STR", "bard, CHA", "cleric, WIS", "druid, WIS", "fighter, STR", "monk, DEX",
        "paladin, STR", "ranger, DEX", "rogue, DEX", "sorcerer, CHA", "warlock, CHA", "wizard, INT"})
    void withAllSixEqualTheMainAbilityGetsTheTwoAndConstitutionTheOne(String classSlug, Ability main) {
        BuildClass c = BuildClass.ALL_CLASSES.stream().filter(one -> one.code().equals(classSlug)).findFirst().orElseThrow();

        AbilityScores grown = view(hero(1, c, scores(10, 10, 10, 10, 10, 10), null)).abilityScores();

        for (Ability ability : Ability.values()) {
            int added = ability == main ? 2 : ability == Ability.CON ? 1 : 0;
            assertThat(grown.get(ability)).as("%s", ability).isEqualTo(10 + added);
        }
    }

    @Test
    void whereTheMainAbilityEqualsConstitutionTheMainAbilityComesFirst() {
        assertThat(view(hero(1, BuildClass.WIZARD, scores(8, 10, 15, 15, 8, 8), null)).abilityScores())
                .isEqualTo(scores(8, 10, 16, 17, 8, 8));
    }

    @Test
    void aFighterWithDexterityEqualToConstitutionGetsTheOneOnConstitution() {
        assertThat(view(hero(1, BuildClass.FIGHTER, scores(15, 14, 14, 8, 8, 8), null)).abilityScores())
                .isEqualTo(scores(17, 14, 15, 8, 8, 8));
    }

    @Test
    void equalScoresThatAnIncreaseMeetsLaterGoTheSameWay() {
        // Strength and Dexterity reach 20 by level 4; at level 8 Constitution and Intelligence are both at 14.
        assertThat(view(hero(8, BuildClass.WIZARD, scores(18, 17, 14, 14, 8, 8), null)).abilityScores())
                .isEqualTo(scores(20, 20, 14, 16, 8, 8));
    }

    @Test
    void aHeroWithoutItsOwnScoresKeepsTheOrderABuildAssignsThem() {
        for (BuildClass c : BuildClass.ALL_CLASSES) {
            assertThat(catalogs.heroes(1).martial().kitFor(c).scores(scores(10, 10, 10, 10, 10, 10)))
                    .as("%s", c)
                    .isEqualTo(scores(12, 11, 10, 10, 10, 10));
        }
    }

    /** The array ties nowhere on the way up, so the other rule for equal scores makes no difference to it. */
    @Test
    void everyOrderOfTheStandardArrayGrowsTheSameAsNumbersAndAsAnAssignment() {
        List<AbilityScores> orders = new ArrayList<>();
        order(new ArrayList<>(List.of(15, 14, 13, 12, 10, 8)), new ArrayList<>(), orders);
        assertThat(orders).hasSize(720).doesNotHaveDuplicates();

        for (BuildClass c : BuildClass.ALL_CLASSES) {
            for (int level = 1; level <= 20; level++) {
                ClassKit kit = catalogs.heroes(level).martial().kitFor(c);
                for (AbilityScores order : orders) {
                    ClassKit own = kit.with(new HeroChoices(null, null, null, order, ItemChoices.NONE));
                    assertThat(own.scores(scores(3, 3, 3, 3, 3, 3)))
                            .as("%s %s %s", c, level, order)
                            .isEqualTo(kit.scores(order));
                }
            }
        }
    }

    private static void order(List<Integer> left, List<Integer> taken, List<AbilityScores> into) {
        if (left.isEmpty()) {
            into.add(scores(taken.get(0), taken.get(1), taken.get(2), taken.get(3), taken.get(4), taken.get(5)));
            return;
        }
        for (int i = 0; i < left.size(); i++) {
            List<Integer> rest = new ArrayList<>(left);
            taken.add(rest.remove(i));
            order(rest, taken, into);
            taken.removeLast();
        }
    }

    // ---- prerequisites and refusals ------------------------------------------------------------

    @Test
    void aPrerequisiteIsMetByARolledScoreAndByNothingLess() {
        // Strength is third highest: neither the background nor anything before level 4 raises it.
        PartyMemberSpec.FeatPick grappler = ofClass(GRAPPLER, 4, "str");
        AbilityScores thirteen = scores(13, 8, 14, 16, 12, 8);
        AbilityScores twelve = scores(12, 8, 14, 16, 12, 8);

        assertThat(view(hero(5, BuildClass.WIZARD, thirteen, null, grappler)).abilityScores().get(Ability.STR))
                .isEqualTo(14);
        assertThat(fight(hero(5, BuildClass.WIZARD, thirteen, null, grappler)).members().get(0).hero().feats())
                .extracting(HeroView.FeatEntry::feat)
                .contains(GRAPPLER);
        assertThat(refusal(hero(5, BuildClass.WIZARD, twelve, null, grappler)))
                .extracting(FieldError::code)
                .containsExactly("feat-prerequisite");
    }

    @Test
    void rolledScoresAreNotTakenBesideTheScoresOfASheet() {
        AbilityScores six = scores(10, 10, 10, 10, 10, 10);
        PartyMemberSpec.Hero both = new PartyMemberSpec.Hero(
                null, null, 5, null, six, GenomeInput.of(BuildClass.FIGHTER), List.of(), null, List.of(), six, List.of(), null);

        UnprocessableException refused = catchThrowableOfType(UnprocessableException.class, () -> fight(both));

        assertThat(refused)
                .hasMessage("give baseScores or abilityScores, not both")
                .extracting(UnprocessableException::code)
                .isEqualTo("two-ability-scores");
        assertThat(refused.errors()).extracting(FieldError::field).containsExactly("party[0].baseScores");
    }

    @Test
    void rolledScoresAreNotTakenBesideAnAssignmentAndThatIsSaidBeforeAnyFeatIsJudged() {
        // With these scores Grappler would be refused; the two sets of scores are what is wrong.
        GenomeInput genome = new GenomeInput(BuildClass.WIZARD, ASSIGNMENT, null, null, null, null, null);
        PartyMemberSpec.Hero both = new PartyMemberSpec.Hero(null, null, 5, null, null, genome, List.of(), null,
                List.of(ofClass(GRAPPLER, 4, "str")), scores(8, 8, 8, 8, 8, 8), List.of(), null);

        UnprocessableException refused = catchThrowableOfType(UnprocessableException.class, () -> fight(both));

        assertThat(refused)
                .hasMessage("give baseScores or genome.abilityAssignment, not both")
                .extracting(UnprocessableException::code)
                .isEqualTo("two-ability-scores");
        assertThat(refused.errors()).extracting(FieldError::field).containsExactly("party[0].baseScores");
    }
}
