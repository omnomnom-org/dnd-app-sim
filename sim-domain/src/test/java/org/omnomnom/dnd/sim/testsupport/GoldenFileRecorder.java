package org.omnomnom.dnd.sim.testsupport;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import org.omnomnom.dnd.sim.adapter.out.content.SqliteContentSource;
import org.omnomnom.dnd.sim.domain.combat.FightGoldens;
import org.omnomnom.dnd.sim.domain.opt.OptimizerGoldens;
import org.omnomnom.dnd.sim.domain.opt.evaluation.EvaluatorGoldens;
import org.omnomnom.dnd.sim.domain.scenario.LibraryGoldens;

/**
 * Records this module's golden files: runs the engine on the inputs in {@code src/test/resources/reference} and writes
 * what it produces to {@code src/test/resources/golden}, for the golden tests to compare with from then on. The
 * documents are built by the code the tests use, and the same engine always writes the same bytes.
 *
 * <pre>
 * ./gradlew :sim-domain:recordGoldenFiles
 * ./gradlew :sim-domain:recordGoldenFiles --args='--fight sweep-042'
 * </pre>
 *
 * <p>Record again only when the engine is meant to behave differently, and commit the result with the change: a
 * re-recorded golden file is a behaviour change that must be explained in the pull request. Every file is written under
 * a stamp of the rules version, the library version and its input ({@link GoldenStamp}), and the recorder refuses to
 * write an outcome that changed while its input and both versions did not: raise {@code RulesVersion.CURRENT} first. With {@code --fight} and
 * the names of fights nothing is recorded: the full log of each fight is written to {@code build/golden/<name>.json},
 * which is how to see what a fight was on one commit and is on another when its hash has changed.
 */
public final class GoldenFileRecorder {

    private static final String FIGHT_OPTION = "--fight";

    private GoldenFileRecorder() {}

    public static void main(String[] args) throws IOException {
        if (args.length == 0 || (args[0].equals(FIGHT_OPTION) && args.length == 1)) {
            throw new IllegalArgumentException("usage: <directory of the golden files> | " + FIGHT_OPTION + " <name>...");
        }
        try (SqliteContentSource source = SqliteContentSource.open()) {
            if (args[0].equals(FIGHT_OPTION)) {
                writeLogs(Arrays.asList(args).subList(1, args.length), source);
            } else {
                recordInto(Path.of(args[0]), source);
            }
        }
    }

    private static void recordInto(Path directory, SqliteContentSource source) throws IOException {
        GoldenStamp.write(directory, FightGoldens.ENCOUNTERS, FightGoldens.encounters(), GoldenStamp.Content.OUTCOMES);
        GoldenStamp.write(directory, FightGoldens.SWEEP, FightGoldens.sweep(), GoldenStamp.Content.OUTCOMES);
        GoldenStamp.write(directory, FightGoldens.BUILD_SWEEP, FightGoldens.buildSweep(source), GoldenStamp.Content.OUTCOMES);
        GoldenStamp.write(directory, EvaluatorGoldens.FILE, new EvaluatorGoldens(source).document(), GoldenStamp.Content.OUTCOMES);
        GoldenStamp.write(directory, OptimizerGoldens.FILE, new OptimizerGoldens(source).document(), GoldenStamp.Content.OUTCOMES);
        GoldenStamp.write(directory, LibraryGoldens.FILE, LibraryGoldens.document(source), GoldenStamp.Content.LIBRARIES);
    }

    private static void writeLogs(List<String> fights, SqliteContentSource source) throws IOException {
        for (String name : fights) {
            if (FightGoldens.writeLogOf(name, source).isEmpty()) {
                throw new IllegalArgumentException("no fight is named " + name);
            }
        }
    }
}
