package org.omnomnom.dnd.sim.application.encounter;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.assertj.core.api.Assertions.tuple;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.omnomnom.dnd.sim.adapter.out.content.SqliteContentSource;
import org.omnomnom.dnd.sim.application.content.ContentCatalogs;
import org.omnomnom.dnd.sim.application.error.UnprocessableException;
import org.omnomnom.dnd.sim.application.evaluation.GenomeInput;
import org.omnomnom.dnd.sim.application.execution.SimulationExecutor;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
import org.omnomnom.dnd.sim.domain.opt.genome.BuildClass;

/** A hero whose weapon masteries a person names: what is refused, what the answer says, and what the fight is. */
class HeroMasteriesTest {

    private static final String LONGSWORD = "Longsword";
    private static final String GREATSWORD = "Greatsword";
    private static final String JAVELIN = "Javelin";
    private static final String DAGGER = "Dagger";
    private static final String WARHAMMER = "Warhammer";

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

    private static GenomeInput gear(BuildClass c, String weapon, Boolean shield, Boolean twoHanded) {
        return new GenomeInput(c, null, weapon, null, shield, twoHanded, null);
    }

    private static PartyMemberSpec.Hero hero(
            String id, int level, GenomeInput genome, List<PartyMemberSpec.ItemPick> items, String... masteries) {
        return new PartyMemberSpec.Hero(id, null, level, null, null, genome, List.of(), null, List.of(), null, items, null,
                List.of(masteries));
    }

    private static PartyMemberSpec.Hero hero(int level, GenomeInput genome, String... masteries) {
        return hero(null, level, genome, List.of(), masteries);
    }

    private static PartyMemberSpec.Hero hero(int level, BuildClass c, String... masteries) {
        return hero(level, GenomeInput.of(c), masteries);
    }

    private static EncounterResult fights(int runs, PartyMemberSpec... party) {
        return service.simulate(new EncounterCommand(null, List.of(party),
                List.of(new EncounterCommand.EnemyGroup("troll", 1)), null, null, runs, 11L, 30, true, 0));
    }

    private static HeroView view(PartyMemberSpec.Hero spec) {
        return HeroResolver.resolve(spec, "hero", "party[0]", catalogs.heroes(spec.level()).martial()).view();
    }

    /** The numbers of the fights, without what is said of the heroes. */
    private static List<Double> numbers(PartyMemberSpec.Hero spec) {
        EncounterResult result = fights(300, spec);
        List<Double> numbers = new ArrayList<>(List.of(result.winRate().point(), result.avgRounds()));
        result.members().forEach(member -> {
            numbers.add(member.avgDamageDealt());
            numbers.add(member.avgHpFracRetained());
        });
        return numbers;
    }

    private static List<String> refusal(PartyMemberSpec... party) {
        List<String> said = new ArrayList<>();
        catchThrowableOfType(UnprocessableException.class, () -> fights(1, party)).errors()
                .forEach(error -> said.add(error.code() + " " + error.field() + ": " + error.message()));
        return said;
    }

    private static HeroView.Graded row(HeroView view, String name) {
        return view.fidelity().entries().stream().filter(entry -> entry.name().equals(name)).findFirst().orElse(null);
    }

    // ---- what is refused -----------------------------------------------------------------------

    static Stream<Arguments> refused() {
        return Stream.of(
                Arguments.of(BuildClass.FIGHTER, 5, List.of("Lightsaber"),
                        "unknown-weapon party[0].masteries[0]: there is no weapon \"Lightsaber\"; masteries takes the names "
                                + "of the SRD's weapons, as in Longsword"),
                Arguments.of(BuildClass.FIGHTER, 5, List.of("longsword"),
                        "unknown-weapon party[0].masteries[0]: there is no weapon \"longsword\"; masteries takes the names "
                                + "of the SRD's weapons, as in Longsword"),
                Arguments.of(BuildClass.BARBARIAN, 5, List.of("Longbow"),
                        "mastery-not-allowed party[0].masteries[0]: a barbarian masters Melee weapons only; the Longbow is "
                                + "a Ranged one"),
                Arguments.of(BuildClass.ROGUE, 5, List.of(DAGGER, LONGSWORD),
                        "mastery-not-allowed party[0].masteries[1]: a rogue is not proficient with the Longsword"),
                Arguments.of(BuildClass.FIGHTER, 3, List.of(LONGSWORD, GREATSWORD, JAVELIN, DAGGER),
                        "too-many-masteries party[0].masteries: 4 named, a fighter of level 3 has 3"),
                Arguments.of(BuildClass.PALADIN, 5, List.of(LONGSWORD, LONGSWORD),
                        "duplicate-mastery party[0].masteries[1]: Longsword is named twice"),
                Arguments.of(BuildClass.WIZARD, 5, List.of(DAGGER),
                        "class-has-no-masteries party[0].masteries: a wizard has no Weapon Mastery: leave masteries out"),
                Arguments.of(BuildClass.MONK, 5, List.of(DAGGER),
                        "class-has-no-masteries party[0].masteries: a monk has no Weapon Mastery: leave masteries out"));
    }

