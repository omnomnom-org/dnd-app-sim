package org.omnomnom.dnd.sim.application.encounter;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.assertj.core.api.Assertions.tuple;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.stream.Stream;
import org.assertj.core.groups.Tuple;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.omnomnom.dnd.sim.adapter.out.content.SqliteContentSource;
import org.omnomnom.dnd.sim.application.content.ContentCatalogs;
import org.omnomnom.dnd.sim.application.content.ContentService;
import org.omnomnom.dnd.sim.application.error.SimException.FieldError;
import org.omnomnom.dnd.sim.application.error.UnprocessableException;
import org.omnomnom.dnd.sim.application.evaluation.GenomeInput;
import org.omnomnom.dnd.sim.application.execution.SimulationExecutor;
import org.omnomnom.dnd.sim.domain.content.build.FightingStyle;
import org.omnomnom.dnd.sim.domain.content.build.Role;
import org.omnomnom.dnd.sim.domain.content.build.SpellPicks;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
import org.omnomnom.dnd.sim.domain.opt.genome.BuildClass;

/** A hero with a background and feats: what is refused, what the answer says, and what the fight is. */
class HeroFeatsTest {

    private static final String SKILLED = "skilled";
    private static final String MAGIC_INITIATE = "magic-initiate";
    private static final String MISSING_MOST = "Weaker than at the table. Missing most: ";
    private static final String GRAPPLER = "grappler";
    private static final String ALERT = "alert";
    private static final String NOT_PLAYED = "not-played";
    private static final String NO_EFFECT = "no-effect";
    private static final String FULL = "full";
    private static final String PARTIAL = "partial";

    private static ContentCatalogs catalogs;
    private static SimulationExecutor executor;
    private static EncounterService service;
    private static ContentService content;

    @BeforeAll
    static void load() {
        try (SqliteContentSource source = SqliteContentSource.open()) {
            catalogs = ContentCatalogs.load(source);
        }
        executor = new SimulationExecutor(1, 4);
        service = new EncounterService(catalogs, executor);
        content = new ContentService(catalogs);
    }

    @AfterAll
    static void close() {
        executor.close();
    }

    // ---- helpers -------------------------------------------------------------------------------

    private static PartyMemberSpec.FeatPick pick(String feat, String from, Integer level, String... raise) {
        return new PartyMemberSpec.FeatPick(feat, from, level, null, List.of(raise), null, null);
    }

    private static PartyMemberSpec.FeatPick other(String feat, String... raise) {
        return pick(feat, "other", null, raise);
    }

    private static PartyMemberSpec.FeatPick ofClass(String feat, int level, String... raise) {
        return pick(feat, "class", level, raise);
    }

    private static PartyMemberSpec.FeatPick ofBackground(String feat) {
        return pick(feat, "background", null);
    }

    private static PartyMemberSpec.FeatPick chosen(String feat, String swap, String list) {
        return new PartyMemberSpec.FeatPick(feat, "other", null, null, List.of(), swap, list);
    }

    private static PartyMemberSpec.FeatPick named(String feat, String from, String ofClass) {
        return new PartyMemberSpec.FeatPick(feat, from, 4, ofClass, List.of("str", "str"), null, null);
    }

    private static PartyMemberSpec.BackgroundPick background(String slug, String... raise) {
        return new PartyMemberSpec.BackgroundPick(slug, List.of(raise));
    }

    private static PartyMemberSpec.Hero hero(
            int level, BuildClass c, PartyMemberSpec.BackgroundPick background, PartyMemberSpec.FeatPick... feats) {
        return new PartyMemberSpec.Hero(
                null, null, level, null, null, GenomeInput.of(c), List.of(), background, List.of(feats), null, List.of(), null);
    }

    private static PartyMemberSpec.Hero hero(int level, BuildClass c, PartyMemberSpec.FeatPick... feats) {
        return hero(level, c, null, feats);
    }

    private static PartyMemberSpec.Hero onASheet(
            int level, BuildClass c, AbilityScores sheet, PartyMemberSpec.FeatPick... feats) {
        return new PartyMemberSpec.Hero(null, null, level, null, sheet, GenomeInput.of(c), List.of(), null, List.of(feats), null, List.of(), null);
    }

