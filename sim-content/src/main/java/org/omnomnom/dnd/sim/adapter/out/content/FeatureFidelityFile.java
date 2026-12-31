package org.omnomnom.dnd.sim.adapter.out.content;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.omnomnom.dnd.sim.domain.content.build.FeatureFidelity;
import org.omnomnom.dnd.sim.domain.content.spell.SpellGrade;
import org.omnomnom.dnd.sim.domain.core.Coded;

/**
 * Reads {@code mechanics/feature-fidelity.tsv}: written by hand, one line a feature of the seed's class table, and one
 * more for each higher level at which a feature is graded anew. The columns this reader passes over say why a row is
 * graded as it is.
 */
final class FeatureFidelityFile {

    static final String RESOURCE = "/mechanics/feature-fidelity.tsv";

    static final String HEADER = "class\tsubclass\tslug\tname\tlevel\tfrom\tgrade\tplays\tgap\tbias\twith\t"
            + "played_by_or_why\tshown\ttext\tworth\topen";

    private static final int CLASS = 0;
    private static final int SUBCLASS = 1;
    private static final int SLUG = 2;
    private static final int NAME = 3;
    private static final int LEVEL = 4;
    private static final int FROM = 5;
    private static final int GRADE = 6;
    private static final int PLAYS = 7;
    private static final int GAP = 8;
    private static final int BIAS = 9;
    private static final int WITH = 10;
    private static final int SHOWN = 12;
    private static final int TEXT = 13;

    private FeatureFidelityFile() {}

    /** The rows of the bundled file, in its order. */
    static List<FeatureFidelity> load() {
        return parse(TsvFile.read(RESOURCE));
    }

    static List<FeatureFidelity> parse(List<String> lines) {
        List<FeatureFidelity> out = new ArrayList<>();
        Set<List<String>> seen = new HashSet<>();
        for (TsvFile.Line line : TsvFile.under(RESOURCE, HEADER, lines)) {
            if (!seen.add(List.of(line.cell(SLUG), line.cell(FROM)))) {
                throw line.unreadable(RESOURCE);
            }
            out.add(row(line));
        }
        return List.copyOf(out);
    }

    private static FeatureFidelity row(TsvFile.Line line) {
        if (line.cell(CLASS).isBlank() || line.cell(SLUG).isBlank() || line.cell(NAME).isBlank()) {
            throw line.unreadable(RESOURCE);
        }
        return new FeatureFidelity(
                line.cell(CLASS),
                orNull(line.cell(SUBCLASS)),
                line.cell(SLUG),
                line.cell(NAME),
                number(line, LEVEL),
                number(line, FROM),
                coded(SpellGrade.values(), line, GRADE),
                codedOrNull(FeatureFidelity.Weight.values(), line, PLAYS),
                codedOrNull(FeatureFidelity.Weight.values(), line, GAP),
                codedOrNull(FeatureFidelity.Bias.values(), line, BIAS),
                orNull(line.cell(WITH)),
                orNull(line.cell(SHOWN)),
                orNull(line.cell(TEXT)));
    }

    private static String orNull(String cell) {
        return cell.isEmpty() ? null : cell;
    }

    private static int number(TsvFile.Line line, int column) {
        try {
            return Integer.parseInt(line.cell(column));
        } catch (NumberFormatException e) {
            throw line.unreadable(RESOURCE);
        }
    }

    private static <T extends Coded> T codedOrNull(T[] values, TsvFile.Line line, int column) {
        return line.cell(column).isEmpty() ? null : coded(values, line, column);
    }

    private static <T extends Coded> T coded(T[] values, TsvFile.Line line, int column) {
        return Arrays.stream(values)
                .filter(value -> value.code().equals(line.cell(column)))
                .findFirst()
                .orElseThrow(() -> line.unreadable(RESOURCE));
    }
}
