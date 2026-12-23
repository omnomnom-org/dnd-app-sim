package org.omnomnom.dnd.sim.domain.grid;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * A battlefield drawn as text, for tests whose expected walks are worked out by hand. Each string is a row, the first
 * row being y = 0 and the first character x = 0, so north is up as the planner names it.
 *
 * <ul>
 *   <li>{@code .} open ground, {@code #} a wall, {@code ~} difficult ground;</li>
 *   <li>{@code a} an ally (the cell is {@code shared}), {@code d} a downed opponent ({@code sharedSlow}), {@code o}
 *       an opponent ({@code blocked});</li>
 *   <li>{@code S} the cell the creature stands on, unmarked;</li>
 *   <li>{@code T} the target, an opponent, so {@code blocked};</li>
 *   <li>{@code 1} to {@code 9} the cells of the expected walk in the order they are stepped onto, on open ground;</li>
 *   <li>any other capital letter names a cell of open ground.</li>
 * </ul>
 */
final class Sketch {

    private final Grid grid;
    private final Passage passage;
    private final Map<Character, List<Cell>> named = new TreeMap<>();

    private Sketch(String... rows) {
        Grid.Builder terrain = Grid.builder(rows[0].length(), rows.length);
        for (int y = 0; y < rows.length; y++) {
            if (rows[y].length() != rows[0].length()) {
                throw new IllegalArgumentException("row " + y + " is not as wide as the first");
            }
            for (int x = 0; x < rows[y].length(); x++) {
                char mark = rows[y].charAt(x);
                named.computeIfAbsent(mark, m -> new ArrayList<>()).add(Cell.of(x, y));
                if (mark == '#') {
                    terrain.wall(Cell.of(x, y));
                } else if (mark == '~') {
                    terrain.difficult(Cell.of(x, y));
                }
            }
        }
        this.grid = terrain.build();
        Passage.Builder marks = Passage.builder(grid);
        cells('a').forEach(marks::shared);
        cells('d').forEach(marks::sharedSlow);
        cells('o').forEach(marks::blocked);
        cells('T').forEach(marks::blocked);
        this.passage = marks.build();
    }

    static Sketch of(String... rows) {
        return new Sketch(rows);
    }

    Grid grid() {
        return grid;
    }

    Passage passage() {
        return passage;
    }

    /** Every cell drawn with this character, row by row. */
    List<Cell> cells(char mark) {
        return named.getOrDefault(mark, List.of());
    }

    /** The one cell drawn with this character. */
    Cell cell(char mark) {
        List<Cell> cells = cells(mark);
        if (cells.size() != 1) {
            throw new IllegalArgumentException("expected one '" + mark + "' in the sketch, found " + cells.size());
        }
        return cells.getFirst();
    }

    Cell start() {
        return cell('S');
    }

    Cell target() {
        return cell('T');
    }

    /** The expected walk: the start, then the cells numbered 1, 2, 3 and so on. */
    Route walk() {
        List<Cell> cells = new ArrayList<>();
        cells.add(start());
        for (char step = '1'; step <= '9' && !cells(step).isEmpty(); step++) {
            cells.add(cell(step));
        }
        return new Route(cells);
    }

    /** A zone of this reach round every cell drawn with this character. */
    List<Zone> zones(char mark, int reachFt) {
        return cells(mark).stream().map(center -> new Zone(center, reachFt)).toList();
    }

    /** Where the creature on {@code S} can get to with this budget, with these zones. */
    Reachable reachable(int budgetFt, List<Zone> zones) {
        return Reachable.from(passage, start(), budgetFt, zones);
    }

    /** Where the creature on {@code S} can get to with this budget, with nobody's reach to mind. */
    Reachable reachable(int budgetFt) {
        return reachable(budgetFt, List.of());
    }
}
