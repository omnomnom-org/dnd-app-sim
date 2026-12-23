package org.omnomnom.dnd.sim.testsupport;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Optional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Golden files: what this engine produced on fixed inputs when the files were last recorded. They are committed under
 * {@code src/test/resources/golden} of the module whose tests read them. A golden test runs the engine on the same
 * inputs and compares the result with the committed file, so any change in behaviour fails a test. The recorder of
 * each module ({@code ./gradlew recordGoldenFiles}) builds the documents with the code the tests use and writes them.
 *
 * <p>Nothing is compared loosely: text, booleans and whole numbers must be equal, and so must fractions, bit for bit.
 * The engine computes them with operations that give the same result on every machine.
 */
public final class GoldenFile {

    /** What a failing golden test tells the reader to do. */
    public static final String HOW_TO_RECORD =
            "If the engine is meant to behave differently now, record the golden files again with"
                    + " `./gradlew recordGoldenFiles` and commit them. A re-recorded golden file is a behaviour change"
                    + " that must be explained in the pull request.";

    private static final String ABOUT = "about";
    private static final String NOTE =
            "Recorded from this engine by ./gradlew recordGoldenFiles. Do not edit. Record it again only when the engine is"
                    + " meant to behave differently: that is a behaviour change that must be explained in the pull request.";

    /** A value is written on one line when it fits in this many characters, and one member a line when it does not. */
    private static final int LINE_WIDTH = 160;

    private GoldenFile() {}

    /** The committed golden file of this name, without the note at its head. */
    public static JsonNode load(String name) {
        try (InputStream in = GoldenFile.class.getResourceAsStream("/golden/" + name)) {
            if (in == null) {
                throw new AssertionError("there is no golden file " + name + ". " + HOW_TO_RECORD);
            }
            ObjectNode file = (ObjectNode) TestJson.MAPPER.readTree(in);
            file.remove(ABOUT);
            return file;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * Write a document as the golden file of this name, under a note that says what the file is. The same document
     * always gives the same bytes.
     */
    public static void write(Path directory, String name, ObjectNode document) throws IOException {
        ObjectNode file = TestJson.MAPPER.createObjectNode();
        file.put(ABOUT, NOTE);
        file.setAll(document);
        Files.createDirectories(directory);
        Files.writeString(directory.resolve(name), render(file) + "\n");
    }

    /** The text of a golden file: JSON in which a value takes one line if it fits and one line a member if not. */
    public static String render(JsonNode document) {
        StringBuilder out = new StringBuilder();
        render(document, 0, out);
        return out.toString();
    }

    private static void render(JsonNode node, int indent, StringBuilder out) {
        String compact = node.toString();
        if (!node.isContainer() || node.isEmpty() || indent + compact.length() <= LINE_WIDTH) {
            out.append(compact);
            return;
        }
        String inner = " ".repeat(indent + 1);
        out.append(node.isObject() ? '{' : '[');
        boolean first = true;
        if (node.isObject()) {
            for (Map.Entry<String, JsonNode> member : node.properties()) {
                out.append(first ? "\n" : ",\n").append(inner).append(TestJson.MAPPER.writeValueAsString(member.getKey())).append(": ");
                render(member.getValue(), indent + 1, out);
                first = false;
            }
        } else {
            for (JsonNode element : node) {
                out.append(first ? "\n" : ",\n").append(inner);
                render(element, indent + 1, out);
                first = false;
            }
        }
        out.append('\n').append(" ".repeat(indent)).append(node.isObject() ? '}' : ']');
    }

    /**
     * Fail unless what the engine produces now is what the golden file records.
     *
     * @param name the golden file the recorded value comes from
     * @param what which part of it is compared, for the message
     */
    public static void assertMatches(String name, String what, JsonNode recorded, JsonNode actual) {
        Optional<String> difference = firstDifference(recorded, actual);
        if (difference.isPresent()) {
            throw new AssertionError(mismatch(name, what + " differs " + difference.get()));
        }
    }

    /** The message of a golden test that fails: what differs, from which file, and what to do about it. */
    public static String mismatch(String name, String detail) {
        return detail + System.lineSeparator() + "That is not what the golden file " + name + " records. " + HOW_TO_RECORD;
    }

    /** Where two documents first differ and how, or empty if they are the same. */
    public static Optional<String> firstDifference(JsonNode recorded, JsonNode actual) {
        return difference("", recorded, actual);
    }

    private static Optional<String> difference(String path, JsonNode recorded, JsonNode actual) {
        if (recorded.isObject() && actual.isObject()) {
            return objectDifference(path, recorded, actual);
        }
        if (recorded.isArray() && actual.isArray()) {
            return arrayDifference(path, recorded, actual);
        }
        if (recorded.isNumber() && actual.isNumber()) {
            boolean same = recorded.isIntegralNumber() && actual.isIntegralNumber()
                    ? recorded.asLong() == actual.asLong()
                    : recorded.asDouble() == actual.asDouble();
            return same ? Optional.empty() : Optional.of(at(path) + "recorded " + recorded + ", now " + actual);
        }
        return recorded.equals(actual) ? Optional.empty() : Optional.of(at(path) + "recorded " + recorded + ", now " + actual);
    }

    private static Optional<String> objectDifference(String path, JsonNode recorded, JsonNode actual) {
        for (Map.Entry<String, JsonNode> member : recorded.properties()) {
            String at = path.isEmpty() ? member.getKey() : path + "." + member.getKey();
            if (!actual.has(member.getKey())) {
                return Optional.of(at(at) + "recorded " + member.getValue() + ", now absent");
            }
            Optional<String> inner = difference(at, member.getValue(), actual.get(member.getKey()));
            if (inner.isPresent()) {
                return inner;
            }
        }
        for (Map.Entry<String, JsonNode> member : actual.properties()) {
            if (!recorded.has(member.getKey())) {
                String at = path.isEmpty() ? member.getKey() : path + "." + member.getKey();
                return Optional.of(at(at) + "not recorded, now " + member.getValue());
            }
        }
        return Optional.empty();
    }

    private static Optional<String> arrayDifference(String path, JsonNode recorded, JsonNode actual) {
        int shared = Math.min(recorded.size(), actual.size());
        for (int i = 0; i < shared; i++) {
            Optional<String> inner = difference(path + "[" + i + "]", recorded.get(i), actual.get(i));
            if (inner.isPresent()) {
                return inner;
            }
        }
        return recorded.size() == actual.size()
                ? Optional.empty()
                : Optional.of(at(path) + "recorded " + recorded.size() + " elements, now " + actual.size());
    }

    private static String at(String path) {
        return path.isEmpty() ? "" : "at " + path + ": ";
    }
}
