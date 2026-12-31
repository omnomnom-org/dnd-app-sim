package org.omnomnom.dnd.sim.domain.content.build;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.omnomnom.dnd.sim.adapter.out.content.SqliteContentSource;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;

/** What a hero of a class and level may not choose among feats, and what is said of it. */
class FeatRulesTest {

    private static final AbilityScores WEAK = AbilityScores.of(10, 10, 14, 15, 12, 13);

    private static SqliteContentSource source;

    @BeforeAll
    static void load() {
        source = SqliteContentSource.open();
    }

    @AfterAll
    static void close() {
        source.close();
    }

    private static FeatRules rules(String classSlug, int level) {
        return ClassKit.load(source, classSlug, level).featRules();
    }

    private static FeatChoice feat(Feat feat, FeatChoice.Source from, Integer level, Ability... raise) {
        return new FeatChoice(feat, from, level, List.of(raise), null, null);
    }

    private static FeatChoice atLevel(int level, Feat feat, Ability... raise) {
        return feat(feat, FeatChoice.Source.CLASS, level, raise);
    }

    private static FeatChoice other(Feat feat, Ability... raise) {
        return feat(feat, FeatChoice.Source.OTHER, null, raise);
    }

    private static FeatChoice initiate(String list) {
        return new FeatChoice(Feat.MAGIC_INITIATE, FeatChoice.Source.OTHER, null, List.of(), null, list);
    }

    private static BackgroundChoice background(Background background, Ability... raise) {
        return new BackgroundChoice(background, Arrays.asList(raise));
    }

    private static HeroChoices with(BackgroundChoice background, FeatChoice... feats) {
        return new HeroChoices(null, null, new FeatChoices(background, List.of(feats)));
    }

    private static List<FeatProblem> problems(FeatRules rules, HeroChoices choices) {
        return rules.problems(choices, WEAK, null);
    }

    private static List<FeatProblem> problems(String classSlug, int level, FeatChoice... feats) {
        return problems(rules(classSlug, level), with(null, feats));
    }

    @Test
    void theSlotsAreTheClasssFeatLevelsUpToTheHeros() {
        assertThat(rules("fighter", 12).slots()).containsExactly(4, 6, 8, 12);
        assertThat(rules("wizard", 3).slots()).isEmpty();
    }

    @Test
    void whatCanBePlayedHasNoProblems() {
        HeroChoices choices = with(background(Background.CRIMINAL, Ability.DEX, Ability.DEX, Ability.CON),
                atLevel(4, Feat.ABILITY_SCORE_IMPROVEMENT, Ability.DEX, Ability.DEX),
                atLevel(6, Feat.GRAPPLER, Ability.DEX), feat(Feat.ALERT, FeatChoice.Source.BACKGROUND, null),
                other(Feat.DEFENSE), other(Feat.SKILLED), other(Feat.SKILLED));
        assertThat(problems(rules("fighter", 8), choices)).isEmpty();
    }

    @Test
    void aBackgroundRaisesItsOwnAbilitiesInOneOfTwoShapes() {
        FeatRules rules = rules("fighter", 1);
        String text = "a criminal raises dex, con or int: one of them twice and another once, or each once";
        for (List<Ability> raise : List.of(List.<Ability>of(), List.of(Ability.DEX, Ability.DEX, Ability.DEX),
                List.of(Ability.DEX, Ability.CON), List.of(Ability.STR, Ability.STR, Ability.DEX))) {
            HeroChoices choices = with(new BackgroundChoice(Background.CRIMINAL, raise));
            assertThat(problems(rules, choices)).as(raise.toString())
                    .containsExactly(new FeatProblem("background-scores", FeatProblem.BACKGROUND, "raise", text));
        }
        HeroChoices acolyte = with(background(Background.ACOLYTE));
        assertThat(problems(rules, acolyte)).extracting(FeatProblem::text)
                .containsExactly("an acolyte raises int, wis or cha: one of them twice and another once, or each once");
    }

