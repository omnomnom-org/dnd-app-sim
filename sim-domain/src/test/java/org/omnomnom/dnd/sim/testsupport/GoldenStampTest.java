package org.omnomnom.dnd.sim.testsupport;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.zip.GZIPInputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.omnomnom.dnd.sim.domain.core.RulesVersion;
import org.omnomnom.dnd.sim.domain.scenario.LibraryVersion;
import org.omnomnom.dnd.sim.testsupport.GoldenStamp.Content;
import org.omnomnom.dnd.sim.testsupport.GoldenStamp.Stamp;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

/** The stamp of the golden files and the guard that makes raising a version a duty of the recorder. */
class GoldenStampTest {

    private static final String FILE = "encounters.json";
    private static final String EVAL = "eval.json";
    private static final String SWEEP = "sweep.json";
    private static final String LIBRARIES = "libraries.json";
    private static final Optional<Stamp> RECORDED = Optional.of(new Stamp(4, 7, "abc"));

    @Test
    void everyGoldenFileIsStampedWithTheRunningVersionsAndItsInput() {
        // Raising a version, or changing an input file, without recording again fails here.
        assertThat(GoldenStamp.INPUTS).hasSize(5);
        GoldenStamp.INPUTS.forEach((file, input) -> assertThat(Stamp.of(GoldenFile.load(file)))
                .as("the stamp of %s; %s", file, GoldenFile.HOW_TO_RECORD)
                .contains(new Stamp(RulesVersion.CURRENT, LibraryVersion.CURRENT, Stamp.now(input).input())));
    }

    /** The guard goes by what an input holds: white space, a newline at the end or the order of members change nothing. */
    @Test
    void theDigestOfAnInputIsOfWhatItParsesToNotOfItsBytes() {
        String compact = "{\"a\":1,\"b\":[1,2],\"c\":{\"x\":\"y z\",\"w\":null}}";
        assertThat(GoldenStamp.digestOf(compact)).matches("[0-9a-f]{64}")
                .isEqualTo(GoldenStamp.digestOf("{ \"a\" : 1,\n  \"b\" : [ 1, 2 ],\n  \"c\" : { \"x\" : \"y z\", \"w\" : null }\n}\n\n"))
                .isEqualTo(GoldenStamp.digestOf("{\"c\":{\"w\":null,\"x\":\"y z\"},\"b\":[1,2],\"a\":1}"));
        assertThat(List.of(
                "{\"a\":2,\"b\":[1,2],\"c\":{\"x\":\"y z\",\"w\":null}}", // another value
                "{\"a\":\"1\",\"b\":[1,2],\"c\":{\"x\":\"y z\",\"w\":null}}", // a text where a number was
                "{\"a\":1,\"b\":[2,1],\"c\":{\"x\":\"y z\",\"w\":null}}", // the elements of an array in another order
                "{\"a\":1,\"b\":[1,2],\"c\":{\"x\":\"yz\",\"w\":null}}", // white space inside a text
                "{\"a\":1,\"b\":[1,2],\"c\":{\"x\":\"y z\"}}", // a member less
                "{\"a\":1,\"b\":[[1,2]],\"c\":{\"x\":\"y z\",\"w\":null}}")) // nested otherwise
                .hasSize(6)
                .allSatisfy(other -> assertThat(GoldenStamp.digestOf(other)).as(other).isNotEqualTo(GoldenStamp.digestOf(compact)));
        assertThat(Stamp.now(null).input()).isNull();
    }

