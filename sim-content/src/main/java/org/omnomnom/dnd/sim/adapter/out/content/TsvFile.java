package org.omnomnom.dnd.sim.adapter.out.content;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/** Reads the tables that are written by hand as tab-separated lines under a header. */
final class TsvFile {

    private TsvFile() {}

    /**
     * One line under the header.
     *
     * @param number its number in the file; the header is line 1
     */
    record Line(int number, List<String> cells) {

        String cell(int column) {
            return cells.get(column);
        }

        /** The refusal of this line, which names the file and the line. */
        IllegalStateException unreadable(String resource) {
            return new IllegalStateException(
                    resource + ": cannot read line " + number + " '" + String.join("\t", cells) + "'");
        }
    }

    /** The lines of a bundled resource. */
    static List<String> read(String resource) {
        try (InputStream in = TsvFile.class.getResourceAsStream(resource)) {
            if (in == null) {
                throw new IllegalStateException("missing classpath resource " + resource);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8).lines().toList();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** The lines under the header, each with as many cells as the header has. */
    static List<Line> under(String resource, String header, List<String> lines) {
        if (lines.isEmpty() || !lines.get(0).equals(header)) {
            throw new IllegalStateException(resource + " does not begin with its header");
        }
        int columns = header.split("\t", -1).length;
        List<Line> out = new ArrayList<>();
        for (int i = 1; i < lines.size(); i++) {
            Line line = new Line(i + 1, List.of(lines.get(i).split("\t", -1)));
            if (line.cells().size() != columns) {
                throw line.unreadable(resource);
            }
            out.add(line);
        }
        return out;
    }
}
