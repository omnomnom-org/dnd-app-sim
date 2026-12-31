package org.omnomnom.dnd.sim.adapter.out.content;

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

    private SpellFidelityFile() {}

    /** What the file says of one spell. */
    record Fidelity(SpellGrade grade, String text) {}

    /** The lines of the bundled file, by slug. */
    static Map<String, Fidelity> load() {
        return parse(TsvFile.read(RESOURCE));
    }

    static Map<String, Fidelity> parse(List<String> lines) {
        Map<String, Fidelity> out = new LinkedHashMap<>();
        for (TsvFile.Line line : TsvFile.under(RESOURCE, HEADER, lines)) {
            String slug = line.cell(0);
            String text = line.cell(2);
            if (slug.isBlank() || text.isBlank()) {
                throw line.unreadable(RESOURCE);
            }
            SpellGrade grade = Arrays.stream(SpellGrade.values())
                    .filter(g -> g.code().equals(line.cell(1)))
                    .findFirst()
                    .orElseThrow(() -> line.unreadable(RESOURCE));
            if (out.put(slug, new Fidelity(grade, text)) != null) {
                throw line.unreadable(RESOURCE);
            }
        }
        return out;
    }
}