    private static EncounterResult fight(PartyMemberSpec... party) {
        return fights(4, party);
    }

    private static EncounterResult fights(int runs, PartyMemberSpec... party) {
        return service.simulate(new EncounterCommand(null, List.of(party),
                List.of(new EncounterCommand.EnemyGroup("troll", 1)), null, null, runs, 11L, 30, true, 0));
    }

    private static HeroView view(PartyMemberSpec.Hero spec) {
        return HeroResolver.resolve(spec, "hero", "party[0]", catalogs.heroes(spec.level()).martial()).view();
    }

    private static HeroView accepted(PartyMemberSpec.Hero spec) {
        return fight(spec).members().get(0).hero();
    }

    private static HeroView.Graded entry(HeroView view, String feat) {
        return view.fidelity().entries().stream()
                .filter(e -> "feat".equals(e.of()) && e.name().equals(feat))
                .findFirst()
                .orElseThrow();
    }

    private static List<FieldError> refusal(PartyMemberSpec... party) {
        return catchThrowableOfType(UnprocessableException.class, () -> fight(party)).errors();
    }

    // ---- what is refused -----------------------------------------------------------------------

    static Stream<Arguments> refused() {
        BuildClass fighter = BuildClass.FIGHTER;
        String feat = "feats[0]";
        String raise = "feats[0].choices.raise";
        return Stream.of(
                Arguments.of(hero(5, fighter, other("alrt")), "unknown-feat", feat + ".feat"),
                Arguments.of(hero(5, fighter, background("noble")), "unknown-background", "background.slug"),
                Arguments.of(hero(5, fighter, background("noble"), ofBackground(ALERT)), "unknown-background", "background.slug"),
                Arguments.of(hero(5, fighter, background("criminal", "dex", "dex", "dex")), "background-scores",
                        "background.raise"),
                Arguments.of(hero(5, fighter, background("criminal", "luck", "dex", "con")), "background-scores",
                        "background.raise"),
                Arguments.of(hero(5, fighter, pick(SKILLED, "gift", null)), "feat-source", feat + ".from"),
                Arguments.of(hero(5, fighter, pick(SKILLED, null, null)), "feat-source", feat + ".from"),
                Arguments.of(hero(5, fighter, named("ability-score-improvement", "class", "wizard")), "class-not-of-hero",
                        feat + ".class"),
                Arguments.of(hero(5, fighter, new PartyMemberSpec.FeatPick(SKILLED, "other", null, "fighter", null, null, null)),
                        "class-not-of-hero", feat + ".class"),
                Arguments.of(hero(5, fighter, ofClass(SKILLED, 5)), "no-such-slot", feat + ".level"),
                Arguments.of(hero(5, fighter, pick(SKILLED, "class", null)), "no-such-slot", feat + ".level"),
                Arguments.of(hero(5, fighter, pick(SKILLED, "other", 4)), "no-such-slot", feat + ".level"),
                Arguments.of(hero(5, fighter, ofClass(SKILLED, 4), ofClass(ALERT, 4)), "slot-taken", "feats[1]"),
                Arguments.of(hero(5, fighter, ofBackground(ALERT)), "feat-not-for-slot", feat + ".feat"),
                Arguments.of(hero(5, fighter, background("soldier", "str", "str", "con"), ofBackground(ALERT)),
                        "feat-not-for-slot", feat + ".feat"),
                Arguments.of(hero(5, fighter, other("boon-of-fate", "str")), "feat-prerequisite", feat + ".feat"),
                Arguments.of(hero(5, BuildClass.WIZARD, other("archery")), "feat-prerequisite", feat + ".feat"),
                Arguments.of(hero(19, BuildClass.WARLOCK, other("boon-of-spell-recall", "cha")), "feat-prerequisite",
                        feat + ".feat"),
                Arguments.of(hero(5, fighter, other(ALERT), other(ALERT)), "feat-twice", "feats[1].feat"),
                Arguments.of(hero(5, fighter, background("criminal", "dex", "dex", "con"), other(ALERT)), "feat-twice",
                        feat + ".feat"),
                Arguments.of(hero(5, fighter, other(ALERT, "str")), "feat-choice", raise),
                Arguments.of(hero(5, fighter, other(GRAPPLER)), "feat-choice", raise),
                Arguments.of(hero(5, fighter, other(GRAPPLER, "luck")), "feat-choice", raise),
                Arguments.of(hero(5, fighter, chosen(ALERT, "maybe", null)), "feat-choice", feat + ".choices.swap"),
                Arguments.of(hero(5, fighter, chosen(SKILLED, "never", null)), "feat-choice", feat + ".choices.swap"),
                Arguments.of(hero(5, fighter, chosen("magic-initiate", null, "bard")), "feat-choice", feat + ".choices.list"));
    }

