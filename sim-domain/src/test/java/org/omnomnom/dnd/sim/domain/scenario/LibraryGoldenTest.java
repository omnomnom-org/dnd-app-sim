package org.omnomnom.dnd.sim.domain.scenario;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.omnomnom.dnd.sim.adapter.out.content.SqliteContentSource;
import org.omnomnom.dnd.sim.testsupport.GoldenFile;
import org.omnomnom.dnd.sim.testsupport.GoldenStamp;
import tools.jackson.databind.JsonNode;

/**
 * Compares the scenario libraries with the golden file {@code golden/libraries.json}: the budget table, the roster
 * and every scenario for a lone hero and for parties of one to six at the four checkpoint levels. A scenario that
 * changes fails here, and the recorder writes the changed file only under a higher library version.
 */
class LibraryGoldenTest {

    static SqliteContentSource source;
    static JsonNode recorded;
    static JsonNode now;

    @BeforeAll
    static void open() {
        source = SqliteContentSource.open();
        recorded = GoldenFile.load(LibraryGoldens.FILE);
        now = LibraryGoldens.document(source);
    }

    @AfterAll
    static void close() {
        source.close();
    }

    @Test
    void theLibrariesAreTheRecordedOnes() {
        for (String part : now.propertyNames()) {
            GoldenFile.assertMatches(LibraryGoldens.FILE, part, recorded.get(part), now.get(part));
        }
        // Nothing recorded that the libraries no longer hold.
        assertThat(recorded.propertyNames()).containsExactlyInAnyOrderElementsOf(concat(GoldenStamp.MEMBER, now.propertyNames()));
    }

    private static Set<String> concat(String first, Iterable<String> rest) {
        Set<String> out = new HashSet<>();
        out.add(first);
        rest.forEach(out::add);
        return out;
    }

    @Test
    void theFileIsStampedWithTheLibraryVersionAndNoInput() {
        assertThat(GoldenStamp.Stamp.of(recorded)).as(GoldenFile.HOW_TO_RECORD).contains(GoldenStamp.Stamp.now(null));
    }

    @Test
    void noScenarioSpendsMoreThanItsBudgetAndEveryIdIsItsLevelShapeAndDifficulty() {
        int scenarios = 0;
        for (String kind : new String[] {LibraryGoldens.SOLO, LibraryGoldens.PARTY}) {
            for (var level : now.get(kind).properties()) {
                // A party's libraries are one more level down: by party size.
                Iterable<JsonNode> libraries = kind.equals(LibraryGoldens.SOLO) ? java.util.List.of(level.getValue()) : level.getValue();
                for (JsonNode library : libraries) {
                    Set<String> ids = new HashSet<>();
                    for (JsonNode s : library) {
                        scenarios++;
                        assertThat(s.get("xp").asInt()).as(s.get("id").asString()).isPositive().isLessThanOrEqualTo(s.get("budget").asInt());
                        assertThat(s.get("id").asString())
                                .isEqualTo(kind + "-l" + level.getKey() + "-" + s.get("shape").asString() + "-" + s.get("difficulty").asString());
                        assertThat(ids.add(s.get("id").asString())).as("one id, one scenario").isTrue();
                    }
                }
            }
        }
        // 44 solo scenarios; 24 party scenarios for each of the sizes 2 to 6 and 17 for a party of one.
        assertThat(scenarios).isEqualTo(44 + 5 * 24 + 17);
    }
}
