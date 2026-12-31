package org.omnomnom.dnd.sim.domain.content.build;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.omnomnom.dnd.sim.adapter.out.content.SqliteContentSource;
import org.omnomnom.dnd.sim.domain.content.ClassInfo;
import org.omnomnom.dnd.sim.domain.content.spell.SpellEntry;

/** The written-out table of always-prepared spells, held against the text of the seed's features. */
class AlwaysPreparedTest {

    private static final Set<String> TABLES = Set.of("life-domain-spells", "fiend-patron-fiend-spells",
            "draconic-sorcery-draconic-spells", "devotion-oath-of-devotion-spells", "land-circle-of-the-land-spells");

    private static SqliteContentSource source;
    private static Map<String, String> names;

    @BeforeAll
    static void load() {
        source = SqliteContentSource.open();
        names = source.spells().stream().collect(Collectors.toMap(SpellEntry::slug, SpellEntry::name));
    }

    @AfterAll
    static void close() {
        source.close();
    }

    private static List<AlwaysPrepared.Row> rows() {
        return Stream.of(AlwaysPrepared.ROWS, AlwaysPrepared.CIRCLE_SPELLS, AlwaysPrepared.ARID_LAND).flatMap(List::stream).toList();
    }

    @Test
    void everyRowsFeatureIsTheClasssAndHeldAtTheRowsLevel() {
        for (AlwaysPrepared.Row row : rows()) {
            ClassInfo info = source.classInfo(row.classSlug());
            assertThat(info.hasFeature(row.feature(), row.level())).as("%s", row).isTrue();
            if (!TABLES.contains(row.feature())) {
                assertThat(info.hasFeature(row.feature(), row.level() - 1)).as("%s", row).isFalse();
                assertThat(text(row.feature())).as("%s", row)
                        .contains(row.spells().stream().map(names::get).toArray(String[]::new));
            }
        }
    }

    @Test
    void eachTableFeaturesRowsAreWhatItsTextSays() {
        for (String feature : TABLES) {
            List<AlwaysPrepared.Row> ofTheFeature = rows().stream().filter(row -> row.feature().equals(feature)).toList();
            assertThat(written(ofTheFeature)).as(feature).isEqualTo(table(text(feature)));
        }
    }

    /** The feature has a table for each kind of land: these rows are held against the Arid one alone. */
    @Test
    void theAridRowsAreWhatTheTableOfTheAridLandSays() {
        String text = text("land-circle-of-the-land-spells");

        assertThat(written(AlwaysPrepared.ARID_LAND)).isEqualTo(table(text.substring(text.indexOf("Arid Land"), text.indexOf("Polar Land"))));
    }

    private static Map<Integer, Set<String>> written(List<AlwaysPrepared.Row> rows) {
        Map<Integer, Set<String>> written = new HashMap<>();
        rows.forEach(row -> row.spells().forEach(
                slug -> written.computeIfAbsent(row.level(), level -> new HashSet<>()).add(names.get(slug))));
        return written;
    }

    /** The names by level of the tables in a feature's text, whose rows read "3 | A, B" or "3 / A, B". */
    private static Map<Integer, Set<String>> table(String text) {
        Map<Integer, Set<String>> table = new HashMap<>();
        for (String piece : text.split("(?<![0-9])(?=[0-9]{1,2} [|/] )")) {
            if (!piece.matches("(?s)[0-9]{1,2} [|/] .*")) {
                continue;
            }
            String row = piece.lines().findFirst().orElseThrow();
            int level = Integer.parseInt(row.substring(0, row.indexOf(' ')));
            String listed = row.substring(row.indexOf(' ') + 3).strip();
            table.computeIfAbsent(level, key -> new HashSet<>()).addAll(List.of(listed.split(", ")));
        }
        return table;
    }

    /** A feature's text with a straight apostrophe, and without the seed's one misspelt spell. */
    private static String text(String feature) {
        return source.featureText(feature).replace('’', '\'').replace("Shielf", "Shield");
    }

    @Test
    void aHeroHasTheRowsUpToTheirLevel() {
        assertThat(AlwaysPrepared.of("cleric", 2)).isEmpty();
        assertThat(AlwaysPrepared.of("cleric", 3)).containsExactly("aid", "bless", "cure-wounds", "lesser-restoration");
        assertThat(AlwaysPrepared.of("paladin", 5)).contains("divine-smite", "find-steed", "aid")
                .doesNotContain("beacon-of-hope");
        assertThat(AlwaysPrepared.of("wizard", 20)).isEmpty();
        assertThat(AlwaysPrepared.circleSpells("druid", 3)).contains("burning-hands").doesNotContain("fireball");
    }
}