    @ParameterizedTest
    @MethodSource("refused")
    void whatCannotBePlayedAsItStandsIsRefusedByItsPlaceInTheRequest(PartyMemberSpec.Hero spec, String code, String field) {
        assertThat(refusal(spec))
                .extracting(FieldError::code, FieldError::field)
                .containsExactly(tuple(code, "party[0]." + field));
    }

    @Test
    void everythingWrongWithEveryHeroIsNamedAtOnceAndNoMoreThanTen() {
        assertThat(refusal(hero(5, BuildClass.FIGHTER, other("alrt")), hero(5, BuildClass.WIZARD, background("noble"))))
                .extracting(FieldError::field)
                .containsExactly("party[0].feats[0].feat", "party[1].background.slug");

        PartyMemberSpec.FeatPick[] six = Stream.generate(() -> other("alrt")).limit(6).toArray(PartyMemberSpec.FeatPick[]::new);
        assertThat(refusal(hero(5, BuildClass.FIGHTER, six), hero(5, BuildClass.WIZARD, six)))
                .hasSize(10)
                .last()
                .extracting(FieldError::field)
                .isEqualTo("party[1].feats[3].feat");
    }

    static Stream<Arguments> severalFaults() {
        BuildClass fighter = BuildClass.FIGHTER;
        String raise = "party[0].feats[0].choices.raise";
        String swap = "party[0].feats[0].choices.swap";
        return Stream.of(
                Arguments.of(hero(5, fighter, new PartyMemberSpec.FeatPick("defense", "other", null, null, List.of("str"), "x", "y")),
                        List.of(tuple("feat-choice", raise), tuple("feat-choice", swap),
                                tuple("feat-choice", "party[0].feats[0].choices.list"))),
                Arguments.of(hero(5, fighter, new PartyMemberSpec.FeatPick(ALERT, "gift", null, null, List.of("luck"), "maybe", null)),
                        List.of(tuple("feat-source", "party[0].feats[0].from"), tuple("feat-choice", raise),
                                tuple("feat-choice", swap))),
                Arguments.of(hero(5, fighter, chosen("alrt", "maybe", null)),
                        List.of(tuple("unknown-feat", "party[0].feats[0].feat"), tuple("feat-choice", swap))),
                Arguments.of(hero(5, fighter, named("ability-score-improvement", "class", "wizard"),
                                named("ability-score-improvement", "class", "wizard")),
                        List.of(tuple("class-not-of-hero", "party[0].feats[0].class"),
                                tuple("class-not-of-hero", "party[0].feats[1].class"),
                                tuple("slot-taken", "party[0].feats[1]"))),
                Arguments.of(hero(5, fighter, background("criminal", "luck", "dex", "con"), other(ALERT)),
                        List.of(tuple("background-scores", "party[0].background.raise"),
                                tuple("feat-twice", "party[0].feats[0].feat"))));
    }

    @ParameterizedTest
    @MethodSource("severalFaults")
    void aNameThatCannotBeReadHidesNoOtherFault(PartyMemberSpec.Hero spec, List<Tuple> faults) {
        assertThat(refusal(spec))
                .extracting(FieldError::code, FieldError::field)
                .containsExactlyElementsOf(faults);
    }

