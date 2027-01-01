package org.omnomnom.dnd.sim.application.encounter;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.omnomnom.dnd.sim.adapter.out.content.SqliteContentSource;
import org.omnomnom.dnd.sim.application.content.ContentCatalogs;
import org.omnomnom.dnd.sim.application.evaluation.GenomeInput;
import org.omnomnom.dnd.sim.domain.content.build.SpellList;
import org.omnomnom.dnd.sim.domain.content.build.SpellPicks;
import org.omnomnom.dnd.sim.domain.content.build.SpellRules;
import org.omnomnom.dnd.sim.domain.opt.genome.BuildClass;

/** What the answer says of how much of a hero's class features is played. */
class HeroFidelityAnswerTest {

    private static final String WHOLE_SPELLS = "spells";
    private static final String ONLY_SMALL = "A little weaker than at the table: only smaller things are missing.";

    static ContentCatalogs catalogs;

    @BeforeAll
    static void load() {
        try (SqliteContentSource source = SqliteContentSource.open()) {
            catalogs = ContentCatalogs.load(source);
        }
    }

    @Test
    void aClericOfLevelFiveIsToldWhatIsMissingMost() {
        HeroView.Fidelity fidelity = fidelity(BuildClass.CLERIC, 5);

        assertThat(fidelity).extracting(HeroView.Fidelity::tier, HeroView.Fidelity::text).containsExactly(
                "minimal", "Weaker than at the table. Missing most: Channel Divinity, Disciple of Life, Preserve Life.");
        assertThat(fidelity.entries()).startsWith(new HeroView.Graded("feature", "Channel Divinity", "standard",
                "not-played", "Channel Divinity is not played: neither Divine Spark nor Turn Undead."));
    }

    @Test
    void theBigGapsComeFirstAndThenByLevel() {
        assertThat(names(fidelity(BuildClass.CLERIC, 5))).containsExactly("Channel Divinity", "Disciple of Life",
                "Preserve Life", "Divine Order", "Spellcasting", "Life Domain Spells");
    }

    /** Sear Undead is a part of Channel Divinity, which is listed; Improved Brutal Strike is Brutal Strike again. */
    @Test
    void aGapThatAnotherEntrySaysIsNotSaidAgain() {
        assertThat(names(fidelity(BuildClass.CLERIC, 5))).isNotEmpty().contains("Channel Divinity").doesNotContain("Sear Undead");
        assertThat(names(fidelity(BuildClass.BARBARIAN, 17))).isNotEmpty().containsOnlyOnce("Brutal Strike")
                .noneMatch(name -> name.startsWith("Improved Brutal Strike"));
    }

    @ParameterizedTest
    @EnumSource(BuildClass.class)
    void onlyGapsAreListedInTheCodesOfTheContract(BuildClass c) {
        HeroView.Fidelity fidelity = fidelity(c, 20);

        assertThat(fidelity.tier()).isIn("full", "partial", "minimal");
        assertThat(fidelity.text()).isNotBlank();
        assertThat(fidelity.entries()).isNotEmpty().allSatisfy(entry -> assertThat(entry)
                .extracting(HeroView.Graded::of, HeroView.Graded::from).containsExactly("feature", "standard"));
        assertThat(fidelity.entries()).extracting(HeroView.Graded::grade).isNotEmpty().isSubsetOf("partial", "not-played");
    }

    /** The ranger has its slots, so its row is about the standard list, as another caster's is. */
    @Test
    void theRangersShortListIsSaidOfTheStandardListOnly() {
        assertThat(fidelity(BuildClass.RANGER, 5).entries()).filteredOn(entry -> "Spellcasting".equals(entry.name()))
                .singleElement()
                .extracting(HeroView.Graded::grade, HeroView.Graded::text).containsExactly("partial",
                        "From a short standard list they cast only Hunter's Mark and Cure Wounds: "
                                + "the Mark's Concentration shuts out Ensnaring Strike.");
        assertThat(names(chosen(BuildClass.RANGER, 5, null, List.of()))).isNotEmpty().doesNotContain("Spellcasting");
    }