    @Test
    void withASheetNoRaiseIsAskedForAndAGivenOneIsHeldToTheRules() {
        FeatRules rules = rules("fighter", 4);
        FeatChoices open = new FeatChoices(background(Background.SOLDIER),
                List.of(atLevel(4, Feat.ABILITY_SCORE_IMPROVEMENT)));
        assertThat(rules.problems(new HeroChoices(WEAK, null, open), WEAK, null)).isEmpty();
        FeatChoices wrong = new FeatChoices(background(Background.SOLDIER, Ability.INT, Ability.INT, Ability.WIS),
                List.of(atLevel(4, Feat.ABILITY_SCORE_IMPROVEMENT, Ability.STR)));
        assertThat(rules.problems(new HeroChoices(WEAK, null, wrong), WEAK, null)).extracting(FeatProblem::code)
                .containsExactly("background-scores", "feat-choice");
    }

    @Test
    void aFeatOfTheClassNamesALevelAtWhichTheClassGivesOne() {
        assertThat(problems("fighter", 5, atLevel(6, Feat.ALERT))).containsExactly(new FeatProblem("no-such-slot", 0, "level",
                "a fighter of level 5 gets a feat at level 4, not at level 6"));
        assertThat(problems("fighter", 6, feat(Feat.ALERT, FeatChoice.Source.CLASS, null))).extracting(FeatProblem::text)
                .containsExactly("give the level of the feat: a fighter of level 6 gets a feat at levels 4 and 6");
        assertThat(problems("wizard", 3, atLevel(4, Feat.ALERT))).extracting(FeatProblem::text)
                .containsExactly("a wizard of level 3 gets no feat from their class yet");
        assertThat(problems("fighter", 8, atLevel(5, Feat.ALERT))).extracting(FeatProblem::text)
                .containsExactly("a fighter of level 8 gets a feat at levels 4, 6 and 8, not at level 5");
    }

    @Test
    void onlyAFeatOfTheClassHasALevel() {
        assertThat(problems("fighter", 5, feat(Feat.ALERT, FeatChoice.Source.OTHER, 4))).containsExactly(
                new FeatProblem("no-such-slot", 0, "level", "only a feat from class has a level; leave level out"));
    }

    @Test
    void aPlaceIsFilledOnce() {
        assertThat(problems("fighter", 5, atLevel(4, Feat.ALERT), atLevel(4, Feat.SKILLED)))
                .containsExactly(new FeatProblem("slot-taken", 1, "", "the feat of fighter level 4 is named twice"));
        FeatChoice alert = feat(Feat.ALERT, FeatChoice.Source.BACKGROUND, null);
        HeroChoices twice = with(background(Background.CRIMINAL, Ability.DEX, Ability.CON, Ability.INT), alert, alert);
        assertThat(problems(rules("fighter", 1), twice))
                .containsExactly(new FeatProblem("slot-taken", 1, "", "the feat of the background is named twice"));
    }

    @Test
    void aFeatFromTheBackgroundIsTheBackgroundsOwn() {
        FeatChoice savage = feat(Feat.SAVAGE_ATTACKER, FeatChoice.Source.BACKGROUND, null);
        HeroChoices criminal = with(background(Background.CRIMINAL, Ability.DEX, Ability.CON, Ability.INT), savage);
        assertThat(problems(rules("fighter", 1), criminal)).containsExactly(
                new FeatProblem("feat-not-for-slot", 0, "feat", "a criminal's feat is Alert, not Savage Attacker"));
        assertThat(problems("fighter", 1, savage)).containsExactly(new FeatProblem("feat-not-for-slot", 0, "feat",
                "name the background whose feat this is, or give the feat as from other"));
    }