    @ParameterizedTest
    @MethodSource("refused")
    void aListThatCannotBeHadIsRefused(BuildClass c, int level, List<String> masteries, String said) {
        assertThat(refusal(hero(level, c, masteries.toArray(String[]::new)))).containsExactly(said);
    }

    @Test
    void whatIsWrongIsFoundTogetherForEveryHero() {
        assertThat(refusal(
                hero("first", 5, GenomeInput.of(BuildClass.RANGER), List.of(), "Club", "Club", "Lightsaber"),
                hero("second", 5, GenomeInput.of(BuildClass.BARBARIAN), List.of(), "Shortbow")))
                .containsExactly(
                        "duplicate-mastery party[0].masteries[1]: Club is named twice",
                        "unknown-weapon party[0].masteries[2]: there is no weapon \"Lightsaber\"; masteries takes the names "
                                + "of the SRD's weapons, as in Longsword",
                        "mastery-not-allowed party[1].masteries[0]: a barbarian masters Melee weapons only; the Shortbow is "
                                + "a Ranged one");
    }

    /** The number is the level's, so the same four are right a level later. */
    @Test
    void aHigherLevelTakesTheWholeList() {
        assertThat(view(hero(4, BuildClass.FIGHTER, LONGSWORD, GREATSWORD, JAVELIN, DAGGER)).masteries())
                .extracting(HeroView.MasteryEntry::weapon)
                .containsExactly(LONGSWORD, GREATSWORD, JAVELIN, DAGGER);
    }

    @Test
    void bracersOfArcheryLetARogueNameTheLongbow() {
        var bracers = List.of(new PartyMemberSpec.ItemPick("bracers-of-archery", null, null));

        assertThat(refusal(hero(5, BuildClass.ROGUE, "Longbow")))
                .containsExactly("mastery-not-allowed party[0].masteries[0]: a rogue is not proficient with the Longbow");
        assertThat(view(hero(null, 5, GenomeInput.of(BuildClass.ROGUE), bracers, "Longbow")).masteries())
                .extracting(HeroView.MasteryEntry::weapon)
                .containsExactly("Longbow");
        assertThat(fights(1, hero(null, 5, GenomeInput.of(BuildClass.ROGUE), bracers, "Longbow")).members()).isNotEmpty();
    }

    // ---- what the answer says ------------------------------------------------------------------

    @Test
    void theAnswerSaysWhatWasTakenAndWhatIsPlayed() {
        HeroView view = view(hero(5, gear(BuildClass.FIGHTER, LONGSWORD, true, false), LONGSWORD, JAVELIN, WARHAMMER));

        assertThat(view.masteries()).containsExactly(
                new HeroView.MasteryEntry(LONGSWORD, "sap", true),
                new HeroView.MasteryEntry(JAVELIN, "slow", true),
                new HeroView.MasteryEntry(WARHAMMER, "push", false));
        assertThat(view.from().masteries()).isEqualTo(HeroView.Source.USER);
        assertThat(view.notes()).extracting(HeroView.Note::field, HeroView.Note::code, HeroView.Note::text)
                .containsExactly(tuple("masteries", "unusual",
                        "the hero carries no Warhammer, so that property is never played"));
    }

    /** Nick is not played, carried or not. */
    @Test
    void nickIsNotPlayed() {
        assertThat(view(hero(5, BuildClass.ROGUE, DAGGER)).masteries())
                .containsExactly(new HeroView.MasteryEntry(DAGGER, "nick", false));
    }

    @Test
    void aListWithoutTheMainWeaponIsLegalAndNoted() {
        HeroView view = view(hero(5, gear(BuildClass.FIGHTER, LONGSWORD, true, false), "Club", DAGGER));

        assertThat(view.notes()).extracting(HeroView.Note::text).containsExactly(
                "the hero carries no Club or Dagger, so those properties are never played",
                "the list leaves out the Longsword that the hero fights with, so its property is not played");
    }

    /** What is said of the list comes after what was said of the hero before, and takes nothing away. */
    @Test
    void theNotesOfTheHeroStayBesideThoseOfTheList() {
        AbilityScores strong = AbilityScores.of(22, 10, 14, 10, 10, 10);
        GenomeInput longsword = gear(BuildClass.FIGHTER, LONGSWORD, true, false);

        HeroView view = view(new PartyMemberSpec.Hero(null, null, 5, null, strong, longsword, List.of(), null, List.of(), null,
                List.of(), null, List.of(LONGSWORD, WARHAMMER)));

        assertThat(view.notes()).extracting(HeroView.Note::field).containsExactly("abilityScores.str", "masteries");
    }

