package org.omnomnom.dnd.sim.domain.content.build;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.IntStream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.omnomnom.dnd.sim.adapter.out.content.SqliteContentSource;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.HeroHabits;
import org.omnomnom.dnd.sim.domain.combat.spell.Spell;
import org.omnomnom.dnd.sim.domain.content.spell.SpellEntry;
import org.omnomnom.dnd.sim.domain.content.spell.SpellGrade;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.grid.Cell;

/** What a hero of a class and level may choose among its spells, and every way a choice is wrong. */
class SpellRulesTest {

    private static final List<String> CLASSES = List.of("barbarian", "bard", "cleric", "druid", "fighter", "monk",
            "paladin", "ranger", "rogue", "sorcerer", "warlock", "wizard");

    private static SqliteContentSource source;

    @BeforeAll
    static void load() {
        source = SqliteContentSource.open();
    }

    @AfterAll
    static void close() {
        source.close();
    }

    /** Of the standard lists as they are today. */
    private static SpellRules rules(String classSlug, int level) {
        return rules(classSlug, level, HeroHabits.RULES_25);
    }

    private static SpellRules rules(String classSlug, int level, HeroHabits habits) {
        return ClassKit.load(source, classSlug, level, habits).spellRules();
    }

    private static SpellPicks cantrips(String... ids) {
        return new SpellPicks(List.of(ids), null, null);
    }

    private static SpellPicks prepared(String... ids) {
        return new SpellPicks(null, List.of(ids), null);
    }

    private static SpellPicks discoveries(String... ids) {
        return new SpellPicks(null, null, List.of(ids));
    }

    private static List<String> codes(SpellRules rules, SpellPicks picks) {
        return rules.problems(picks).stream()
                .map(problem -> problem.code() + " " + problem.list().code() + " " + problem.index())
                .toList();
    }

    // ---- counts --------------------------------------------------------------------------------

    /** The spells a class can name in a list that count against its number, its own first. */
    private static List<String> counted(SpellRules rules, SpellList list) {
        return rules.offers().stream()
                .filter(offer -> offer.lists().contains(list))
                .filter(offer -> offer.spell().classes().contains(rules.classSlug()))
                .map(offer -> offer.spell().slug())
                .filter(slug -> list != SpellList.PREPARED || !rules.alwaysPrepared().contains(slug))
                .toList();
    }

    @Test
    void asManySpellsAsTheCountAreAcceptedAndOneMoreIsRefusedAtEveryLevel() {
        for (HeroHabits habits : List.of(HeroHabits.RULES_25, HeroHabits.RULES_26)) {
            for (String classSlug : CLASSES) {
                for (int level = 1; level <= 20; level++) {
                    SpellRules rules = rules(classSlug, level, habits);
                    assertAtTheEdge(rules, SpellList.CANTRIPS, rules.allowed().cantrips());
                    assertAtTheEdge(rules, SpellList.PREPARED, rules.allowed().prepared());
                }
            }
        }
    }

    private static void assertAtTheEdge(SpellRules rules, SpellList list, int most) {
        if (most == 0) {
            return;
        }
        List<String> offered = counted(rules, list);
        String hero = rules.classSlug() + " " + rules.level() + " " + list;
        assertThat(rules.problems(picks(list, offered.subList(0, most)))).as(hero).isEmpty();
        assertThat(codes(rules, picks(list, offered.subList(0, most + 1)))).as(hero)
                .containsExactly("too-many-spells " + list.code() + " -1");
    }

    private static SpellPicks picks(SpellList list, List<String> ids) {
        return list == SpellList.CANTRIPS ? new SpellPicks(ids, null, null) : new SpellPicks(null, ids, null);
    }

    /** SRD 5.2.1 p.77 and p.41. The seed had other numbers here until dnd-app corrected them. */
    @Test
    void theCountsOfWizardAndDruidAreTheSrds() {
        assertThat(IntStream.rangeClosed(13, 20).mapToObj(level -> rules("wizard", level).allowed().prepared()))
                .containsExactly(17, 18, 19, 21, 22, 23, 24, 25);
        assertThat(IntStream.rangeClosed(1, 20).mapToObj(level -> rules("druid", level).allowed().cantrips()))
                .containsExactly(2, 2, 2, 3, 3, 3, 3, 3, 3, 4, 4, 4, 4, 4, 4, 4, 4, 4, 4, 4);
    }

    @Test
    void aClassWithoutSpellsMayChooseNone() {
        for (String classSlug : List.of("barbarian", "fighter", "monk", "rogue")) {
            SpellRules rules = rules(classSlug, 20);
            assertThat(rules.casts()).as(classSlug).isFalse();
            assertThat(rules.allowed()).isEqualTo(new SpellRules.Allowed(0, 0, 0, 0, null));
            assertThat(rules.offers()).as(classSlug).isEmpty();
        }
    }