    private static String text(String resource) throws IOException {
        try (InputStream raw = GoldenStampTest.class.getResourceAsStream(resource);
                InputStream in = resource.endsWith(".gz") ? new GZIPInputStream(raw) : raw) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    /** One newline at the end of an input used to let a changed evaluation be recorded with no version raised. */
    @Test
    void aNewlineAddedToAnInputFileLeavesItsDigestAsItIs() throws IOException {
        String input = text("/reference/eval-input.json");
        String stamped = Stamp.now("/reference/eval-input.json").input();
        assertThat(GoldenStamp.digestOf(input)).isEqualTo(stamped);
        assertThat(GoldenStamp.digestOf(input + "\n")).isEqualTo(stamped);
        assertThat(GoldenStamp.digestOf("\n  " + input.replace("\n", "\r\n") + " ")).isEqualTo(stamped);
        // A changed value is another input.
        String otherRuns = input.replaceFirst("\"partyRuns\"\\s*:\\s*2", "\"partyRuns\": 3");
        assertThat(otherRuns).isNotEqualTo(input);
        assertThat(GoldenStamp.digestOf(otherRuns)).isNotEqualTo(stamped);
        // A gzipped input is digested unpacked, by what it holds too.
        assertThat(Stamp.now("/reference/sweep.json.gz").input()).isEqualTo(GoldenStamp.digestOf(text("/reference/sweep.json.gz")))
                .isNotEqualTo(Stamp.now("/reference/build-sweep.json.gz").input());
    }

    @Test
    void aChangedOutcomeOfTheSameInputUnderTheSameVersionsIsRefused() {
        assertThat(GoldenStamp.refusal(FILE, Content.OUTCOMES, RECORDED, true, new Stamp(4, 7, "abc")))
                .hasValueSatisfying(reason -> assertThat(reason).contains(FILE).contains("RulesVersion.CURRENT above 4"));
        // A lower rules version explains nothing either.
        assertThat(GoldenStamp.refusal(FILE, Content.OUTCOMES, RECORDED, true, new Stamp(3, 7, "abc"))).isPresent();
    }

    @Test
    void aChangedOutcomeIsRecordedWhenSomethingExplainsIt() {
        assertThat(GoldenStamp.refusal(FILE, Content.OUTCOMES, RECORDED, true, new Stamp(5, 7, "abc"))).as("the rules were raised").isEmpty();
        assertThat(GoldenStamp.refusal(FILE, Content.OUTCOMES, RECORDED, true, new Stamp(4, 7, "abd"))).as("the input changed").isEmpty();
        assertThat(GoldenStamp.refusal(FILE, Content.OUTCOMES, RECORDED, true, new Stamp(4, 8, "abc"))).as("the libraries changed").isEmpty();
    }

    /** A missing stamp is not a pass: nothing says what the file was recorded under, so a change is not explained. */
    @Test
    void aFileWhoseStampIsMissingIsRefusedWhenItsContentChanged() {
        assertThat(GoldenStamp.refusal(FILE, Content.OUTCOMES, Optional.empty(), true, new Stamp(4, 7, "abc")))
                .hasValueSatisfying(reason -> assertThat(reason).contains(FILE).contains("has no stamp")
                        .as("it says how a first recording is made").contains("no file of its name exists").contains("delete it"));
        // No version that is running explains it either, and the libraries are held the same way.
        assertThat(GoldenStamp.refusal(FILE, Content.OUTCOMES, Optional.empty(), true, new Stamp(99, 99, "other"))).isPresent();
        assertThat(GoldenStamp.refusal(LIBRARIES, Content.LIBRARIES, Optional.empty(), true, new Stamp(4, 8, null)))
                .hasValueSatisfying(reason -> assertThat(reason).contains(LIBRARIES).contains("has no stamp"));
        // With the content as it was, writing the file only puts the stamp back.
        assertThat(GoldenStamp.refusal(FILE, Content.OUTCOMES, Optional.empty(), false, new Stamp(4, 7, "abc"))).isEmpty();
    }

    @Test
    void anUnchangedContentIsAlwaysRecorded() {
        assertThat(GoldenStamp.refusal(FILE, Content.OUTCOMES, RECORDED, false, new Stamp(4, 7, "abc"))).isEmpty();
        assertThat(GoldenStamp.refusal(FILE, Content.LIBRARIES, RECORDED, false, new Stamp(4, 7, null))).isEmpty();
    }

    @Test
    void changedLibrariesNeedAHigherLibraryVersion() {
        Optional<Stamp> recorded = Optional.of(new Stamp(4, 7, null));
        assertThat(GoldenStamp.refusal(LIBRARIES, Content.LIBRARIES, recorded, true, new Stamp(4, 7, null)))
                .hasValueSatisfying(reason -> assertThat(reason).contains(LIBRARIES).contains("LibraryVersion.CURRENT above 7"));
        // A higher rules version does not stand in for it.
        assertThat(GoldenStamp.refusal(LIBRARIES, Content.LIBRARIES, recorded, true, new Stamp(5, 7, null))).isPresent();
        assertThat(GoldenStamp.refusal(LIBRARIES, Content.LIBRARIES, recorded, true, new Stamp(4, 8, null))).isEmpty();
    }

    @Test
    void theRecorderWritesTheStampFirstAndRefusesAChangeNothingExplains(@TempDir Path directory) throws Exception {
        ObjectNode document = TestJson.MAPPER.createObjectNode();
        document.putArray("fights").add(1).add(2);
        GoldenStamp.write(directory, FILE, document, Content.OUTCOMES);
        String written = Files.readString(directory.resolve(FILE));
        ObjectNode file = (ObjectNode) TestJson.MAPPER.readTree(written);
        assertThat(file.propertyNames()).containsExactly("about", GoldenStamp.MEMBER, "fights");
        assertThat(Stamp.of(file)).contains(Stamp.now(GoldenStamp.INPUTS.get(FILE)));

        // The same document again gives the same bytes.
        GoldenStamp.write(directory, FILE, document, Content.OUTCOMES);
        assertThat(Files.readString(directory.resolve(FILE))).isEqualTo(written);

        // Another outcome, a member more or a member less, under the same input and versions: refused, file untouched.
        ObjectNode changed = document.deepCopy();
        changed.putArray("fights").add(1).add(3);
        assertThatThrownBy(() -> GoldenStamp.write(directory, FILE, changed, Content.OUTCOMES))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("RulesVersion.CURRENT");
        ObjectNode more = document.deepCopy();
        more.put("extra", true);
        assertThatThrownBy(() -> GoldenStamp.write(directory, FILE, more, Content.OUTCOMES)).isInstanceOf(IllegalStateException.class);
        ObjectNode less = TestJson.MAPPER.createObjectNode();
        assertThatThrownBy(() -> GoldenStamp.write(directory, FILE, less, Content.OUTCOMES)).isInstanceOf(IllegalStateException.class);
        assertThat(Files.readString(directory.resolve(FILE))).isEqualTo(written);
    }

    private static ObjectNode document(String member, int value) {
        ObjectNode document = TestJson.MAPPER.createObjectNode();
        document.put(member, value);
        return document;
    }

    /** The reviewer's case: delete the stamp of a golden file by hand, change an outcome, record. */
    @Test
    void aStampDeletedByHandDoesNotOpenTheGuard(@TempDir Path directory) throws Exception {
        GoldenStamp.write(directory, FILE, document("fights", 1), Content.OUTCOMES);
        String stamped = Files.readString(directory.resolve(FILE));
        GoldenFile.write(directory, FILE, document("fights", 1));
        String withoutStamp = Files.readString(directory.resolve(FILE));
        assertThat(withoutStamp).isNotEmpty().isNotEqualTo(stamped).doesNotContain(GoldenStamp.MEMBER);

        ObjectNode anotherOutcome = document("fights", 2);
        assertThatThrownBy(() -> GoldenStamp.write(directory, FILE, anotherOutcome, Content.OUTCOMES))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("has no stamp").hasMessageContaining("Nothing was written");
        assertThat(Files.readString(directory.resolve(FILE))).isEqualTo(withoutStamp);

        // The outcome the file holds gets its stamp back; and a file that is not there is recorded for the first time.
        GoldenStamp.write(directory, FILE, document("fights", 1), Content.OUTCOMES);
        assertThat(Files.readString(directory.resolve(FILE))).isEqualTo(stamped);
        Files.delete(directory.resolve(FILE));
        GoldenStamp.write(directory, FILE, anotherOutcome, Content.OUTCOMES);
        assertThat(Stamp.of(TestJson.MAPPER.readTree(Files.readString(directory.resolve(FILE))))).contains(Stamp.now(GoldenStamp.INPUTS.get(FILE)));
    }

    private static ObjectNode rosterOf(String kind, String fidelity) {
        ObjectNode document = document("scenario", 1);
        document.putArray("roster").addObject().put("slug", "wyvern").put("kind", kind).put("fidelity", fidelity);
        return document;
    }

    /**
     * A monster of the roster that the engine plays more fully than before stands in the same scenarios as before: the
     * libraries are the same, and it is the rules that changed.
     */
    @Test
    void aMonsterGradedOtherwiseIsAChangeToTheRulesAndNotToTheLibraries(@TempDir Path directory) throws Exception {
        GoldenStamp.writeAll(directory, List.of(new GoldenStamp.Entry(LIBRARIES, rosterOf("melee", "partial"), Content.LIBRARIES)), 4, 2);
        List<GoldenStamp.Entry> gradedFull = List.of(new GoldenStamp.Entry(LIBRARIES, rosterOf("melee", "full"), Content.LIBRARIES));
        assertThatThrownBy(() -> GoldenStamp.writeAll(directory, gradedFull, 4, 2))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("Raise RulesVersion.CURRENT above 4")
                .hasMessageNotContaining("LibraryVersion");
        // Anything else about the monster is the libraries' own, however the rules moved.
        List<GoldenStamp.Entry> ofAnotherKind = List.of(new GoldenStamp.Entry(LIBRARIES, rosterOf("ranged", "full"), Content.LIBRARIES));
        assertThatThrownBy(() -> GoldenStamp.writeAll(directory, ofAnotherKind, 5, 2))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("Raise LibraryVersion.CURRENT above 2");

        GoldenStamp.writeAll(directory, gradedFull, 5, 2);
        JsonNode recorded = TestJson.MAPPER.readTree(Files.readString(directory.resolve(LIBRARIES)));
        assertThat(Stamp.of(recorded)).contains(new Stamp(5, 2, null));
        assertThat(recorded.get("roster").get(0).get("fidelity").asString()).isEqualTo("full");
    }

    private static List<GoldenStamp.Entry> libraryAndEvaluation(int scenario, int winRate) {
        // The order a careless recorder would use: the outcome before the libraries it was played on.
        return List.of(new GoldenStamp.Entry(EVAL, document("winRate", winRate), Content.OUTCOMES),
                new GoldenStamp.Entry(LIBRARIES, document("scenario", scenario), Content.LIBRARIES));
    }

    /**
     * The reviewer's case: change the libraries alone and record. The evaluation changes with them; the recorder must
     * not answer that the rules changed, nor write the outcome files and refuse the libraries afterwards.
     */
    @Test
    void changedLibrariesAreRefusedBeforeAnyOutcomeAndNameTheLibraryVersion(@TempDir Path directory) throws Exception {
        GoldenStamp.writeAll(directory, libraryAndEvaluation(1, 50), 1, 1);
        String libraries = Files.readString(directory.resolve(LIBRARIES));
        String evaluation = Files.readString(directory.resolve(EVAL));

        List<GoldenStamp.Entry> otherLibraries = libraryAndEvaluation(2, 60);
        assertThatThrownBy(() -> GoldenStamp.writeAll(directory, otherLibraries, 1, 1))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining(LIBRARIES + ": the scenario libraries changed. Raise LibraryVersion.CURRENT above 1")
                .hasMessageNotContaining("RulesVersion").hasMessageNotContaining(EVAL);
        // Raising the rules version, which the wrong message asked for, records nothing either.
        assertThatThrownBy(() -> GoldenStamp.writeAll(directory, otherLibraries, 2, 1))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("LibraryVersion.CURRENT above 1")
                .hasMessageNotContaining("RulesVersion");
        assertThat(Files.readString(directory.resolve(LIBRARIES))).isEqualTo(libraries);
        assertThat(Files.readString(directory.resolve(EVAL))).isEqualTo(evaluation);

        // With the library version raised both are written, the outcome under the rules version it had.
        GoldenStamp.writeAll(directory, otherLibraries, 1, 2);
        assertThat(Stamp.of(TestJson.MAPPER.readTree(Files.readString(directory.resolve(LIBRARIES))))).contains(new Stamp(1, 2, null));
        assertThat(Stamp.of(TestJson.MAPPER.readTree(Files.readString(directory.resolve(EVAL)))))
                .contains(new Stamp(1, 2, Stamp.now(GoldenStamp.INPUTS.get(EVAL)).input()));
        // The same libraries and another evaluation: now it is the rules that changed.
        List<GoldenStamp.Entry> anotherEvaluation = libraryAndEvaluation(2, 70);
        assertThatThrownBy(() -> GoldenStamp.writeAll(directory, anotherEvaluation, 1, 2))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining(EVAL).hasMessageContaining("RulesVersion.CURRENT above 1")
                .hasMessageNotContaining("LibraryVersion");
    }

    /** A refusal of one file leaves every file as it was, also those listed before it that might have been written. */
    @Test
    void theRecorderWritesEveryFileOrNone(@TempDir Path directory) throws Exception {
        // A sweep recorded from another input, so that a changed sweep is explained and would be written on its own.
        ObjectNode sweepOfAnotherInput = TestJson.MAPPER.createObjectNode();
        sweepOfAnotherInput.set(GoldenStamp.MEMBER, new Stamp(1, 1, "another input").json());
        sweepOfAnotherInput.put("fights", 1);
        GoldenFile.write(directory, SWEEP, sweepOfAnotherInput);
        GoldenStamp.writeAll(directory, List.of(new GoldenStamp.Entry(EVAL, document("winRate", 50), Content.OUTCOMES),
                new GoldenStamp.Entry(FILE, document("fights", 1), Content.OUTCOMES)), 1, 1);
        String sweep = Files.readString(directory.resolve(SWEEP));
        String evaluation = Files.readString(directory.resolve(EVAL));

        List<GoldenStamp.Entry> changed = List.of(new GoldenStamp.Entry(SWEEP, document("fights", 2), Content.OUTCOMES),
                new GoldenStamp.Entry(EVAL, document("winRate", 60), Content.OUTCOMES),
                new GoldenStamp.Entry(FILE, document("fights", 3), Content.OUTCOMES));
        assertThatThrownBy(() -> GoldenStamp.writeAll(directory, changed, 1, 1))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining(EVAL + ": the same input").hasMessageContaining(FILE + ": the same input")
                .hasMessageNotContaining(SWEEP).hasMessageContaining("Nothing was written");
        assertThat(Files.readString(directory.resolve(SWEEP))).isEqualTo(sweep);
        assertThat(Files.readString(directory.resolve(EVAL))).isEqualTo(evaluation);

        GoldenStamp.writeAll(directory, changed, 2, 1);
        assertThat(Files.readString(directory.resolve(SWEEP))).isNotEqualTo(sweep).contains("\"fights\": 2");
        assertThat(Stamp.of(TestJson.MAPPER.readTree(Files.readString(directory.resolve(EVAL)))))
                .contains(new Stamp(2, 1, Stamp.now(GoldenStamp.INPUTS.get(EVAL)).input()));
    }
}
