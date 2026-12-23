package org.omnomnom.dnd.sim.testsupport;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

/** The comparison every golden test rests on, and the text of a golden file. */
class GoldenFileTest {

    private static JsonNode json(String text) {
        return TestJson.MAPPER.readTree(text);
    }

    private static String difference(String recorded, String actual) {
        return GoldenFile.firstDifference(json(recorded), json(actual)).orElse(null);
    }

    @Test
    void equalDocumentsDoNotDiffer() {
        String doc = "{\"a\":[1,2.5,\"x\",true,null,{\"b\":[]}],\"c\":{\"d\":-0.125}}";
        assertThat(difference(doc, doc)).isNull();
        // A whole number is the same number however it is written.
        assertThat(difference("{\"runs\":3}", "{\"runs\":3.0}")).isNull();
    }

    @Test
    void aNumberThatDiffersInItsLastPlaceDiffers() {
        assertThat(difference("{\"lo\":0.18119182312398308}", "{\"lo\":0.18119182312398311}"))
                .isEqualTo("at lo: recorded 0.18119182312398308, now 0.1811918231239831");
        assertThat(difference("[1,2,3]", "[1,2,4]")).isEqualTo("at [2]: recorded 3, now 4");
    }

    @Test
    void textBooleansAndNullsMustBeEqual() {
        assertThat(difference("{\"winner\":\"party\"}", "{\"winner\":\"enemy\"}")).isEqualTo("at winner: recorded \"party\", now \"enemy\"");
        assertThat(difference("{\"hit\":true}", "{\"hit\":false}")).isEqualTo("at hit: recorded true, now false");
        assertThat(difference("{\"winner\":null}", "{\"winner\":\"party\"}")).isEqualTo("at winner: recorded null, now \"party\"");
        assertThat(difference("{\"crowding\":\"inf\"}", "{\"crowding\":1.5}")).isEqualTo("at crowding: recorded \"inf\", now 1.5");
    }

    @Test
    void aMissingOrAnExtraMemberDiffers() {
        assertThat(difference("{\"a\":1,\"b\":2}", "{\"a\":1}")).isEqualTo("at b: recorded 2, now absent");
        assertThat(difference("{\"a\":1}", "{\"a\":1,\"b\":2}")).isEqualTo("at b: not recorded, now 2");
    }

    @Test
    void theFirstDifferenceIsNamedByItsPath() {
        assertThat(difference("{\"runs\":[{\"front\":[{\"rank\":0},{\"rank\":1}]}]}", "{\"runs\":[{\"front\":[{\"rank\":0},{\"rank\":2}]}]}"))
                .isEqualTo("at runs[0].front[1].rank: recorded 1, now 2");
    }

    @Test
    void aLongerOrAShorterListDiffers() {
        assertThat(difference("{\"events\":[1,2]}", "{\"events\":[1,2,3]}")).isEqualTo("at events: recorded 2 elements, now 3");
        assertThat(difference("{\"events\":[1,2]}", "{\"events\":[1]}")).isEqualTo("at events: recorded 2 elements, now 1");
        // An element that differs is reported before the lengths.
        assertThat(difference("[1,2]", "[9]")).isEqualTo("at [0]: recorded 1, now 9");
    }

    @Test
    void aFailureSaysWhatDiffersWhichFileAndHowToRecord() {
        JsonNode recorded = json("{\"rounds\":4}");
        JsonNode actual = json("{\"rounds\":5}");
        assertThatThrownBy(() -> GoldenFile.assertMatches("sweep.json", "sweep-042", recorded, actual))
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("sweep-042 differs at rounds: recorded 4, now 5")
                .hasMessageContaining("the golden file sweep.json")
                .hasMessageContaining("./gradlew recordGoldenFiles")
                .hasMessageContaining("behaviour change that must be explained in the pull request");
        GoldenFile.assertMatches("sweep.json", "sweep-042", recorded, recorded);
    }

    @Test
    void aValueTakesOneLineIfItFitsAndOneLineAMemberIfNot() {
        assertThat(GoldenFile.render(json("{\"a\":[1,2],\"b\":{\"c\":true}}"))).isEqualTo("{\"a\":[1,2],\"b\":{\"c\":true}}");
        String longText = "x".repeat(170);
        JsonNode wide = json("{\"events\":[{\"kind\":\"round\",\"round\":1},{\"note\":\"" + longText + "\"}],\"rounds\":1}");
        assertThat(GoldenFile.render(wide)).isEqualTo(String.join("\n",
                "{",
                " \"events\": [",
                "  {\"kind\":\"round\",\"round\":1},",
                "  {",
                "   \"note\": \"" + longText + "\"",
                "  }",
                " ],",
                " \"rounds\": 1",
                "}"));
        assertThat(json(GoldenFile.render(wide))).isEqualTo(wide);
    }

    @Test
    void aWrittenFileCarriesANoteThatIsNotPartOfWhatIsCompared(@TempDir Path directory) throws Exception {
        ObjectNode document = (ObjectNode) json("{\"sweep\":[{\"name\":\"sweep-000\",\"rounds\":1}]}");
        GoldenFile.write(directory, "sweep.json", document);
        String text = Files.readString(directory.resolve("sweep.json"));
        assertThat(text).startsWith("{\n \"about\": \"Recorded from this engine by ./gradlew recordGoldenFiles. Do not edit.").endsWith("}\n");
        // The committed files are read without the note.
        assertThat(GoldenFile.load("sweep.json").has("about")).isFalse();
        assertThat(json(text).get("sweep")).isEqualTo(document.get("sweep"));
        assertThat(document.has("about")).isFalse();
    }

    @Test
    void aGoldenFileThatIsNotThereFailsWithTheWayToRecordIt() {
        assertThatThrownBy(() -> GoldenFile.load("no-such-file.json"))
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("there is no golden file no-such-file.json")
                .hasMessageContaining("./gradlew recordGoldenFiles");
    }
}