    // ---- refusals ------------------------------------------------------------------------------

    @Test
    void anUnknownSpellIsNamedCutShort() {
        SpellProblem problem = rules("wizard", 5).problems(prepared("fireball", "x".repeat(200))).getFirst();

        assertThat(problem).extracting(SpellProblem::code, SpellProblem::index).containsExactly("unknown-spell", 1);
        assertThat(problem.text()).contains("x".repeat(64)).doesNotContain("x".repeat(65));
    }

    @Test
    void aSpellOfAnotherListTooHighOrInTheWrongListIsRefused() {
        SpellRules wizard = rules("wizard", 5);

        assertThat(codes(wizard, prepared("cure-wounds", "fire-bolt", "blight", "fireball", "fireball")))
                .containsExactly("spell-not-on-list prepared 0", "wrong-spell-level prepared 1",
                        "spell-level-too-high prepared 2", "duplicate-spell prepared 4");
        assertThat(codes(wizard, cantrips("shield", "fire-bolt")))
                .containsExactly("wrong-spell-level cantrips 0");
    }

    @Test
    void aClassWithoutCantripsMayNameNone() {
        SpellRules paladin = rules("paladin", 5);

        assertThat(codes(paladin, cantrips("fire-bolt"))).containsExactly("too-many-spells cantrips -1");
        assertThat(paladin.problems(cantrips("fire-bolt")).getFirst().text()).isEqualTo("1 named, a paladin of level 5 has no cantrips");
        assertThat(paladin.problems(cantrips())).isEmpty();
    }

    @Test
    void theCountSaysWhatWasNamedAndWhatTheHeroPrepares() {
        SpellRules wizard = rules("wizard", 7);
        List<String> thirteen = counted(wizard, SpellList.PREPARED).subList(0, 13);

        assertThat(wizard.problems(picks(SpellList.PREPARED, thirteen)).getFirst().text())
                .isEqualTo("13 named, a wizard of level 7 prepares 11");
    }

    @Test
    void aSpellThatIsAlwaysPreparedMayBeNamedAndTakesNoPlace() {
        SpellRules cleric = rules("cleric", 3);
        List<String> six = new ArrayList<>(counted(cleric, SpellList.PREPARED).subList(0, cleric.allowed().prepared()));
        six.add("cure-wounds");

        assertThat(cleric.problems(picks(SpellList.PREPARED, six))).isEmpty();
    }

    @Test
    void theWarlocksHighSpellsAreSentToMysticArcanum() {
        SpellRules warlock = rules("warlock", 11);

        assertThat(warlock.problems(prepared("eyebite")).getFirst())
                .extracting(SpellProblem::code, SpellProblem::text)
                .containsExactly("spell-level-too-high",
                        "Eyebite is a level 6 spell; a warlock casts it with Mystic Arcanum, so name it under mysticArcanum");
        assertThat(rules("warlock", 9).problems(prepared("eyebite")).getFirst().text()).doesNotContain("Arcanum");
    }

    @Test
    void theRangersHighestSlotIsTheTablesThoughTheEngineHasNone() {
        SpellRules ranger = rules("ranger", 5);

        assertThat(ranger.highestSlot()).isEqualTo(2);
        assertThat(ranger.problems(prepared("cure-wounds"))).isEmpty();
    }

    @Test
    void aCircleSpellSaysThatItCannotBeChosenYet() {
        SpellRules druid = rules("druid", 3);

        assertThat(druid.problems(prepared("burning-hands")).getFirst().text()).isEqualTo("Circle Spells cannot be chosen yet");
        assertThat(druid.problems(prepared("magic-missile")).getFirst().text()).isEqualTo("Magic Missile is not on the druid list");
    }

    @Test
    void aLandThatGivesItsSpellsByItselfIsWhatARefusedCircleSpellSays() {
        SpellRules druid = landGiven(3);

        assertThat(druid.problems(cantrips("fire-bolt")).getFirst().text()).isEqualTo(
                "Circle Spells cannot be chosen: the druid's land is the Arid one, which gives its spells by itself");
        assertThat(druid.problems(prepared("burning-hands"))).isEmpty();
    }

    @Test
    void theCantripOfTheLandIsNoChosenCantripAndIsCastOnceAllTheSame() {
        ClassKit kit = ClassKit.load(source, "druid", 3, HeroHabits.RULES_26);
        SpellPicks standard = kit.spellRules().standard();

        assertThat(standard.cantrips()).isNotEmpty().doesNotContain("fire-bolt");
        assertThat(kit.spellRules().lists(new SpellPicks(null, List.of(), null)).cantrips())
                .containsExactlyElementsOf(standard.cantrips());
        Combatant named = kit.with(new HeroChoices(null, standard))
                .caster("d", "Druid", Side.PARTY, new Cell(0, 0), AbilityScores.allTens());
        assertThat(named.cantrips()).extracting(Spell::id).containsOnlyOnce("fire-bolt");
    }