    @Test
    void aGearFaultIsNamedInTheSameRefusalAsAFeatFault() {
        PartyMemberSpec.Hero armed = new PartyMemberSpec.Hero(null, null, 5, null, null,
                new GenomeInput(BuildClass.FIGHTER, null, "Greatsword", null, true, null, null), List.of(), null,
                List.of(other(ALERT), other(ALERT)), null, List.of(), null);
        PartyMemberSpec.Hero monk = new PartyMemberSpec.Hero(null, null, 5, null, null,
                new GenomeInput(BuildClass.MONK, null, "Greatsword", null, null, null, null));

        assertThat(refusal(armed, monk))
                .extracting(FieldError::code, FieldError::field)
                .containsExactly(tuple("feat-twice", "party[0].feats[1].feat"),
                        tuple("gear-does-not-fit", "party[0].genome.shield"),
                        tuple("gear-not-used", "party[1].genome.weaponName"));
    }

    @Test
    void aStyleNamedAsGearAndAsAFeatIsATwiceTakenFeatAndNothingElse() {
        PartyMemberSpec.Hero twice = new PartyMemberSpec.Hero(null, null, 5, null, null,
                new GenomeInput(BuildClass.FIGHTER, null, null, null, null, null, FightingStyle.DEFENSE), List.of(), null,
                List.of(other("defense")), null, List.of(), null);

        assertThat(refusal(twice)).extracting(FieldError::code).containsExactly("feat-twice");
    }

    @Test
    void aSecondGrapplerIsRefusedForBeingTwiceAndNotForItsOwnPoint() {
        // A wizard with Strength 12 and Dexterity 10: the first Grappler's point takes the Strength to 13.
        PartyMemberSpec.Hero wizard = new PartyMemberSpec.Hero(null, null, 5, null, null,
                new GenomeInput(BuildClass.WIZARD, List.of(3, 4, 1, 0, 2, 5), null, null, null, null, null), List.of(), null,
                List.of(other(GRAPPLER, "str"), other(GRAPPLER, "str")), null, List.of(), null);

        assertThat(refusal(wizard))
                .extracting(FieldError::code, FieldError::field)
                .containsExactly(tuple("feat-prerequisite", "party[0].feats[0].feat"),
                        tuple("feat-twice", "party[0].feats[1].feat"));
    }

    @Test
    void aHeroWhoCannotBeBuiltAtAllIsRefusedForThat() {
        PartyMemberSpec.Hero buffer = new PartyMemberSpec.Hero(null, null, 5, Role.BUFFER, null,
                GenomeInput.of(BuildClass.ROGUE), List.of(), null, List.of(other("alrt")), null, List.of(), null);
        PartyMemberSpec.Hero twice = new PartyMemberSpec.Hero(null, null, 5, null, null,
                new GenomeInput(BuildClass.FIGHTER, List.of(0, 0, 1, 2, 3, 4), null, null, null, null, null), List.of(), null,
                List.of(other("alrt")), null, List.of(), null);

        assertThatThrownBy(() -> fight(buffer))
                .isInstanceOfSatisfying(UnprocessableException.class, e -> assertThat(e.code()).isEqualTo("role-not-offered"));
        assertThatThrownBy(() -> fight(twice))
                .isInstanceOfSatisfying(UnprocessableException.class, e -> assertThat(e.code()).isNotEqualTo("unknown-feat"));
    }

    @Test
    void grapplerWantsItsStrengthBeforeItsOwnPointIsAdded() {
        // A wizard with Strength 12 and Dexterity 10, which nothing before level 4 raises.
        List<Integer> twelve = List.of(3, 4, 1, 0, 2, 5);
        PartyMemberSpec.Hero built = new PartyMemberSpec.Hero(null, null, 5, null, null,
                new GenomeInput(BuildClass.WIZARD, twelve, null, null, null, null, null), List.of(), null,
                List.of(ofClass(GRAPPLER, 4, "str")), null, List.of(), null);
        PartyMemberSpec.Hero sheet = onASheet(5, BuildClass.WIZARD, AbilityScores.of(13, 10, 12, 16, 10, 10),
                ofClass(GRAPPLER, 4, "str"));
        PartyMemberSpec.Hero strongEnough = onASheet(5, BuildClass.WIZARD, AbilityScores.of(14, 10, 12, 16, 10, 10),
                ofClass(GRAPPLER, 4, "str"));

        assertThat(refusal(built)).extracting(FieldError::code).containsExactly("feat-prerequisite");
        assertThat(refusal(sheet)).extracting(FieldError::code).containsExactly("feat-prerequisite");
        assertThat(accepted(strongEnough).feats()).extracting(HeroView.FeatEntry::feat).containsExactly(GRAPPLER);
    }

