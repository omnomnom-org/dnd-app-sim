package org.omnomnom.dnd.sim.domain.grid;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Pins what a {@link Route} is: a starting cell and at least one step, each to a touching cell, never changed. */
class RouteTest {

    private static Cell c(int x, int y) {
        return Cell.of(x, y);
    }

    @Test
    void namesItsStartItsEndAndItsSteps() {
        Route route = new Route(List.of(c(2, 2), c(3, 3), c(3, 4), c(2, 4)));

        assertThat(route.start()).isEqualTo(c(2, 2));
        assertThat(route.end()).isEqualTo(c(2, 4));
        assertThat(route.steps()).isEqualTo(3);
        assertThat(route.cells()).containsExactly(c(2, 2), c(3, 3), c(3, 4), c(2, 4));
    }

    @Test
    void oneStepIsTheShortestRoute() {
        Route route = new Route(List.of(c(0, 0), c(1, 1)));

        assertThat(route.steps()).isOne();
        assertThat(route.start()).isEqualTo(c(0, 0));
        assertThat(route.end()).isEqualTo(c(1, 1));
    }

    @Test
    void acceptsAStepInEachOfTheEightDirections() {
        Cell centre = c(5, 5);
        for (int dy = -1; dy <= 1; dy++) {
            for (int dx = -1; dx <= 1; dx++) {
                if (dx != 0 || dy != 0) {
                    Cell neighbour = c(5 + dx, 5 + dy);
                    assertThat(new Route(List.of(centre, neighbour)).end()).isEqualTo(neighbour);
                }
            }
        }
    }

    @Test
    void mayComeBackToACellItHasLeft() {
        Route route = new Route(List.of(c(0, 0), c(1, 0), c(0, 0)));

        assertThat(route.steps()).isEqualTo(2);
        assertThat(route.end()).isEqualTo(route.start());
    }

    @Test
    void rejectsFewerThanTwoCells() {
        List<Cell> none = List.of();
        List<Cell> one = List.of(c(1, 1));

        assertThatThrownBy(() -> new Route(none)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Route(one)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rejectsAStepThatDoesNotGoToATouchingCell() {
        List<Cell> jumpsTwoCells = List.of(c(0, 0), c(2, 0));
        List<Cell> jumpsLikeAKnight = List.of(c(0, 0), c(1, 2));
        List<Cell> staysOnItsCell = List.of(c(0, 0), c(0, 0));
        List<Cell> jumpsAtTheEnd = List.of(c(0, 0), c(1, 0), c(2, 1), c(4, 1));

        assertThatThrownBy(() -> new Route(jumpsTwoCells)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Route(jumpsLikeAKnight)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Route(staysOnItsCell)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Route(jumpsAtTheEnd))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("step 3");
    }

    @Test
    void rejectsAMissingListOrCell() {
        List<Cell> withAGap = Arrays.asList(c(0, 0), null, c(1, 1));

        assertThatThrownBy(() -> new Route(null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Route(withAGap)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void keepsItsOwnCopyOfTheCells() {
        List<Cell> cells = new ArrayList<>(List.of(c(0, 0), c(1, 0)));
        Route route = new Route(cells);

        cells.add(c(9, 9));
        cells.set(0, c(7, 7));

        assertThat(route.cells()).containsExactly(c(0, 0), c(1, 0));
    }

    @Test
    void itsCellsCannotBeChanged() {
        List<Cell> cells = new Route(new ArrayList<>(List.of(c(0, 0), c(1, 0)))).cells();
        Cell another = c(2, 0);

        assertThatThrownBy(() -> cells.add(another)).isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> cells.set(0, another)).isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void routesOverTheSameCellsAreEqual() {
        Route one = new Route(List.of(c(0, 0), c(1, 0)));
        Route same = new Route(new ArrayList<>(List.of(c(0, 0), c(1, 0))));
        Route other = new Route(List.of(c(0, 0), c(1, 1)));

        assertThat(one).isEqualTo(same).hasSameHashCodeAs(same).isNotEqualTo(other);
    }
}