    /** The rules of a druid whose land gives its spells, as the new habits have it. */
    private static SpellRules landGiven(int level) {
        return ClassKit.load(source, "druid", level, HeroHabits.RULES_26).spellRules();
    }

    // ---- the bard ------------------------------------------------------------------------------

    @Test
    void magicalSecretsOpenTheOtherListsFromLevelTenAndNoFurtherThanTheirNumber() {
        assertThat(codes(rules("bard", 9), prepared("guiding-bolt"))).containsExactly("spell-not-on-list prepared 0");
        SpellRules bard = rules("bard", 10);

        assertThat(bard.problems(prepared("guiding-bolt", "fireball"))).isEmpty();
        assertThat(codes(bard, prepared("guiding-bolt", "fireball", "shield")))
                .containsExactly("too-many-spells prepared -1");
        assertThat(IntStream.of(9, 10, 11, 12, 13, 20).mapToObj(level -> rules("bard", level).allowed().fromOtherLists()))
                .containsExactly(0, 2, 4, 5, 7, 19);
    }

    @Test
    void magicalDiscoveriesAreForALoreBardFromLevelSix() {
        assertThat(codes(rules("bard", 5), discoveries("fireball"))).containsExactly("discoveries-not-available magicalDiscoveries -1");
        assertThat(codes(rules("wizard", 9), discoveries("fireball"))).containsExactly("discoveries-not-available magicalDiscoveries -1");
        assertThat(rules("wizard", 9).problems(discoveries())).isEmpty();
        SpellRules bard = rules("bard", 6);

        assertThat(bard.allowed().magicalDiscoveries()).isEqualTo(2);
        assertThat(bard.problems(discoveries("fireball", "shield"))).isEmpty();
        assertThat(bard.problems(discoveries("fire-bolt", "shield"))).isEmpty();
        assertThat(codes(bard, discoveries("fireball", "shield", "bless"))).containsExactly("too-many-spells magicalDiscoveries -1");
        assertThat(codes(bard, discoveries("vicious-mockery", "eldritch-blast")))
                .containsExactly("spell-not-on-list magicalDiscoveries 0", "spell-not-on-list magicalDiscoveries 1");
        assertThat(codes(bard, discoveries("blight"))).containsExactly("spell-level-too-high magicalDiscoveries 0");
        List<String> asMany = counted(bard, SpellList.PREPARED).subList(0, bard.allowed().prepared());
        assertThat(asMany).hasSize(10).doesNotContain("fireball", "shield");
        assertThat(bard.problems(new SpellPicks(null, asMany, List.of("fireball", "shield")))).isEmpty();
    }

    // ---- what the choice comes to --------------------------------------------------------------

    @Test
    void theOrderInWhichSpellsAreSentDoesNotMatter() {
        SpellRules wizard = rules("wizard", 5);

        assertThat(wizard.lists(prepared("shield", "magic-missile", "fireball", "blur", "burning-hands")).prepared())
                .isEqualTo(wizard.lists(prepared("burning-hands", "blur", "fireball", "magic-missile", "shield")).prepared())
                .containsExactly("burning-hands", "fireball", "shield", "magic-missile", "blur");
    }

    @Test
    void aListThatWasNotChosenStaysTheStandardOne() {
        SpellRules wizard = rules("wizard", 5);

        SpellPicks held = wizard.lists(prepared("shield"));
        assertThat(held.cantrips()).isEqualTo(wizard.standard().cantrips()).isNotEmpty();
        assertThat(held.prepared()).containsExactly("shield");
        assertThat(wizard.standard().prepared()).contains(MageArmor.SPELL_ID, "fireball");
    }

    // ---- Mystic Arcanum ------------------------------------------------------------------------

    private static SpellPicks arcanum(String... ids) {
        return new SpellPicks(null, null, null, List.of(ids));
    }

    @Test
    void aWarlockHasAnArcanumOfOneMoreLevelAtElevenThirteenFifteenAndSeventeen() {
        assertThat(IntStream.of(11, 12, 13, 15, 17, 20).mapToObj(level -> rules("warlock", level).allowed().mysticArcanum()))
                .containsExactly(List.of(6), List.of(6), List.of(6, 7), List.of(6, 7, 8), List.of(6, 7, 8, 9), List.of(6, 7, 8, 9));
        assertThat(rules("warlock", 10).allowed().mysticArcanum()).isNull();
        assertThat(rules("wizard", 20).allowed().mysticArcanum()).isNull();
    }

