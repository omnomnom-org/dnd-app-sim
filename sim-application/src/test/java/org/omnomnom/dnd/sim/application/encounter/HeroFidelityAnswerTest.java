package org.omnomnom.dnd.sim.application.encounter;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.omnomnom.dnd.sim.adapter.out.content.SqliteContentSource;
import org.omnomnom.dnd.sim.application.content.ContentCatalogs;
import org.omnomnom.dnd.sim.application.evaluation.GenomeInput;
import org.omnomnom.dnd.sim.domain.content.build.SpellPicks;
import org.omnomnom.dnd.sim.domain.opt.genome.BuildClass;

/** What the answer says of how much of a hero's class features is played. */
class HeroFidelityAnswerTest {

    private static final String WHOLE_SPELLS = "spells";
    private static final String ABOVE_THREE = "Spells above level 3";

    static ContentCatalogs catalogs;

    @BeforeAll
    static void load() {
        try (SqliteContentSource source = SqliteContentSource.open()) {
            catalogs = ContentCatalogs.load(source);
        }
    }

    @Test
    void aFighterOfLevelFiveIsToldWhatIsMissingMost() {
        HeroView.Fidelity fidelity = fidelity(BuildClass.FIGHTER, 5);

        assertThat(fidelity).extracting(HeroView.Fidelity::tier, HeroView.Fidelity::text).containsExactly(
                "minimal", "Weaker than at the table. Missing most: Second Wind, Weapon Mastery, Action Surge.");
        assertThat(fidelity.entries()).startsWith(new HeroView.Graded("feature", "Second Wind", "standard", "not-played",
                "Second Wind is not played: they never heal themselves with it."));
    }

    @Test
    void theBigGapsComeFirstAndThenByLevel() {
        assertThat(names(fidelity(BuildClass.FIGHTER, 5)))
                .containsExactly("Second Wind", "Weapon Mastery", "Action Surge", "Tactical Mind", "Remarkable Athlete");
    }

    /** Tactical Shift is a part of Second Wind, which is listed; Improved Brutal Strike is Brutal Strike again. */
    @Test
    void aGapThatAnotherEntrySaysIsNotSaidAgain() {
        assertThat(names(fidelity(BuildClass.FIGHTER, 5))).isNotEmpty().contains("Second Wind").doesNotContain("Tactical Shift");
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

    @Test
    void theRangersMissingSpellSlotsAreSaidOnce() {
        for (HeroView.Fidelity fidelity : List.of(
                fidelity(BuildClass.RANGER, 5), chosen(BuildClass.RANGER, 5, null, List.of()))) {
            assertThat(fidelity.entries()).filteredOn(entry -> "Spellcasting".equals(entry.name())).singleElement()
                    .extracting(HeroView.Graded::grade, HeroView.Graded::text).containsExactly("not-played",
                            "Their spell slots are not played yet, so of their spells only Hunter's Mark is cast.");
        }
    }

    @Test
    void aWizardWithChosenSpellsHasOneLineAboutThem() {
        HeroView.Fidelity standard = fidelity(BuildClass.WIZARD, 5);
        HeroView.Fidelity chosen = chosen(BuildClass.WIZARD, 5, null, List.of("fireball"));

        assertThat(names(standard)).isNotEmpty().contains("Spellcasting").doesNotContain(WHOLE_SPELLS);
        assertThat(names(chosen)).isNotEmpty().containsOnlyOnce(WHOLE_SPELLS).doesNotContain("Spellcasting");
        assertThat(chosen.tier()).isEqualTo(standard.tier());
    }

    /** The row would be untrue of a hero that holds such a spell, and stays for one who holds none. */
    @Test
    void aChosenSpellAboveLevelThreeTakesTheMissingSpellsOutOfTheText() {
        HeroView.Fidelity high = chosen(BuildClass.WIZARD, 11, null, List.of("cone-of-cold"));
        HeroView.Fidelity low = chosen(BuildClass.WIZARD, 11, null, List.of("fireball"));

        assertThat(fidelity(BuildClass.WIZARD, 11).text()).contains(ABOVE_THREE);
        assertThat(low.text()).contains(ABOVE_THREE);
        assertThat(high.text()).isEqualTo("A little weaker than at the table: only smaller things are missing.");
        assertThat(names(high)).isNotEmpty().doesNotContain(ABOVE_THREE);
        assertThat(names(low)).isNotEmpty().doesNotContain(ABOVE_THREE);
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
