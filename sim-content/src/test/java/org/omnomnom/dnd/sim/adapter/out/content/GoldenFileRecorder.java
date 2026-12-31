package org.omnomnom.dnd.sim.adapter.out.content;

import java.io.IOException;
import java.nio.file.Path;
import org.omnomnom.dnd.sim.testsupport.GoldenFile;

/**
 * Records this module's golden files: compiles every monster of the bundled seeds, reads the seed tables through the
 * content source, and writes both to {@code src/test/resources/golden}, for the golden tests to compare with from
 * then on. The same code on the same seeds always writes the same bytes.
 *
 * <pre>
 * ./gradlew :sim-content:recordGoldenFiles
 * </pre>
 *
 * <p>Record again only when the compiled monsters or the seed are meant to change, and commit the result with the
 * change: a re-recorded golden file is a behaviour change that must be explained in the pull request.
 */
public final class GoldenFileRecorder {

    private GoldenFileRecorder() {}

    public static void main(String[] args) throws IOException {
        if (args.length != 1) {
            throw new IllegalArgumentException("usage: GoldenFileRecorder <directory of the golden files>");
        }
        try (SqliteContentSource source = SqliteContentSource.open()) {
            Path directory = Path.of(args[0]);
            GoldenFile.write(directory, MonsterGoldens.FILE, MonsterGoldens.document(MonsterGoldens.templates(source)));
            GoldenFile.write(directory, ContentGoldens.FILE, ContentGoldens.document(source));
        }
    }
}