    @Test
    void aFeatNeedsItsLevelAndItsClassFeature() {
        assertThat(problems("fighter", 5, other(Feat.BOON_OF_FATE, Ability.STR)))
                .containsExactly(new FeatProblem("feat-prerequisite", 0, "feat", "Boon of Fate needs level 19"));
        assertThat(problems("fighter", 19, atLevel(16, Feat.BOON_OF_FATE, Ability.STR))).extracting(FeatProblem::text)
                .containsExactly("Boon of Fate needs level 19");
        assertThat(problems("wizard", 5, other(Feat.ARCHERY))).extracting(FeatProblem::text)
                .containsExactly("Archery needs the Fighting Style feature, which a wizard does not have");
        assertThat(problems("ranger", 1, other(Feat.DEFENSE))).extracting(FeatProblem::text)
                .containsExactly("Defense needs the Fighting Style feature, which a ranger of level 1 does not have");
        assertThat(problems("warlock", 19, atLevel(19, Feat.BOON_OF_SPELL_RECALL, Ability.CHA))).extracting(FeatProblem::text)
                .containsExactly("Boon of Spell Recall needs the Spellcasting feature, which a warlock does not have");
        assertThat(problems("wizard", 19, atLevel(19, Feat.BOON_OF_SPELL_RECALL, Ability.INT))).isEmpty();
    }

    @Test
    void grapplerNeedsItsScoreBeforeItIsTaken() {
        // Strength 12 here: only Grappler's own +1 would make 13.
        AbilityScores twelve = AbilityScores.of(12, 10, 14, 15, 12, 13);
        FeatRules rules = rules("wizard", 4);
        HeroChoices alone = with(null, atLevel(4, Feat.GRAPPLER, Ability.STR));
        String text = "Grappler needs Strength or Dexterity 13 before it is taken";
        // Without a background the hero's +2 and +1 go to its highest scores: Intelligence and Constitution.
        assertThat(rules.problems(alone, twelve, null))
                .containsExactly(new FeatProblem("feat-prerequisite", 0, "feat", text));
        HeroChoices raised = with(background(Background.SOLDIER, Ability.STR, Ability.DEX, Ability.CON),
                atLevel(4, Feat.GRAPPLER, Ability.STR));
        assertThat(rules.problems(raised, twelve, null)).isEmpty();
    }

    @Test
    void onASheetTheFeatsOwnIncreaseIsTakenOffBeforeTheScoreIsJudged() {
        FeatRules rules = rules("wizard", 4);
        AbilityScores thirteen = AbilityScores.of(13, 12, 14, 15, 12, 13);
        FeatChoices strength = new FeatChoices(null, List.of(atLevel(4, Feat.GRAPPLER, Ability.STR)));
        FeatChoices open = new FeatChoices(null, List.of(atLevel(4, Feat.GRAPPLER)));
        assertThat(rules.problems(new HeroChoices(thirteen, null, strength), WEAK, null)).extracting(FeatProblem::code)
                .containsExactly("feat-prerequisite");
        assertThat(rules.problems(new HeroChoices(thirteen, null, open), WEAK, null)).isEmpty();
    }

    @Test
    void aFeatThatIsNotRepeatableIsHadOnce() {
        HeroChoices criminal = with(background(Background.CRIMINAL, Ability.DEX, Ability.CON, Ability.INT), other(Feat.ALERT));
        assertThat(problems(rules("fighter", 1), criminal)).containsExactly(new FeatProblem("feat-twice", 0, "feat",
                "Alert can be taken only once, and the background already gives it"));
        assertThat(problems("fighter", 4, atLevel(4, Feat.ALERT), other(Feat.ALERT))).containsExactly(
                new FeatProblem("feat-twice", 1, "feat", "Alert can be taken only once, and it is named twice"));
        assertThat(rules("fighter", 1).problems(with(null, other(Feat.DEFENSE)), WEAK, FightingStyle.DEFENSE))
                .containsExactly(new FeatProblem("feat-twice", 0, "feat",
                        "Defense can be taken only once, and the hero already has it as their fighting style"));
        assertThat(problems("fighter", 4, other(Feat.SKILLED), atLevel(4, Feat.SKILLED))).isEmpty();
    }