    @Test
    void aWizardWithChosenSpellsHasOneLineAboutThem() {
        HeroView.Fidelity standard = fidelity(BuildClass.WIZARD, 5);
        HeroView.Fidelity chosen = chosen(BuildClass.WIZARD, 5, null, List.of("fireball"));

        assertThat(names(standard)).isNotEmpty().contains("Spellcasting").doesNotContain(WHOLE_SPELLS);
        assertThat(names(chosen)).isNotEmpty().containsOnlyOnce(WHOLE_SPELLS).doesNotContain("Spellcasting");
        assertThat(chosen.tier()).isEqualTo(standard.tier());
    }

    /** The row is about the standard list, which a hero with prepared spells of its own does not have. */
    @Test
    void namedPreparedSpellsTakeTheRowAboutTheStandardListAway() {
        HeroView.Fidelity high = chosen(BuildClass.WIZARD, 11, null, List.of("cone-of-cold"));
        HeroView.Fidelity low = chosen(BuildClass.WIZARD, 11, null, List.of("fireball"));
        HeroView.Fidelity cantrips = chosen(BuildClass.WIZARD, 11, List.of("fire-bolt"), null);

        assertThat(names(fidelity(BuildClass.WIZARD, 11))).contains("Spellcasting");
        assertThat(List.of(high.text(), low.text())).isNotEmpty().containsOnly(ONLY_SMALL);
        assertThat(names(high)).isNotEmpty().doesNotContain("Spellcasting");
        assertThat(names(low)).isNotEmpty().doesNotContain("Spellcasting");
        assertThat(names(cantrips)).contains("Spellcasting");
    }

    /** The picks of the review of this answer, which it first answered with "only smaller things are missing". */
    @ParameterizedTest
    @CsvSource(nullValues = "-", value = {
        "WIZARD, 5, mage-hand light, magic-missile misty-step web counterspell, minimal, all 6",
        "WIZARD, 11, -, cone-of-cold wall-of-force disintegrate globe-of-invulnerability counterspell misty-step"
                + " polymorph banishment web slow magic-missile telekinesis, partial, 10 of the 12",
        "WARLOCK, 5, mage-hand prestidigitation, counterspell misty-step, partial, all 4",
        "CLERIC, 1, '', detect-magic sanctuary purify-food-and-drink, minimal, all 3",
        "DRUID, 1, produce-flame druidcraft, detect-magic, partial, 2 of the 3",
    })
    void chosenSpellsThatAreNotPlayedAreTheFirstThingMissing(
            BuildClass c, int level, String cantrips, String prepared, String tier, String count) {
        HeroView.Fidelity fidelity = chosen(c, level, ids(cantrips), ids(prepared));

        assertThat(fidelity).extracting(HeroView.Fidelity::tier, HeroView.Fidelity::text)
                .containsExactly(tier, "Weaker than at the table. Missing most: " + count + " chosen spells.");
    }

    /** The standard cantrips are not the person's choice, so the line leaves them out. */
    @Test
    void onlyTheSpellsOfTheNamedListsAreCounted() {
        HeroView.Fidelity several = chosen(BuildClass.WIZARD, 5, null, List.of("misty-step", "web"));
        HeroView.Fidelity single = chosen(BuildClass.WIZARD, 5, null, List.of("web"));

        assertThat(several).extracting(HeroView.Fidelity::tier, HeroView.Fidelity::text)
                .containsExactly("minimal", "Weaker than at the table. Missing most: both chosen spells.");
        assertThat(single.text()).isEqualTo("Weaker than at the table. Missing most: the only chosen spell.");
    }

    /** A sorcerer with Draconic Resilience has the better Armor Class already: nothing is missing. */
    @Test
    void aChosenSpellThatChangesNothingIsNotMissing() {
        HeroView.Fidelity fidelity = chosen(BuildClass.SORCERER, 5, null, List.of("mage-armor", "fireball"));

        assertThat(fidelity.entries()).filteredOn(entry -> "mage-armor".equals(entry.name()))
                .extracting(HeroView.Graded::grade).containsExactly("no-effect");
        assertThat(fidelity.text()).doesNotContain("chosen spell");
    }