    // ---- what the answer says ------------------------------------------------------------------

    @Test
    void theAnswerShowsTheBackgroundEveryFeatWhoChoseItAndWhatItRaised() {
        HeroView view = accepted(hero(8, BuildClass.FIGHTER, background("criminal", "dex", "dex", "con"),
                new PartyMemberSpec.FeatPick(ALERT, "background", null, null, null, "never", null),
                ofClass("ability-score-improvement", 4, "str", "con")));

        assertThat(view.background()).isEqualTo(new HeroView.BackgroundEntry("criminal", "Criminal",
                List.of(Ability.DEX, Ability.DEX, Ability.CON)));
        assertThat(view.feats())
                .extracting(HeroView.FeatEntry::feat, HeroView.FeatEntry::from, HeroView.FeatEntry::level,
                        HeroView.FeatEntry::swap, HeroView.FeatEntry::chosenBy)
                .containsExactly(
                        tuple(ALERT, "background", null, "never", HeroView.Source.USER),
                        tuple("ability-score-improvement", "class", 4, null, HeroView.Source.USER),
                        tuple("ability-score-improvement", "class", 6, null, HeroView.Source.STANDARD),
                        tuple("ability-score-improvement", "class", 8, null, HeroView.Source.STANDARD));
        assertThat(view.feats().get(1))
                .extracting(HeroView.FeatEntry::ofClass, HeroView.FeatEntry::raised)
                .containsExactly(BuildClass.FIGHTER, List.of(Ability.STR, Ability.CON));
        assertThat(view.feats().get(2).raised()).hasSize(2);
        assertThat(view.fidelity().entries())
                .filteredOn(e -> "feat".equals(e.of()))
                .extracting(HeroView.Graded::name, HeroView.Graded::from)
                .containsExactly(tuple(ALERT, "background"), tuple("ability-score-improvement", "fighter"));
    }

    @Test
    void aBackgroundsFeatIsTheHerosWhetherTheRequestNamesItOrNot() {
        HeroView view = accepted(hero(1, BuildClass.FIGHTER, background("soldier", "str", "str", "con")));

        assertThat(view.feats())
                .extracting(HeroView.FeatEntry::feat, HeroView.FeatEntry::from, HeroView.FeatEntry::chosenBy)
                .containsExactly(tuple("savage-attacker", "background", HeroView.Source.USER));
        assertThat(entry(view, "savage-attacker").grade()).isEqualTo(FULL);
    }

    @Test
    void onASheetOnlyWhatWasNamedIsListedAndNothingIsAddedToTheScores() {
        AbilityScores sheet = AbilityScores.of(18, 14, 14, 10, 10, 10);
        HeroView view = accepted(onASheet(8, BuildClass.FIGHTER, sheet, ofClass(GRAPPLER, 4, "str"),
                ofClass("ability-score-improvement", 6)));

        assertThat(view.abilityScores()).isEqualTo(sheet);
        assertThat(view.feats())
                .extracting(HeroView.FeatEntry::feat, HeroView.FeatEntry::raised)
                .containsExactly(tuple(GRAPPLER, List.of(Ability.STR)), tuple("ability-score-improvement", null));
        assertThat(entry(view, GRAPPLER).text()).endsWith("The increase is taken to be in the scores you gave.");
    }

    @Test
    void aHeroWhoNamedNeitherIsToldOfNeither() {
        HeroView view = accepted(hero(5, BuildClass.FIGHTER));

        assertThat(view.background()).isNull();
        assertThat(view.feats()).isNull();
    }