    @Test
    void magicInitiateIsTakenAgainOnlyWithAnotherList() {
        BackgroundChoice sage = background(Background.SAGE, Ability.INT, Ability.INT, Ability.CON);
        FeatRules rules = rules("fighter", 1);
        assertThat(problems(rules, with(sage, initiate("cleric")))).isEmpty();
        assertThat(problems(rules, with(null, initiate("cleric"), initiate("druid")))).isEmpty();
        assertThat(problems(rules, with(null, initiate(null)))).isEmpty();
        for (HeroChoices twice : List.of(with(sage, initiate("wizard")), with(sage, initiate(null)),
                with(null, initiate("druid"), initiate("druid")), with(null, initiate(null), initiate("druid")))) {
            assertThat(problems(rules, twice)).extracting(FeatProblem::code, FeatProblem::part)
                    .containsExactly(tuple("feat-twice", "feat"));
        }
    }

    @Test
    void aFeatRaisesAsManyOfItsAbilitiesAsItGivesPoints() {
        FeatRules fighter = rules("fighter", 4);
        AbilityScores strong = AbilityScores.of(15, 10, 14, 15, 12, 13);
        assertThat(fighter.problems(with(null, atLevel(4, Feat.GRAPPLER)), strong, null)).extracting(FeatProblem::text)
                .containsExactly("Grappler raises str or dex by 1: give choices.raise with one of them");
        assertThat(fighter.problems(with(null, atLevel(4, Feat.GRAPPLER, Ability.CON)), strong, null))
                .extracting(FeatProblem::part).containsExactly("choices.raise");
        assertThat(problems("fighter", 4, atLevel(4, Feat.ABILITY_SCORE_IMPROVEMENT, Ability.STR)))
                .extracting(FeatProblem::text).containsExactly("Ability Score Improvement raises two points:"
                        + " give choices.raise with two abilities, one of them named twice for +2");
        assertThat(problems("fighter", 4, other(Feat.DEFENSE, Ability.STR))).extracting(FeatProblem::text)
                .containsExactly("Defense has nothing to choose");
        assertThat(problems("fighter", 4, other(Feat.ALERT, Ability.STR))).extracting(FeatProblem::text)
                .containsExactly("Alert raises no score; leave raise out");
    }

    @Test
    void onlyAlertSwapsAndOnlyMagicInitiateTakesAList() {
        FeatChoice swaps = new FeatChoice(Feat.SKILLED, FeatChoice.Source.OTHER, null, List.of(), true, null);
        assertThat(problems("fighter", 1, swaps))
                .containsExactly(new FeatProblem("feat-choice", 0, "choices.swap", "Skilled has nothing to choose"));
        FeatChoice listed = new FeatChoice(Feat.ALERT, FeatChoice.Source.OTHER, null, List.of(), null, "cleric");
        assertThat(problems("fighter", 1, listed)).extracting(FeatProblem::text)
                .containsExactly("only Magic Initiate has a spell list to choose");
        assertThat(problems("fighter", 1, initiate("bard"))).containsExactly(new FeatProblem("feat-choice", 0,
                "choices.list", "Magic Initiate takes its spells from the cleric, druid or wizard list"));
        FeatChoice druid = new FeatChoice(Feat.MAGIC_INITIATE, FeatChoice.Source.BACKGROUND, null, List.of(), null, "druid");
        HeroChoices acolyte = with(background(Background.ACOLYTE, Ability.WIS, Ability.WIS, Ability.INT), druid);
        assertThat(problems(rules("fighter", 1), acolyte)).extracting(FeatProblem::text)
                .containsExactly("the Magic Initiate of an acolyte takes its spells from the cleric list");
    }
}
