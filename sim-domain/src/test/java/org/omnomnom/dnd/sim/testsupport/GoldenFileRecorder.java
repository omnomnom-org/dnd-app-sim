package org.omnomnom.dnd.sim.testsupport;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import org.omnomnom.dnd.sim.adapter.out.content.SqliteContentSource;
import org.omnomnom.dnd.sim.domain.combat.FightGoldens;
import org.omnomnom.dnd.sim.domain.content.build.SheetGoldens;
import org.omnomnom.dnd.sim.domain.opt.OptimizerGoldens;
import org.omnomnom.dnd.sim.domain.opt.evaluation.EvaluatorGoldens;
import org.omnomnom.dnd.sim.domain.opt.genome.StandardBuildGoldens;
import org.omnomnom.dnd.sim.domain.scenario.LibraryGoldens;

/**
 * Records this module's golden files: runs the engine on the inputs in {@code src/test/resources/reference} and writes
 * what it produces to {@code src/test/resources/golden}, for the golden tests to compare with from then on. The
 * documents are built by the code the tests use, and the same engine always writes the same bytes. It also writes
 * {@code docs/api/standard-builds.json}, the standard characters ({@link StandardBuildGoldens}); the web page keeps a
 * copy of that file and takes it again with its {@code scripts/sync-standard-builds.sh}.
 *
 * <pre>
 * ./gradlew :sim-domain:recordGoldenFiles
 * ./gradlew :sim-domain:recordGoldenFiles --args='--fight sweep-042'
 * </pre>
 *
 * <p>Record again only when the engine is meant to behave differently, and commit the result with the change: a
 * re-recorded golden file is a behaviour change that must be explained in the pull request. Every file is written under
 * a stamp of the rules version, the library version and its input ({@link GoldenStamp}). The recorder writes all the
 * files or none: it refuses changed libraries under an unchanged library version, and an outcome that changed while
 * its input and both versions did not, and names the constant to raise. With {@code --fight} and
 * the names of fights nothing is recorded: the full log of each fight is written to {@code build/golden/<name>.json},
 * which is how to see what a fight was on one commit and is on another when its hash has changed.
 */
public final class GoldenFileRecorder {

    private static final String FIGHT_OPTION = "--fight";

    private GoldenFileRecorder() {}

    public static void main(String[] args) throws IOException {
        if (args.length < 2) {
            throw new IllegalArgumentException(
                    "usage: <directory of the golden files> <docs/api> | " + FIGHT_OPTION + " <name>...");
        }
        try (SqliteContentSource source = SqliteContentSource.open()) {
            if (args[0].equals(FIGHT_OPTION)) {
                writeLogs(Arrays.asList(args).subList(1, args.length), source);
            } else {
                recordInto(Path.of(args[0]), source);
                // After the golden files: where one of them is refused, nothing is written.
                GoldenFile.write(Path.of(args[1]), StandardBuildGoldens.FILE, StandardBuildGoldens.document(source));
            }
        }
    }

    /** The libraries first: what the evaluators and the optimizer make depends on them, and so does what is refused. */
    private static void recordInto(Path directory, SqliteContentSource source) throws IOException {
        GoldenStamp.writeAll(directory, List.of(
                new GoldenStamp.Entry(LibraryGoldens.FILE, LibraryGoldens.document(source), GoldenStamp.Content.LIBRARIES),
                new GoldenStamp.Entry(SheetGoldens.FILE, SheetGoldens.document(source), GoldenStamp.Content.OUTCOMES),
                new GoldenStamp.Entry(FightGoldens.ENCOUNTERS, FightGoldens.encounters(), GoldenStamp.Content.OUTCOMES),
                new GoldenStamp.Entry(FightGoldens.SWEEP, FightGoldens.sweep(), GoldenStamp.Content.OUTCOMES),
                new GoldenStamp.Entry(FightGoldens.BUILD_SWEEP, FightGoldens.buildSweep(source), GoldenStamp.Content.OUTCOMES),
                new GoldenStamp.Entry(EvaluatorGoldens.FILE, new EvaluatorGoldens(source).document(), GoldenStamp.Content.OUTCOMES),
                new GoldenStamp.Entry(OptimizerGoldens.FILE, new OptimizerGoldens(source).document(), GoldenStamp.Content.OUTCOMES)));
    }

    private static void writeLogs(List<String> fights, SqliteContentSource source) throws IOException {
        for (String name : fights) {
            if (FightGoldens.writeLogOf(name, source).isEmpty()) {
                throw new IllegalArgumentException("no fight is named " + name);
            }
        }
    }
}