    static Stream<Arguments> everyFeat() {
        BuildClass fighter = BuildClass.FIGHTER;
        return Stream.of(
                Arguments.of(fighter, 5, other(ALERT), FULL),
                Arguments.of(fighter, 5, other("magic-initiate"), NOT_PLAYED),
                Arguments.of(fighter, 5, other("savage-attacker"), FULL),
                Arguments.of(fighter, 5, other(SKILLED), NO_EFFECT),
                Arguments.of(fighter, 5, other("ability-score-improvement", "dex", "dex"), FULL),
                Arguments.of(fighter, 5, other(GRAPPLER, "str"), PARTIAL),
                Arguments.of(fighter, 5, other("archery"), NO_EFFECT),
                Arguments.of(fighter, 5, other("defense"), FULL),
                Arguments.of(BuildClass.PALADIN, 5, other("great-weapon-fighting"), NO_EFFECT),
                Arguments.of(fighter, 5, other("two-weapon-fighting"), NOT_PLAYED),
                Arguments.of(fighter, 19, other("boon-of-combat-prowess", "str"), PARTIAL),
                Arguments.of(fighter, 19, other("boon-of-dimensional-travel", "str"), PARTIAL),
                Arguments.of(fighter, 19, other("boon-of-fate", "str"), PARTIAL),
                Arguments.of(fighter, 19, other("boon-of-irresistible-offense", "str"), PARTIAL),
                Arguments.of(BuildClass.WIZARD, 19, other("boon-of-spell-recall", "int"), PARTIAL),
                Arguments.of(fighter, 19, other("boon-of-the-night-spirit", "str"), PARTIAL),
                Arguments.of(fighter, 19, other("boon-of-truesight", "str"), PARTIAL));
    }

    @ParameterizedTest
    @MethodSource("everyFeat")
    void everyFeatHasItsEntryAndOneThatIsNotPlayedLeavesTheFightAsItWas(
            BuildClass c, int level, PartyMemberSpec.FeatPick feat, String grade) {
        // Enough fights that a feature which changes a roll now and then shows in the damage done.
        EncounterResult with = fights(40, hero(level, c, feat));
        HeroView view = with.members().get(0).hero();

        assertThat(entry(view, feat.feat()))
                .extracting(HeroView.Graded::from, HeroView.Graded::grade)
                .containsExactly("other", grade);
        if (NOT_PLAYED.equals(grade) || NO_EFFECT.equals(grade)) {
            EncounterResult without = fights(40, hero(level, c));
            assertThat(with.log().events()).isNotEmpty().isEqualTo(without.log().events());
            assertThat(with.winRate()).isEqualTo(without.winRate());
            assertThat(with.members())
                    .isNotEmpty()
                    .usingRecursiveFieldByFieldElementComparatorIgnoringFields("hero")
                    .isEqualTo(without.members());
            assertThat(view.abilityScores()).isEqualTo(without.members().get(0).hero().abilityScores());
        }
    }

    @Test
    void thePartyTableHoldsEverySeventeenFeats() {
        assertThat(everyFeat().map(a -> ((PartyMemberSpec.FeatPick) a.get()[2]).feat()).distinct()).hasSize(17);
    }

    @ParameterizedTest
    @CsvSource({"1", "4", "5", "12", "19", "20"})
    void theListNeverPromisesMoreThanTheAnswer(int level) {
        AbilityScores strong = AbilityScores.of(16, 16, 14, 14, 14, 14);
        List<String> promises = new ArrayList<>();
        for (BuildClass c : BuildClass.ALL_CLASSES) {
            for (ContentService.FeatView listed : content.feats(c, level).feats()) {
                PartyMemberSpec.Hero spec = onASheet(level, c, strong, other(listed.slug()));
                String who = c.code() + " " + listed.slug();
                if (!listed.fits()) {
                    assertThat(refusal(spec)).as(who).extracting(FieldError::code).containsExactly("feat-prerequisite");
                    continue;
                }
                HeroView.Graded told = entry(view(spec), listed.slug());
                boolean same = Objects.equals(told.grade(), listed.grade().code());
                boolean conditionNamed = NO_EFFECT.equals(told.grade()) && listed.text().contains("while the hero");
                if (!same && !conditionNamed) {
                    promises.add(who + ": listed " + listed.grade().code() + ", answered " + told.grade());
                }
            }
        }
        assertThat(promises).isEmpty();
    }

