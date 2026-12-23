package org.omnomnom.dnd.sim.testsupport;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.zip.GZIPInputStream;
import org.omnomnom.dnd.sim.domain.core.RulesVersion;
import org.omnomnom.dnd.sim.domain.scenario.LibraryVersion;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * The stamp at the head of this module's golden files: the rules version and the library version they were recorded
 * under, and a digest of the content of the input file they were recorded from. It is what makes raising a version a duty the
 * recorder holds instead of one that is only written down: the recorder refuses to write a golden file whose content
 * changed when the stamp says that nothing that could explain the change did.
 *
 * <ul>
 *   <li>The same input and the same libraries giving another outcome means the rules changed: the rules version has
 *       to be higher than the one the file was recorded under.
 *   <li>Changed libraries have to be recorded under a higher library version.
 *   <li>A content that changed together with its input, or with the library version, is written: whether the rules
 *       changed as well is then for the author to say.
 * </ul>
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

    private GoldenStamp() {}

    /** What a golden file holds. */
    public enum Content {
        /** What the engine makes of an input file: fights, evaluations, optimizer runs. */
        OUTCOMES,
        /** The scenario libraries themselves. */
        LIBRARIES
    }

    /**
     * What a golden file was recorded under.
     *
     * @param input the SHA-256 of the input file, or null for a file recorded from none
     */
    public record Stamp(int rulesVersion, int libraryVersion, String input) {

        /** The stamp of a file recorded now from this input resource (null for none). */
        public static Stamp now(String inputResource) {
            return new Stamp(RulesVersion.CURRENT, LibraryVersion.CURRENT, inputResource == null ? null : digest(inputResource));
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

    /**
     * The SHA-256 of an input file's content. A gzipped input is digested unpacked: the packed bytes depend on the
     * library that packed them, the content does not.
     */
    private static String digest(String resource) {
        try (InputStream raw = GoldenStamp.class.getResourceAsStream(resource)) {
            if (raw == null) {
                throw new IllegalArgumentException("no input file " + resource);
            }
            try (InputStream in = resource.endsWith(".gz") ? new GZIPInputStream(raw) : raw) {
                return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(in.readAllBytes()));
            }
        } catch (IOException | NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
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
        if (recorded.isEmpty() || !contentChanged) {
            return Optional.empty();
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
        Stamp now = Stamp.now(INPUTS.get(name));
        Path file = directory.resolve(name);
        if (Files.exists(file)) {
            ObjectNode onDisk = (ObjectNode) TestJson.MAPPER.readTree(Files.readString(file));
            Optional<Stamp> recorded = Stamp.of(onDisk);
            onDisk.remove(ABOUT);
            onDisk.remove(MEMBER);
            boolean changed = GoldenFile.firstDifference(onDisk, document).isPresent() || GoldenFile.firstDifference(document, onDisk).isPresent();
            Optional<String> refusal = refusal(name, content, recorded, changed, now);
            if (refusal.isPresent()) {
                throw new IllegalStateException(refusal.get());
            }
        }
        ObjectNode stamped = TestJson.MAPPER.createObjectNode();
        stamped.set(MEMBER, now.json());
        stamped.setAll(document);
        GoldenFile.write(directory, name, stamped);
    }
}