    @Test
    void anEmptyListIsNoGap() {
        for (HeroView.Fidelity fidelity : List.of(chosen(BuildClass.WIZARD, 5, null, List.of()),
                chosen(BuildClass.WIZARD, 5, List.of(), List.of()))) {
            assertThat(fidelity.text()).isEqualTo(ONLY_SMALL);
        }
    }

    /** One cantrip, which is played, and the spells named. */
    @Test
    void aThirdOfTheChosenSpellsMissingIsABigGapAndLessIsASmallOne() {
        HeroView.Fidelity third = chosen(BuildClass.WIZARD, 5, List.of("fire-bolt"), List.of("fireball", "web"));
        HeroView.Fidelity less =
                chosen(BuildClass.WIZARD, 5, List.of("fire-bolt"), List.of("fireball", "shield", "web"));

        assertThat(third.text()).isEqualTo("Weaker than at the table. Missing most: 1 of the 3 chosen spells.");
        assertThat(less).extracting(HeroView.Fidelity::tier, HeroView.Fidelity::text)
                .containsExactly("partial", ONLY_SMALL);
    }

    /** Only the named cantrips are counted: the standard list is played, and what it lacks stays said. */
    @Test
    void namedCantripsFollowTheSameRuleBesideTheRowsAboutTheStandardList() {
        HeroView.Fidelity fidelity = chosen(BuildClass.WIZARD, 11, List.of("fire-bolt", "mage-hand", "light"), null);

        assertThat(fidelity.text()).isEqualTo("Weaker than at the table. Missing most: 2 of the 3 chosen spells.");
        assertThat(names(fidelity)).contains("Spellcasting", WHOLE_SPELLS);
    }

    @Test
    void theRangersChosenSpellsThatAreNotPlayedAreSaidAsAnyOthers() {
        HeroView.Fidelity fidelity = chosen(BuildClass.RANGER, 5, null, List.of("goodberry", "longstrider"));

        assertThat(fidelity.text()).isEqualTo("Weaker than at the table. Missing most: both chosen spells.");
    }

    /** With every list a person can send, on every class that casts: the tier is drawn from the gaps the line names. */
    @ParameterizedTest
    @EnumSource(BuildClass.class)
    void theTierNeverContradictsTheLine(BuildClass c) {
        for (int level : List.of(1, 3, 5, 11, 17, 20)) {
            variants(c, level).forEach((variant, picks) -> {
                HeroView.Fidelity fidelity = resolvedFidelity(c, level, picks);
                String expected = fidelity.text().startsWith("Weaker") ? "partial minimal" : "partial";

                assertThat(fidelity.tier()).as("%s %d %s: %s", c, level, variant, fidelity.text()).isIn(
                        (Object[]) (fidelity.text().startsWith("Every") ? "full" : expected).split(" "));
            });
        }
    }

    /** The standard list, and for a class that casts, lists of every kind that the rules allow it. */
    private static Map<String, SpellPicks> variants(BuildClass c, int level) {
        Map<String, SpellPicks> variants = new LinkedHashMap<>();
        variants.put("standard", null);
        SpellRules rules = catalogs.heroes(level).martial().kitFor(c).spellRules();
        if (!rules.casts()) {
            return variants;
        }
        List<String> cantrips = own(rules, SpellList.CANTRIPS, true);
        List<String> unplayedCantrips = own(rules, SpellList.CANTRIPS, false);
        List<String> prepared = own(rules, SpellList.PREPARED, true);
        List<String> unplayed = own(rules, SpellList.PREPARED, false);
        if (!cantrips.isEmpty()) {
            variants.put("one cantrip", new SpellPicks(List.of(cantrips.getLast()), null, null));
        }
        variants.put("empty lists", new SpellPicks(List.of(), List.of(), null));
        variants.put("an empty prepared list", new SpellPicks(null, List.of(), null));
        if (!prepared.isEmpty()) {
            variants.put("one high spell", new SpellPicks(null, List.of(prepared.getLast()), null));
        }
        variants.put("only unplayed", new SpellPicks(first(unplayedCantrips, rules.allowed().cantrips()),
                first(unplayed, rules.allowed().prepared()), null));
        List<String> mixed = new ArrayList<>(first(prepared, 1));
        mixed.addAll(first(unplayed, Math.min(1, rules.allowed().prepared() - mixed.size())));
        variants.put("mixed", new SpellPicks(first(cantrips, Math.min(1, rules.allowed().cantrips())), mixed, null));
        return variants;
    }

