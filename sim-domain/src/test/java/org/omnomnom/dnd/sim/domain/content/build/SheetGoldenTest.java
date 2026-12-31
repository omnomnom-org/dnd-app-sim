package org.omnomnom.dnd.sim.domain.content.build;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.omnomnom.dnd.sim.adapter.out.content.SqliteContentSource;
import org.omnomnom.dnd.sim.testsupport.GoldenFile;
import org.omnomnom.dnd.sim.testsupport.GoldenStamp;
import org.omnomnom.dnd.sim.testsupport.ReferenceBuilds;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

/** Compiling the reference heroes gives, at each of the 20 levels, the sheets that are recorded. */
class SheetGoldenTest {

    private static JsonNode recorded;
    private static ObjectNode now;

    @BeforeAll
    static void compile() {
        recorded = GoldenFile.load(SheetGoldens.FILE);
        try (SqliteContentSource source = SqliteContentSource.open()) {
            now = SheetGoldens.document(source);
        }
    }

    @Test
    void theFileIsStampedWithTheRunningVersionsAndNoInput() {
        assertThat(GoldenStamp.Stamp.of(recorded)).as(GoldenFile.HOW_TO_RECORD).contains(GoldenStamp.Stamp.now(null));
    }

    @Test
    void theSheetsAreTheRecordedOnes() {
        for (String part : now.propertyNames()) {
            GoldenFile.assertMatches(SheetGoldens.FILE, part, recorded.get(part), now.get(part));
        }
        // Nothing recorded that is compiled no longer: the twelve heroes, the spells and the stamp.
        assertThat(recorded.propertyNames()).hasSize(ReferenceBuilds.ALL.size() + 2);
    }
}