    /** A class that may not master the weapon it was given is not told to. */
    @Test
    void aBarbarianWithABowIsNotToldToNameIt() {
        HeroView view = view(hero(5, gear(BuildClass.BARBARIAN, "Longbow", false, true), "Greataxe"));

        assertThat(view.notes()).extracting(HeroView.Note::text)
                .containsExactly("the hero carries no Greataxe, so that property is never played");
    }

    @Test
    void aHeroWhoNamesNoneIsToldNothingOfThem() {
        HeroView view = view(hero(5, BuildClass.FIGHTER));

        assertThat(view.masteries()).isNull();
        assertThat(view.from().masteries()).isNull();
        assertThat(view.notes()).isNullOrEmpty();
    }

    // ---- what the fidelity rows say ------------------------------------------------------------

    @Test
    void aPlayedListMakesWeaponMasteryPartlyPlayed() {
        HeroView named = view(hero(5, gear(BuildClass.FIGHTER, LONGSWORD, true, false), LONGSWORD));
        HeroView unnamed = view(hero(5, gear(BuildClass.FIGHTER, LONGSWORD, true, false)));

        HeroView.Graded row = row(named, "Weapon Mastery");
        assertThat(row.grade()).isEqualTo("partial");
        assertThat(row.text())
                .isEqualTo("The mastery property of a weapon they did not name is not played, and neither is Nick.");
        assertThat(row(unnamed, "Weapon Mastery")).isNull();
    }

    /** What is not played of it stays a big gap where the hero's own weapon is the one left out. */
    @Test
    void aListThatPlaysOnlyTheSecondWeaponIsStillAMainGap() {
        HeroView second = view(hero(5, gear(BuildClass.FIGHTER, LONGSWORD, true, false), JAVELIN));
        HeroView main = view(hero(5, gear(BuildClass.FIGHTER, LONGSWORD, true, false), LONGSWORD));

        assertThat(row(second, "Weapon Mastery").grade()).isEqualTo("partial");
        assertThat(second.fidelity().text()).contains("Weapon Mastery");
        assertThat(main.fidelity().text()).doesNotContain("Weapon Mastery").isNotEmpty();
    }

    /** A hero with a list of its own has not the standard one: where nothing of the list is played, no mastery is. */
    @Test
    void anIdleListPlaysNoMasteryAtAll() {
        HeroView idle = view(hero(9, gear(BuildClass.FIGHTER, LONGSWORD, true, false), "Club"));

        assertThat(row(idle, "Weapon Mastery"))
                .extracting(HeroView.Graded::grade, HeroView.Graded::text)
                .containsExactly("not-played", "They use none of the weapons named, so no weapon mastery property is played.");
        assertThat(row(idle, "Tactical Master"))
                .extracting(HeroView.Graded::grade, HeroView.Graded::text)
                .containsExactly("not-played", "Tactical Master is not played: no weapon of theirs is mastered.");
    }

    /** Tactical Master is played for a list as for the standard one: on its own row, with what it never does. */
    @Test
    void tacticalMasterIsPartlyPlayedForAListToo() {
        HeroView view = view(hero(9, gear(BuildClass.FIGHTER, LONGSWORD, true, false), LONGSWORD));

        HeroView.Graded tactical = row(view, "Tactical Master");
        assertThat(tactical).isNotNull();
        assertThat(tactical.grade()).isEqualTo("partial");
    }

    // ---- what the fight is ---------------------------------------------------------------------

    /** The property is played only when the hero attacks with the weapon named. */
    @Test
    void anUncarriedNameChangesNoFight() {
        GenomeInput genome = gear(BuildClass.FIGHTER, LONGSWORD, true, false);

        List<Double> idle = numbers(hero(5, genome, "Club"));

        assertThat(numbers(hero(5, genome, WARHAMMER))).isEqualTo(idle);
        assertThat(numbers(hero(5, genome, LONGSWORD))).isNotEqualTo(idle);
    }

    @Test
    void oneOfTwoFightersIsToldWhatTheOtherIsNot() {
        GenomeInput genome = gear(BuildClass.FIGHTER, LONGSWORD, true, false);

        EncounterResult result = fights(1, hero("named", 5, genome, List.of(), LONGSWORD), hero("plain", 5, genome, List.of()));

        assertThat(result.members().stream().map(EncounterResult.MemberStats::hero).filter(Objects::nonNull)
                .map(hero -> hero.masteries() == null))
                .containsExactly(false, true);
    }

    @Test
    void aMagicWeaponKeepsItsMastery() {
        var magic = new PartyMemberSpec.ItemPick("weapon-1", "main", null);

        HeroView view = view(hero(null, 5, gear(BuildClass.FIGHTER, LONGSWORD, true, false), List.of(magic), LONGSWORD));

        assertThat(view.masteries()).containsExactly(new HeroView.MasteryEntry(LONGSWORD, "sap", true));
    }
}
