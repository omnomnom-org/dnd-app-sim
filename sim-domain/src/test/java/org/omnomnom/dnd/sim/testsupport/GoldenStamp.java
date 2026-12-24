package org.omnomnom.dnd.sim.testsupport;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeSet;
import java.util.zip.GZIPInputStream;
import org.omnomnom.dnd.sim.domain.core.RulesVersion;
import org.omnomnom.dnd.sim.domain.scenario.LibraryVersion;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * The stamp at the head of this module's golden files: the rules version and the library version they were recorded
 * under, and a digest of what the input file they were recorded from holds. It is what makes raising a version a duty
 * the recorder holds instead of one that is only written down: the recorder refuses to write a golden file whose
 * content changed when the stamp says that nothing that could explain the change did.
 *
 * <ul>
 *   <li>The same input and the same libraries giving another outcome means the rules changed: the rules version has
 *       to be higher than the one the file was recorded under.
 *   <li>Changed libraries have to be recorded under a higher library version. How completely the engine plays a monster
 *       of the roster is noted in their file and is no part of them: when only that changed, the rules did.
 *   <li>A content that changed together with its input, or with the library version, is written: whether the rules
 *       changed as well is then for the author to say.
 *   <li>A file on disk without a stamp says nothing of what it was recorded under, so a changed content is refused
 *       for it too.
 * </ul>
 *
 * <p>The guard stops mistakes, not intent: whoever deletes a golden file, or edits a stamp, can record what they like,
 * and the diff of the pull request shows it.
 */
public final class GoldenStamp {

    /** The member of a golden file that holds its stamp. */
    public static final String MEMBER = "stamp";

    /** The golden files of this module that are recorded from an input file, and that file. */
    public static final Map<String, String> INPUTS = Map.of(
            "encounters.json", "/reference/scenarios.json",
            "sweep.json", "/reference/sweep.json.gz",
            "build-sweep.json", "/reference/build-sweep.json.gz",
            "eval.json", "/reference/eval-input.json",
            "opt.json", "/reference/opt-input.json");

    private static final String RULES = "rulesVersion";
    private static final String LIBRARY = "libraryVersion";
    private static final String INPUT = "input";
    private static final String ABOUT = "about";
    /** The members of {@code libraries.json} that hold the roster, and in it the fidelity of a monster. */
    private static final String ROSTER = "roster";
    private static final String FIDELITY = "fidelity";

    private GoldenStamp() {}

    /** What a golden file holds. */
    public enum Content {
        /** What the engine makes of an input file: fights, evaluations, optimizer runs. */
        OUTCOMES,
        /** The scenario libraries themselves. */
        LIBRARIES
    }

    /** A golden file to record: its name, what the engine makes now, and what kind of content that is. */
    public record Entry(String name, ObjectNode document, Content content) {}

    /**
     * What a golden file was recorded under.
     *
     * @param input the digest of what the input file holds ({@link #digestOf}), or null for a file recorded from none
     */
    public record Stamp(int rulesVersion, int libraryVersion, String input) {

        /** The stamp of a file recorded now from this input resource (null for none). */
        public static Stamp now(String inputResource) {
            return under(RulesVersion.CURRENT, LibraryVersion.CURRENT, inputResource);
        }

        /** The stamp of a file recorded under these versions from this input resource (null for none). */
        static Stamp under(int rulesVersion, int libraryVersion, String inputResource) {
            return new Stamp(rulesVersion, libraryVersion, inputResource == null ? null : digest(inputResource));
        }

        /** The stamp a golden file carries, or empty for a file recorded before stamps existed. */
        public static Optional<Stamp> of(JsonNode file) {
            JsonNode n = file.get(MEMBER);
            if (n == null) {
                return Optional.empty();
            }
            return Optional.of(new Stamp(n.get(RULES).asInt(), n.get(LIBRARY).asInt(), n.hasNonNull(INPUT) ? n.get(INPUT).asString() : null));
        }

        public ObjectNode json() {
            ObjectNode n = TestJson.MAPPER.createObjectNode();
            n.put(RULES, rulesVersion);
            n.put(LIBRARY, libraryVersion);
            if (input != null) {
                n.put(INPUT, input);
            }
            return n;
        }
    }

