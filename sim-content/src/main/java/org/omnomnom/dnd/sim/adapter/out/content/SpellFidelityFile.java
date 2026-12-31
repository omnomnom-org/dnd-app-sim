package org.omnomnom.dnd.sim.adapter.out.content;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.omnomnom.dnd.sim.domain.content.spell.SpellGrade;

/**
 * Reads {@code mechanics/spell-fidelity.tsv}: written by hand, one line a spell the file says something about, with
 * how much of it the engine plays. A spell without a line is not played.
 */
final class SpellFidelityFile {

    static final String RESOURCE = "/mechanics/spell-fidelity.tsv";

    private static final String HEADER = "slug\tgrade\ttext";
    private static final int COLUMNS = 3;

    private SpellFidelityFile() {}

    /** What the file says of one spell. */
    record Fidelity(SpellGrade grade, String text) {}

    /** The lines of the bundled file, by slug. */
    static Map<String, Fidelity> load() {
        try (InputStream in = SpellFidelityFile.class.getResourceAsStream(RESOURCE)) {
            if (in == null) {
                throw new IllegalStateException("missing classpath resource " + RESOURCE);
            }
            return parse(new String(in.readAllBytes(), StandardCharsets.UTF_8).lines().toList());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    static Map<String, Fidelity> parse(List<String> lines) {
        if (lines.isEmpty() || !lines.get(0).equals(HEADER)) {
            throw new IllegalStateException(RESOURCE + " does not begin with its header");
        }
        Map<String, Fidelity> out = new LinkedHashMap<>();
        for (String line : lines.subList(1, lines.size())) {
            String[] cells = line.split("\t", -1);
            if (cells.length != COLUMNS || cells[0].isBlank() || cells[2].isBlank()) {
                throw unreadable(line);
            }
            SpellGrade grade = Arrays.stream(SpellGrade.values())
                    .filter(g -> g.code().equals(cells[1]))
                    .findFirst()
                    .orElseThrow(() -> unreadable(line));
            if (out.put(cells[0], new Fidelity(grade, cells[2])) != null) {
                throw unreadable(line);
            }
        }
        return out;
    }

    private static IllegalStateException unreadable(String line) {
        return new IllegalStateException(RESOURCE + ": cannot read the line '" + line + "'");
    }
}
