package org.omnomnom.dnd.sim.adapter.out.content;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.params.ParameterizedTest;
import org.omnomnom.dnd.sim.domain.content.SpellCounts;
import org.omnomnom.dnd.sim.domain.content.spell.SpellCatalog;
import org.omnomnom.dnd.sim.domain.content.spell.SpellEntry;
import org.omnomnom.dnd.sim.domain.content.spell.SpellGrade;

/** The spells the content source reads from the seed, and the hand-written file that says how much of each is played. */
class SpellContentTest {

    private static final String HEADER = "slug\tgrade\ttext";

    private static SqliteContentSource source;
    private static List<SpellEntry> spells;

    @BeforeAll
    static void load() {
        source = SqliteContentSource.open();
        spells = source.spells();
    }

    @AfterAll
    static void close() {
        source.close();
    }

    @Test
    void everySpellOfTheSeedIsReadWithItsLevelAndClasses() {
        assertThat(spells).hasSize(339).extracting(SpellEntry::slug).doesNotHaveDuplicates();
        assertThat(spells).extracting(SpellEntry::level).isSorted();
        SpellEntry fireball = named("fireball");
        assertThat(fireball.name()).isEqualTo("Fireball");
        assertThat(fireball.level()).isEqualTo(3);
        assertThat(fireball.classes()).containsExactlyInAnyOrder("sorcerer", "wizard");
    }

    @Test
    void theSpellsAreReadOnceForEveryoneWhoAsks() {
        assertThat(source.spells()).isSameAs(spells);
    }

    @Test
    void theClassListOfASpellAgreesWithTheListOfTheClass() {
        for (String slug : List.of("bard", "cleric", "druid", "paladin", "ranger", "sorcerer", "warlock", "wizard")) {
            Set<String> list = spells.stream().filter(s -> s.classes().contains(slug))
                    .map(SpellEntry::slug).collect(Collectors.toSet());
            assertThat(list).as(slug).isNotEmpty().isEqualTo(source.spellList(slug));
        }
    }

    @Test
    void everySpellTheEnginePlaysIsGradedAsPlayed() {
        List<String> played = Stream.concat(SpellCatalog.all().keySet().stream(), Stream.of("mage-armor", "divine-smite"))
                .toList();
        assertThat(played).isNotEmpty();
        for (String slug : played) {
            assertThat(named(slug).grade().isPlayed()).as(slug).isTrue();
        }
        List<String> graded = spells.stream().filter(s -> s.grade().isPlayed()).map(SpellEntry::slug).toList();
        assertThat(graded).containsExactlyInAnyOrderElementsOf(played);
    }

    @Test
    void aSpellWithoutALineIsNotPlayedAndSaysSo() {
        SpellEntry missile = named("magic-missile");
        assertThat(missile.grade()).isEqualTo(SpellGrade.NOT_PLAYED);
        assertThat(missile.text()).isEqualTo("The simulator does not play this spell yet.");
    }

    @Test
    void aPartialSpellSaysWhatIsMissing() {
        assertThat(named("haste").grade()).isEqualTo(SpellGrade.PARTIAL);
        assertThat(named("haste").text()).isEqualTo("Speed is not doubled, no Advantage on Dexterity saves.");
        assertThat(named("fire-bolt").grade()).isEqualTo(SpellGrade.FULL);
    }

    /** What a higher slot gives these is played since rules version 26, which was all that was missing. */
    @ParameterizedTest
    @ValueSource(strings = {"healing-word", "hold-person", "bless", "shield"})
    void aSpellThatAHigherSlotWasAllThatWasMissingOfIsWhole(String slug) {
        assertThat(named(slug).grade()).isEqualTo(SpellGrade.FULL);
    }

    @Test
    void theCountsAreThoseOfTheSeedTable() {
        assertThat(source.spellCounts("wizard", 5)).isEqualTo(new SpellCounts(4, 9));
        assertThat(source.spellCounts("warlock", 1)).isEqualTo(new SpellCounts(2, 2));
        assertThat(source.spellCounts("paladin", 3)).isEqualTo(new SpellCounts(0, 4));
        assertThat(source.spellCounts("fighter", 5)).isEqualTo(new SpellCounts(0, 0));
    }

    @Test
    void aFileThatCannotBeReadIsRefused() {
        List<String> badGrade = List.of(HEADER, "shield\tmostly\tSomething.");
        assertThatThrownBy(() -> SpellFidelityFile.parse(badGrade)).isInstanceOf(IllegalStateException.class);
        List<String> twice = List.of(HEADER, "shield\tfull\tPlayed.", "shield\tfull\tPlayed.");
        assertThatThrownBy(() -> SpellFidelityFile.parse(twice)).isInstanceOf(IllegalStateException.class);
        List<String> noHeader = List.of("shield\tfull\tPlayed.");
        assertThatThrownBy(() -> SpellFidelityFile.parse(noHeader)).isInstanceOf(IllegalStateException.class);
    }

    private static SpellEntry named(String slug) {
        return spells.stream().filter(s -> s.slug().equals(slug)).findFirst().orElseThrow();
    }
}