    /** The spells of the class's own list that take a place, played or not, the highest last. */
    private static List<String> own(SpellRules rules, SpellList list, boolean played) {
        return rules.offers().stream()
                .filter(offer -> offer.lists().contains(list) && offer.spell().classes().contains(rules.classSlug()))
                .filter(offer -> offer.spell().grade().isPlayed() == played)
                .map(offer -> offer.spell().slug())
                .filter(id -> !rules.alwaysPrepared().contains(id))
                .toList();
    }

    private static List<String> first(List<String> ids, int most) {
        return ids.subList(0, Math.min(most, ids.size()));
    }

    private static List<String> ids(String list) {
        if (list == null) {
            return null;
        }
        return list.isEmpty() ? List.of() : List.of(list.split(" "));
    }

    /** Each spell of the table has an entry of its own, and the pact's line is the line about the spells. */
    @ParameterizedTest
    @CsvSource({
        "CLERIC, Life Domain Spells, Spellcasting",
        "PALADIN, Oath of Devotion Spells, Spellcasting",
        "SORCERER, Draconic Spells, Spellcasting",
        "WARLOCK, Fiend Spells, Pact Magic",
    })
    void theRowsTheSpellEntriesSayAreLeftOut(BuildClass c, String table, String spellcasting) {
        assertThat(names(fidelity(c, 5))).contains(table, spellcasting);
        assertThat(names(chosen(c, 5, null, List.of()))).isNotEmpty().contains(WHOLE_SPELLS).doesNotContain(table, spellcasting);
        assertThat(names(chosen(c, 5, List.of(), null))).isNotEmpty().contains(spellcasting).doesNotContain(table);
    }

    @Test
    void aBardsRowsAboutItsStandardListsGoWhenItNamesThem() {
        assertThat(names(chosen(BuildClass.BARD, 11, List.of("vicious-mockery"), null)))
                .contains("Magical Secrets", "Magical Discoveries");
        assertThat(names(chosen(BuildClass.BARD, 11, null, List.of("healing-word"))))
                .isNotEmpty().contains("Magical Discoveries").doesNotContain("Magical Secrets");
        HeroView.Fidelity discoveries = resolvedFidelity(BuildClass.BARD, 11,
                new SpellPicks(null, null, List.of("bless", "fireball")));
        assertThat(names(discoveries)).isNotEmpty().contains("Magical Secrets").doesNotContain("Magical Discoveries");
    }

    private static HeroView.Fidelity fidelity(BuildClass c, int level) {
        return resolvedFidelity(c, level, null);
    }

    private static HeroView.Fidelity chosen(BuildClass c, int level, List<String> cantrips, List<String> prepared) {
        return resolvedFidelity(c, level, new SpellPicks(cantrips, prepared, null));
    }

    private static HeroView.Fidelity resolvedFidelity(BuildClass c, int level, SpellPicks picks) {
        List<PartyMemberSpec.SpellsChoice> spells = picks == null ? List.of()
                : List.of(new PartyMemberSpec.SpellsChoice(null, picks));
        var spec = new PartyMemberSpec.Hero(null, null, level, null, null, GenomeInput.of(c), spells);
        return HeroResolver.resolve(spec, "hero", "party[0]", catalogs.heroes(level).martial()).view().fidelity();
    }

    private static List<String> names(HeroView.Fidelity fidelity) {
        return fidelity.entries().stream().map(HeroView.Graded::name).toList();
    }
}