    @Test
    void onlyAWarlockOfElevenOrMoreMayNameAnArcanum() {
        assertThat(codes(rules("warlock", 10), arcanum("eyebite"))).containsExactly("arcanum-not-available mysticArcanum -1");
        assertThat(codes(rules("wizard", 20), arcanum("eyebite"))).containsExactly("arcanum-not-available mysticArcanum -1");
        assertThat(rules("warlock", 10).problems(arcanum())).isEmpty();
        assertThat(rules("warlock", 10).problems(arcanum("eyebite")).getFirst().text())
                .isEqualTo("only a warlock of level 11 or higher has Mystic Arcanum");
    }

    @Test
    void theArcanumTakesOneSpellOfEachLevelItHas() {
        SpellRules eleven = rules("warlock", 11);

        assertThat(eleven.problems(arcanum("eyebite"))).isEmpty();
        assertThat(codes(eleven, arcanum("eyebite", "circle-of-death"))).containsExactly("too-many-spells mysticArcanum -1");
        assertThat(eleven.problems(arcanum("eyebite", "circle-of-death")).getFirst().text())
                .isEqualTo("2 spells of level 6 named, Mystic Arcanum holds one of each level");
        assertThat(codes(eleven, arcanum("finger-of-death", "hold-monster", "disintegrate", "eyebite", "eyebite")))
                .containsExactly("spell-level-too-high mysticArcanum 0", "wrong-spell-level mysticArcanum 1",
                        "spell-not-on-list mysticArcanum 2", "duplicate-spell mysticArcanum 4");
        assertThat(rules("warlock", 17).problems(arcanum("circle-of-death", "finger-of-death", "befuddlement", "weird")))
                .isEmpty();
    }

    @Test
    void theArcanumStandsApartFromThePreparedSpells() {
        SpellRules warlock = rules("warlock", 17);
        List<String> asMany = counted(warlock, SpellList.PREPARED).subList(0, warlock.allowed().prepared());

        assertThat(warlock.problems(new SpellPicks(null, asMany, null, List.of("weird", "eyebite")))).isEmpty();
        assertThat(warlock.lists(new SpellPicks(null, asMany, null, List.of("weird", "eyebite"))).mysticArcanum())
                .containsExactly("eyebite", "weird");
        assertThat(warlock.standard().mysticArcanum()).isEmpty();
        assertThat(warlock.lists(prepared("hex")).mysticArcanum()).isEmpty();
        assertThat(rules("warlock", 10).standard().mysticArcanum()).isNull();
        assertThat(rules("wizard", 17).standard().mysticArcanum()).isNull();
    }

    @Test
    void theStandardArcanaOfTheLongerListsStayWhereNoneIsNamed() {
        SpellRules warlock = rules("warlock", 17, HeroHabits.RULES_26);
        List<String> arcana = List.of("circle-of-death", "finger-of-death", "befuddlement", "weird");

        assertThat(warlock.standard().mysticArcanum()).containsExactlyElementsOf(arcana);
        assertThat(warlock.lists(prepared("hex")).mysticArcanum()).containsExactlyElementsOf(arcana);
    }

    @Test
    void theListOffersTheArcanumSpellsOfTheWarlocksLevels() {
        SpellRules warlock = rules("warlock", 13);

        assertThat(counted(warlock, SpellList.ARCANUM)).contains("eyebite", "finger-of-death").doesNotContain("weird", "hex");
        assertThat(counted(rules("warlock", 9), SpellList.ARCANUM)).isEmpty();
        assertThat(counted(rules("wizard", 20), SpellList.ARCANUM)).isEmpty();
    }

    // ---- Words of Creation ---------------------------------------------------------------------

    /** Words of Creation gives a second target, which is not played: the list and the answer must say so for such a bard. */
    @Test
    void theWordsOfAHeroWithWordsOfCreationAreOnlyPartlyPlayed() {
        for (String slug : List.of("power-word-heal", "power-word-kill")) {
            SpellEntry bards = entry(rules("bard", 20), slug);
            assertThat(bards.grade()).as(slug).isEqualTo(SpellGrade.PARTIAL);
            assertThat(bards.text()).as(slug).contains("Words of Creation gives them no second target.");
        }
        assertThat(entry(rules("bard", 19), "power-word-kill").text()).doesNotContain("Words of Creation");
        assertThat(entry(rules("wizard", 20), "power-word-kill").text()).doesNotContain("Words of Creation");
    }

    private static SpellEntry entry(SpellRules rules, String slug) {
        return rules.offers().stream()
                .map(SpellRules.Offer::spell)
                .filter(spell -> spell.slug().equals(slug))
                .findFirst()
                .orElseThrow();
    }
}