    /** The digest of an input resource: of what it holds, read unpacked if it is gzipped. */
    private static String digest(String resource) {
        try (InputStream raw = GoldenStamp.class.getResourceAsStream(resource)) {
            if (raw == null) {
                throw new IllegalArgumentException("no input file " + resource);
            }
            try (InputStream in = resource.endsWith(".gz") ? new GZIPInputStream(raw) : raw) {
                return digestOf(new String(in.readAllBytes(), StandardCharsets.UTF_8));
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * The SHA-256 of what a JSON text parses to, written in one fixed form: no white space, the members of an object in
     * the order of their names. So an input that is indented otherwise, ends in another newline or lists the same
     * members in another order has the same digest, and one that holds another value has another.
     */
    static String digestOf(String json) {
        StringBuilder canonical = new StringBuilder();
        canonical(TestJson.MAPPER.readTree(json), canonical);
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(canonical.toString().getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void canonical(JsonNode node, StringBuilder out) {
        if (node.isObject()) {
            out.append('{');
            for (String name : new TreeSet<>(node.propertyNames())) {
                out.append(TestJson.MAPPER.writeValueAsString(name)).append(':');
                canonical(node.get(name), out);
                out.append(',');
            }
            out.append('}');
        } else if (node.isArray()) {
            out.append('[');
            for (JsonNode element : node) {
                canonical(element, out);
                out.append(',');
            }
            out.append(']');
        } else {
            out.append(node);
        }
    }

    /**
     * Why a golden file must not be recorded, or empty if it may be.
     *
     * @param recorded the stamp of the file on disk, or empty if it has none
     * @param contentChanged whether what is to be written differs from what the file on disk holds
     * @param now the stamp the file would be written under
     */
    public static Optional<String> refusal(String name, Content content, Optional<Stamp> recorded, boolean contentChanged, Stamp now) {
        if (!contentChanged) {
            return Optional.empty();
        }
        if (recorded.isEmpty()) {
            return Optional.of(name + ": the file on disk has no stamp, so nothing says what it was recorded under, and what the engine"
                    + " makes now differs from it. Put the stamp back as it was committed. A golden file is recorded for the first"
                    + " time when no file of its name exists: if this one is meant to be recorded anew, delete it, record, and say"
                    + " why in the pull request.");
        }
        Stamp was = recorded.get();
        if (content == Content.LIBRARIES) {
            return now.libraryVersion() > was.libraryVersion() ? Optional.empty()
                    : Optional.of(name + ": the scenario libraries changed. Raise LibraryVersion.CURRENT above " + was.libraryVersion()
                            + ", then record again.");
        }
        boolean nothingElseChanged = Objects.equals(now.input(), was.input()) && now.libraryVersion() == was.libraryVersion();
        return nothingElseChanged && now.rulesVersion() <= was.rulesVersion()
                ? Optional.of(name + ": the same input gives another outcome under the same scenario libraries, so the rules changed."
                        + " Raise RulesVersion.CURRENT above " + was.rulesVersion() + ", then record again.")
                : Optional.empty();
    }

    /**
     * Write a document as the golden file of this name under the stamp of now, unless the guard refuses.
     *
     * @throws IllegalStateException with the constant to raise, when the content changed under versions that say it
     *     could not have
     */
    public static void write(Path directory, String name, ObjectNode document, Content content) throws IOException {
        writeAll(directory, List.of(new Entry(name, document, content)));
    }

    /**
     * Write the golden files of a module under the stamp of now, or none of them: every refusal is worked out before a
     * file is touched.
     *
     * <p>Changed libraries change the outcomes that play them, so when the libraries are refused theirs is the one
     * refusal reported: the outcome files would only say that the rules changed, which is not what happened. Once the
     * library version is raised the outcome files are written with it.
     *
     * @throws IllegalStateException naming each refused file and the constant to raise
     */
    public static void writeAll(Path directory, List<Entry> entries) throws IOException {
        writeAll(directory, entries, RulesVersion.CURRENT, LibraryVersion.CURRENT);
    }

    static void writeAll(Path directory, List<Entry> entries, int rulesVersion, int libraryVersion) throws IOException {
        List<String> ofLibraries = new ArrayList<>();
        List<String> ofOutcomes = new ArrayList<>();
        for (Entry entry : entries) {
            Stamp now = Stamp.under(rulesVersion, libraryVersion, INPUTS.get(entry.name()));
            refusalOnDisk(directory, entry, now).ifPresent((entry.content() == Content.LIBRARIES ? ofLibraries : ofOutcomes)::add);
        }
        List<String> refusals = ofLibraries.isEmpty() ? ofOutcomes : ofLibraries;
        if (!refusals.isEmpty()) {
            throw new IllegalStateException(String.join("\n", refusals) + "\nNothing was written.");
        }
        for (Entry entry : entries) {
            ObjectNode stamped = TestJson.MAPPER.createObjectNode();
            stamped.set(MEMBER, Stamp.under(rulesVersion, libraryVersion, INPUTS.get(entry.name())).json());
            stamped.setAll(entry.document());
            GoldenFile.write(directory, entry.name(), stamped);
        }
    }

    /** Why the file of an entry must not be written over the one on disk; empty if there is none on disk or it may be. */
    private static Optional<String> refusalOnDisk(Path directory, Entry entry, Stamp now) throws IOException {
        Path file = directory.resolve(entry.name());
        if (!Files.exists(file)) {
            return Optional.empty();
        }
        ObjectNode onDisk = (ObjectNode) TestJson.MAPPER.readTree(Files.readString(file));
        Optional<Stamp> recorded = Stamp.of(onDisk);
        onDisk.remove(ABOUT);
        onDisk.remove(MEMBER);
        boolean changed = differ(onDisk, entry.document());
        boolean onlyGrades = changed && entry.content() == Content.LIBRARIES && !differ(withoutGrades(onDisk), withoutGrades(entry.document()));
        return refusal(entry.name(), onlyGrades ? Content.OUTCOMES : entry.content(), recorded, changed, now);
    }

    private static boolean differ(JsonNode one, JsonNode other) {
        return GoldenFile.firstDifference(one, other).isPresent() || GoldenFile.firstDifference(other, one).isPresent();
    }

    /** The libraries without the fidelity each monster of the roster is graded with. */
    private static ObjectNode withoutGrades(ObjectNode libraries) {
        ObjectNode copy = libraries.deepCopy();
        copy.path(ROSTER).valueStream().forEach(monster -> ((ObjectNode) monster).remove(FIDELITY));
        return copy;
    }
}
