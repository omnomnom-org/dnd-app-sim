package org.omnomnom.dnd.sim.adapter.out.content;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.omnomnom.dnd.sim.domain.content.build.FeatureFidelity;
import org.omnomnom.dnd.sim.domain.content.spell.SpellGrade;

/**
 * The hand-written table of what is played of each class feature: every feature of the seed has its row, every row says
 * all it has to, and the reader refuses a line it cannot read. Whether a row is true is shown by fights
 * ({@code FeatureFidelityTruthTest}).
 */
class FeatureFidelityFileTest {

    /** A feature graded anew at a higher level under a name of its own. */
    private static final String ABOVE_LEVEL_3 = "Spells above level 3";

    private static final int LONGEST_TEXT = 130;

    private static List<FeatureFidelity> rows;
    private static List<SeedFeature> seed;

    private record SeedFeature(String slug, String name, int level, String classSlug, String subclass) {}

    @BeforeAll
    static void load() throws SQLException {
        rows = FeatureFidelityFile.load();
        seed = new ArrayList<>();
        try (Connection conn = SeedDatabase.open();
                Statement statement = conn.createStatement();
                ResultSet found = statement.executeQuery("SELECT f.featureSlug, f.featureName, f.level, c.classSlug,"
                        + " s.subclassSlug FROM ClassFeature f JOIN Class c ON c.classID = f.classID"
                        + " LEFT JOIN Subclass s ON s.subclassID = f.subclassID")) {
            while (found.next()) {
                seed.add(new SeedFeature(found.getString(1), found.getString(2), found.getInt(3), found.getString(4),
                        found.getString(5)));
            }
        }
    }

    @Test
    void everyFeatureOfTheSeedHasARowAndEveryRowAFeature() {
        assertThat(seed).hasSize(232);
        assertThat(rows).extracting(FeatureFidelity::slug).containsOnly(seed.stream()
                .map(SeedFeature::slug)
                .toArray(String[]::new));
        for (SeedFeature feature : seed) {
            List<FeatureFidelity> of = rows.stream().filter(row -> row.slug().equals(feature.slug())).toList();
            assertThat(of).as(feature.slug()).isNotEmpty().allSatisfy(row -> {
                assertThat(row.classSlug()).isEqualTo(feature.classSlug());
                assertThat(row.subclass()).isEqualTo(feature.subclass());
                assertThat(row.level()).isEqualTo(feature.level());
                assertThat(row.from()).isGreaterThanOrEqualTo(feature.level());
                assertThat(row.name()).isIn(feature.name(), ABOVE_LEVEL_3);
            });
            assertThat(of).as(feature.slug()).filteredOn(row -> row.from() == feature.level()).singleElement()
                    .extracting(FeatureFidelity::name)
                    .isEqualTo(feature.name());
        }
    }

    @Test
    void aRowWithAGapSaysWhatIsMissingAndARowWithoutOneSaysNothing() {
        assertThat(rows).isNotEmpty();
        for (FeatureFidelity row : rows) {
            String which = row.slug() + " from " + row.from();
            if (hasGap(row.grade())) {
                assertThat(row.gap()).as(which).isNotNull();
                assertThat(row.bias()).as(which).isNotNull();
                assertThat(row.text()).as(which).isNotEmpty().hasSizeLessThanOrEqualTo(LONGEST_TEXT).endsWith(".")
                        // the page calls a hero "they"
                        .doesNotContainPattern("\\b(?:he|him|his|she|her|its|He|His|She|Her|Its)\\b");
            } else {
                assertThat(row.gap()).as(which).isNull();
                assertThat(row.bias()).as(which).isNull();
                assertThat(row.text()).as(which).isNull();
            }
        }
    }

    @Test
    void whatIsPlayedOfARowHasAWeightAndAWayToShowIt() {
        assertThat(rows).isNotEmpty();
        for (FeatureFidelity row : rows) {
            String which = row.slug() + " from " + row.from();
            if (row.grade().isPlayed()) {
                assertThat(row.plays()).as(which).isNotNull();
                assertThat(row.shown()).as(which).isNotNull();
            } else {
                assertThat(row.plays()).as(which).isNull();
                assertThat(row.shown()).as(which).isNull();
            }
        }
    }

    @Test
    void aRowSaidByAnotherNamesAFeatureOfItsClass() {
        List<FeatureFidelity> said = rows.stream().filter(row -> row.with() != null).toList();
        assertThat(said).isNotEmpty();
        for (FeatureFidelity row : said) {
            assertThat(rows.stream()
                    .filter(other -> other.classSlug().equals(row.classSlug()) && !other.slug().equals(row.slug()))
                    .map(FeatureFidelity::slug)
                    .collect(Collectors.toSet()))
                    .as(row.slug())
                    .contains(row.with());
        }
    }

    @Test
    void theReaderNamesTheLineItCannotRead() {
        String good = "fighter\t\tfighter-second-wind\tSecond Wind\t1\t1\tnot-played\t\tmain\tweak\t\t\t\tText.\t\t";
        assertThat(FeatureFidelityFile.parse(List.of(FeatureFidelityFile.HEADER, good))).singleElement()
                .satisfies(row -> {
                    assertThat(row.subclass()).isNull();
                    assertThat(row.grade()).isEqualTo(SpellGrade.NOT_PLAYED);
                    assertThat(row.gap()).isEqualTo(FeatureFidelity.Weight.MAIN);
                });

        assertRefused(good + "\textra", "line 2");
        assertRefused(good.replace("not-played", "half"), "line 2");
        assertRefused(good.replace("main", "big"), "line 2");
        assertRefused(good.replace("weak", "strong"), "line 2");
        assertRefused(good.replace("\t1\t1\t", "\tone\t1\t"), "line 2");
        assertRefused(good.replace("Second Wind", ""), "line 2");
        List<String> twice = List.of(FeatureFidelityFile.HEADER, good, good);
        assertThatThrownBy(() -> FeatureFidelityFile.parse(twice)).hasMessageContaining("line 3");
        List<String> noHeader = List.of(good);
        assertThatThrownBy(() -> FeatureFidelityFile.parse(noHeader)).hasMessageContaining("header");
    }

    private static void assertRefused(String line, String where) {
        List<String> lines = List.of(FeatureFidelityFile.HEADER, line);
        assertThatThrownBy(() -> FeatureFidelityFile.parse(lines))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining(where);
    }

    private static boolean hasGap(SpellGrade grade) {
        return grade == SpellGrade.PARTIAL || grade == SpellGrade.NOT_PLAYED;
    }
}