    @Test
    void theRowOfTheEpicBoonStepsAsideOnlyWhenTheBoonIsNamed() {
        SpellPicks shield = new SpellPicks(null, List.of("shield"), null);
        for (List<PartyMemberSpec.SpellsChoice> spells : List.of(List.<PartyMemberSpec.SpellsChoice>of(),
                List.of(new PartyMemberSpec.SpellsChoice(null, shield)))) {
            PartyMemberSpec.Hero silent = new PartyMemberSpec.Hero(null, null, 19, null, null, GenomeInput.of(BuildClass.WIZARD),
                    spells, null, List.of(), null, List.of(), null);
            PartyMemberSpec.Hero named = new PartyMemberSpec.Hero(null, null, 19, null, null, GenomeInput.of(BuildClass.WIZARD),
                    spells, null, List.of(ofClass("boon-of-spell-recall", 19, "int")), null, List.of(), null);

            assertThat(view(silent).fidelity().entries()).extracting(HeroView.Graded::name).contains("Epic Boon");
            assertThat(view(named).fidelity().entries())
                    .extracting(HeroView.Graded::name)
                    .isNotEmpty()
                    .contains("boon-of-spell-recall")
                    .doesNotContain("Epic Boon");
        }
    }

    @Test
    void aFeatThatIsNotPlayedIsAGapInTheLineAndTheTier() {
        HeroView silent = view(hero(1, BuildClass.ROGUE));

        assertThat(view(hero(1, BuildClass.ROGUE, other(SKILLED))).fidelity())
                .extracting(HeroView.Fidelity::text, HeroView.Fidelity::tier)
                .containsExactly(silent.fidelity().text(), silent.fidelity().tier());
        assertThat(view(hero(1, BuildClass.ROGUE, other(MAGIC_INITIATE))).fidelity().text())
                .startsWith(MISSING_MOST + "the only chosen feat");
        assertThat(view(hero(1, BuildClass.ROGUE, other(MAGIC_INITIATE), other(SKILLED), other(ALERT))).fidelity().text())
                .startsWith(MISSING_MOST + "1 of the 3 chosen feats");
    }

    @Test
    void fewNotPlayedFeatsAreASmallGap() {
        // A monk of level 1 lacks nothing, so whatever is said to be missing comes from the feats.
        HeroView four = view(hero(1, BuildClass.MONK,
                other(MAGIC_INITIATE), other(SKILLED), other(ALERT), other("savage-attacker")));

        assertThat(view(hero(1, BuildClass.MONK)).fidelity().tier()).isEqualTo(FULL);
        assertThat(view(hero(1, BuildClass.MONK, other(SKILLED))).fidelity().tier()).isEqualTo(FULL);
        assertThat(four.fidelity())
                .extracting(HeroView.Fidelity::text, HeroView.Fidelity::tier)
                .containsExactly("A little weaker than at the table: only smaller things are missing.", PARTIAL);
    }

    @Test
    void theLineAndTierOfAHeroWithBothChosenFeatsAndSpellsCountBoth() {
        List<PartyMemberSpec.SpellsChoice> utility =
                List.of(new PartyMemberSpec.SpellsChoice(null, new SpellPicks(null, List.of("detect-magic"), null)));
        PartyMemberSpec.Hero spells = new PartyMemberSpec.Hero(
                null, null, 1, null, null, GenomeInput.of(BuildClass.WIZARD), utility, null, List.of(), null, List.of(), null);
        PartyMemberSpec.Hero both = new PartyMemberSpec.Hero(
                null, null, 1, null, null, GenomeInput.of(BuildClass.WIZARD), utility, null, List.of(other(MAGIC_INITIATE)),
                null, List.of(), null);

        assertThat(view(spells).fidelity().text()).startsWith(MISSING_MOST + "the only chosen spell");
        assertThat(view(both).fidelity().text())
                .startsWith(MISSING_MOST + "the only chosen feat, the only chosen spell");
        assertThat(view(both).fidelity().entries()).extracting(HeroView.Graded::of, HeroView.Graded::from)
                .containsSubsequence(tuple("feat", "other"), tuple("spell", "user"));
    }

    @Test
    void theNotesSayWhatWasLostWhatIsTakenOnTrustAndThatNoBackgroundWasNamed() {
        HeroView view = view(hero(12, BuildClass.FIGHTER, ofClass("ability-score-improvement", 12, "str", "str"),
                other(SKILLED)));

        assertThat(view.notes())
                .extracting(HeroView.Note::field, HeroView.Note::code)
                .containsExactly(
                        tuple("feats", "increase-lost"), tuple("feats", "feat-unexplained"), tuple("feats", "no-background"));
        assertThat(view.notes()).first()
                .extracting(HeroView.Note::text)
                .isEqualTo("Ability Score Improvement: 2 points were not added, because the score is already at 20.");
        assertThat(view(hero(5, BuildClass.FIGHTER)).notes()).isEmpty();
    }

