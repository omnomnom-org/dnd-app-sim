package org.omnomnom.dnd.sim.testsupport;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.omnomnom.dnd.sim.domain.core.RulesVersion;
import org.omnomnom.dnd.sim.domain.scenario.LibraryVersion;
import org.omnomnom.dnd.sim.testsupport.GoldenStamp.Content;
import org.omnomnom.dnd.sim.testsupport.GoldenStamp.Stamp;
import tools.jackson.databind.node.ObjectNode;

/** The stamp of the golden files and the guard that makes raising a version a duty of the recorder. */
class GoldenStampTest {

    private static final String FILE = "encounters.json";
    private static final Optional<Stamp> RECORDED = Optional.of(new Stamp(4, 7, "abc"));

    @Test
    void everyGoldenFileIsStampedWithTheRunningVersionsAndItsInput() {
        // Raising a version, or changing an input file, without recording again fails here.
        assertThat(GoldenStamp.INPUTS).hasSize(5);
        GoldenStamp.INPUTS.forEach((file, input) -> assertThat(Stamp.of(GoldenFile.load(file)))
                .as("the stamp of %s; %s", file, GoldenFile.HOW_TO_RECORD)
                .contains(new Stamp(RulesVersion.CURRENT, LibraryVersion.CURRENT, Stamp.now(input).input())));
    }

    @Test
    void theDigestOfAnInputIsTheSha256OfItsBytes() {
        assertThat(Stamp.now("/reference/rng.json").input()).matches("[0-9a-f]{64}")
                .isEqualTo(Stamp.now("/reference/rng.json").input())
                .isNotEqualTo(Stamp.now("/reference/scenarios.json").input());
        assertThat(Stamp.now(null).input()).isNull();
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
        assertThat(GoldenStamp.refusal(FILE, Content.OUTCOMES, Optional.empty(), true, new Stamp(4, 7, "abc"))).as("no stamp yet").isEmpty();
    }

    @Test
    void anUnchangedContentIsAlwaysRecorded() {
        assertThat(GoldenStamp.refusal(FILE, Content.OUTCOMES, RECORDED, false, new Stamp(4, 7, "abc"))).isEmpty();
        assertThat(GoldenStamp.refusal(FILE, Content.LIBRARIES, RECORDED, false, new Stamp(4, 7, null))).isEmpty();
    }

    @Test
    void changedLibrariesNeedAHigherLibraryVersion() {
        Optional<Stamp> recorded = Optional.of(new Stamp(4, 7, null));
        assertThat(GoldenStamp.refusal("libraries.json", Content.LIBRARIES, recorded, true, new Stamp(4, 7, null)))
                .hasValueSatisfying(reason -> assertThat(reason).contains("libraries.json").contains("LibraryVersion.CURRENT above 7"));
        // A higher rules version does not stand in for it.
        assertThat(GoldenStamp.refusal("libraries.json", Content.LIBRARIES, recorded, true, new Stamp(5, 7, null))).isPresent();
        assertThat(GoldenStamp.refusal("libraries.json", Content.LIBRARIES, recorded, true, new Stamp(4, 8, null))).isEmpty();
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

    @Test
    void aFileWithoutAStampIsStampedWhateverItHolds(@TempDir Path directory) throws Exception {
        ObjectNode old = TestJson.MAPPER.createObjectNode();
        old.put("fights", 1);
        GoldenFile.write(directory, FILE, old);
        ObjectNode now = TestJson.MAPPER.createObjectNode();
        now.put("fights", 2);
        GoldenStamp.write(directory, FILE, now, Content.OUTCOMES);
        assertThat(Stamp.of(TestJson.MAPPER.readTree(Files.readString(directory.resolve(FILE))))).isPresent();
    }
}
