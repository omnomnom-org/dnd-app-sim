package org.omnomnom.dnd.sim.domain.opt.genome;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.omnomnom.dnd.sim.adapter.out.content.SqliteContentSource;
import org.omnomnom.dnd.sim.domain.combat.HeroHabits;
import org.omnomnom.dnd.sim.domain.content.build.ClassKit;
import org.omnomnom.dnd.sim.testsupport.GoldenFile;
import org.omnomnom.dnd.sim.testsupport.TestJson;
import tools.jackson.databind.node.ObjectNode;

/** {@code docs/api/standard-builds.json} says what the code builds, for every class and role. */
class StandardBuildsTest {

    /** Tests run in the module's directory. */
    private static final Path RECORDED = Path.of("..", "docs", "api", StandardBuildGoldens.FILE);

    @Test
    void theRecordedStandardBuildsAreWhatTheCodeBuilds() throws IOException {
        ObjectNode recorded = (ObjectNode) TestJson.MAPPER.readTree(Files.readString(RECORDED));
        recorded.remove("about");
        try (SqliteContentSource source = SqliteContentSource.open()) {
            GoldenFile.assertMatches(StandardBuildGoldens.FILE, "the standard builds", recorded,
                    StandardBuildGoldens.document(source));
        }
    }

    /** What the file will hold once the longer spell lists are the standard ones. */
    @Test
    void anArcanumStandsApartFromTheSpellsAndThePowerWordsAreNoDiscoveries() {
        try (SqliteContentSource source = SqliteContentSource.open()) {
            ObjectNode warlock = casts(source, "warlock", HeroHabits.RULES_26);
            ObjectNode bard = casts(source, "bard", HeroHabits.RULES_26);

            assertThat(warlock.get("mysticArcanum").toString())
                    .isEqualTo("[\"circle-of-death\",\"finger-of-death\",\"befuddlement\",\"weird\"]");
            assertThat(warlock.get("spells").toString()).contains("hex").doesNotContain("finger-of-death");
            assertThat(bard.get("discoveries").toString()).isEqualTo("[\"bless\",\"haste\"]");
            assertThat(bard.get("spells").toString()).contains("power-word-heal", "power-word-kill");
            assertThat(casts(source, "warlock", HeroHabits.RULES_25).has("mysticArcanum")).isFalse();
        }
    }

    private static ObjectNode casts(SqliteContentSource source, String classSlug, HeroHabits habits) {
        ObjectNode node = TestJson.MAPPER.createObjectNode();
        StandardBuildGoldens.casting(node, ClassKit.load(source, classSlug, 20, habits));
        return (ObjectNode) node.get("casts");
    }
}