    @Test
    void theNoteOfASheetWithNoBackgroundPromisesNoScores() {
        HeroView view = view(onASheet(5, BuildClass.FIGHTER, AbilityScores.of(16, 13, 14, 10, 10, 10), other(SKILLED)));

        assertThat(view.notes())
                .filteredOn(note -> "no-background".equals(note.code()))
                .extracting(HeroView.Note::text)
                .containsExactly("No background was named, so the hero has no background feat.");
    }

    static Stream<Arguments> stylesHeld() {
        String inPlace = ": the hero's class gives this Fighting Style already, so the class takes Defense in its place.";
        String nothing = ": the hero's class gives this Fighting Style already, so the feat changes no number.";
        return Stream.of(
                Arguments.of(BuildClass.PALADIN, 5, List.of("defense"), List.of("Defense" + nothing)),
                Arguments.of(BuildClass.FIGHTER, 5, List.of("great-weapon-fighting"),
                        List.of("Great Weapon Fighting" + inPlace)),
                Arguments.of(BuildClass.FIGHTER, 7, List.of("defense"), List.of("Defense" + nothing)),
                Arguments.of(BuildClass.FIGHTER, 5, List.of("great-weapon-fighting", "defense"),
                        List.of("Great Weapon Fighting" + inPlace, "Defense" + nothing)),
                // The greatsword leaves Archery nothing to do, and the class did not give Defense.
                Arguments.of(BuildClass.FIGHTER, 5, List.of("archery"), List.of()),
                Arguments.of(BuildClass.FIGHTER, 5, List.of("defense"), List.of()),
                Arguments.of(BuildClass.RANGER, 5, List.of("defense"), List.of()));
    }

    @ParameterizedTest
    @MethodSource("stylesHeld")
    void aStyleFeatForAStyleTheClassGivesAnywayHasANote(BuildClass c, int level, List<String> feats, List<String> notes) {
        PartyMemberSpec.FeatPick[] picks = feats.stream().map(feat -> other(feat)).toArray(PartyMemberSpec.FeatPick[]::new);

        assertThat(view(hero(level, c, picks)).notes())
                .filteredOn(note -> "style-already-held".equals(note.code()))
                .extracting(HeroView.Note::text)
                .containsExactlyElementsOf(notes);
    }

    @Test
    void aRoleLeavesItsFeatsToThePersonOnceTheyNameOne() {
        PartyMemberSpec.Hero silent = new PartyMemberSpec.Hero(null, null, 5, Role.TANK, null, GenomeInput.of(BuildClass.FIGHTER));
        PartyMemberSpec.Hero named = new PartyMemberSpec.Hero(null, null, 5, Role.TANK, null, GenomeInput.of(BuildClass.FIGHTER),
                List.of(), null, List.of(other(SKILLED)), null, List.of(), null);

        assertThat(view(silent).notes()).extracting(HeroView.Note::text)
                .contains("feats, items and species of the role are not chosen yet");
        assertThat(view(named).notes()).extracting(HeroView.Note::text)
                .contains("items and species of the role are not chosen yet");
    }

    @Test
    void aPartyWithFeatsFromLevel1To20IsPlayed() {
        EncounterResult result = fight(
                hero(1, BuildClass.ROGUE, background("criminal", "dex", "dex", "con")),
                hero(5, BuildClass.FIGHTER, background("soldier", "str", "str", "con"), ofClass(GRAPPLER, 4, "str")),
                hero(11, BuildClass.WIZARD, background("sage", "int", "int", "con"), ofClass(ALERT, 4)),
                hero(20, BuildClass.BARBARIAN, ofClass("boon-of-combat-prowess", 19, "str"), other(ALERT)));

        assertThat(result.log().events()).isNotEmpty();
        assertThat(result.members()).filteredOn(member -> member.hero() != null)
                .hasSize(4)
                .allSatisfy(member -> assertThat(member.hero().feats()).isNotEmpty());
    }
}
