package org.omnomnom.dnd.sim.domain.grid;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

/** Pins {@link Zone#covers}: the cells within reach of the centre, the centre itself left out. */
class ZoneTest {

    private static final int FT = GridMath.DEFAULT_CELL_FT;

    private static final Cell CENTRE = Cell.of(4, 3);

    @Test
    void aReachOfFiveFeetCoversTheEightCellsRoundTheCentreAndNotTheCentre() {
        Zone zone = new Zone(CENTRE, 5);

        assertThat(GridMath.cellsWithin(CENTRE, 15).stream().filter(c -> zone.covers(c, FT)))
                .containsExactlyInAnyOrder(
                        Cell.of(3, 2), Cell.of(4, 2), Cell.of(5, 2), Cell.of(3, 3), Cell.of(5, 3), Cell.of(3, 4), Cell.of(4, 4),
                        Cell.of(5, 4));
        assertThat(zone.covers(CENTRE, FT)).isFalse();
    }

    @Test
    void aReachOfTenFeetCoversTwoCellsOutDiagonalsIncluded() {
        Zone zone = new Zone(CENTRE, 10);

        assertThat(GridMath.cellsWithin(CENTRE, 20).stream().filter(c -> zone.covers(c, FT))).hasSize(24);
        assertThat(zone.covers(Cell.of(6, 5), FT)).isTrue();
        assertThat(zone.covers(Cell.of(7, 3), FT)).isFalse();
        assertThat(zone.covers(CENTRE, FT)).isFalse();
    }

    @Test
    void aReachIsCountedInWholeCells() {
        assertThat(new Zone(CENTRE, 9).covers(Cell.of(6, 3), FT)).isFalse();
        assertThat(new Zone(CENTRE, 9).covers(Cell.of(5, 3), FT)).isTrue();
        assertThat(new Zone(CENTRE, 10).covers(Cell.of(5, 3), 10)).isTrue();
        assertThat(new Zone(CENTRE, 10).covers(Cell.of(6, 3), 10)).isFalse();
        assertThat(new Zone(CENTRE, 10).covers(Cell.of(6, 3), 4)).isTrue();
        assertThat(new Zone(CENTRE, 10).covers(Cell.of(7, 3), 4)).isFalse();
    }

    @Test
    void aReachOfLessThanOneCellCoversNothing() {
        for (int reach : new int[] {4, 0, -5}) {
            Zone zone = new Zone(CENTRE, reach);
            assertThat(GridMath.cellsWithin(CENTRE, 10))
                    .as("reach %d", reach)
                    .isNotEmpty()
                    .noneMatch(c -> zone.covers(c, FT));
        }
    }

    @Test
    void isTheGridsOwnTestOfReach() {
        for (int reach : new int[] {0, 5, 7, 10, 15}) {
            Zone zone = new Zone(CENTRE, reach);
            for (Cell cell : GridMath.cellsWithin(CENTRE, 25)) {
                assertThat(zone.covers(cell, FT))
                        .as("%s at reach %d", cell, reach)
                        .isEqualTo(GridMath.withinReach(CENTRE, cell, reach, FT));
            }
        }
    }

    @Test
    void needsACentre() {
        assertThatThrownBy(() -> new Zone(null, 5)).isInstanceOf(NullPointerException.class);
    }
}
