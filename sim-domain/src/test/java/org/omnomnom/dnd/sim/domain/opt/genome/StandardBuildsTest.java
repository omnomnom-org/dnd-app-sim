package org.omnomnom.dnd.sim.domain.opt.genome;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.omnomnom.dnd.sim.adapter.out.content.SqliteContentSource;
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
}
