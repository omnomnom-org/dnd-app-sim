package org.omnomnom.dnd.sim.domain.grid;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.function.BiConsumer;
import org.junit.jupiter.api.Test;

/** Pins what a {@link Passage} lets a creature do on a cell: terrain first, then the mark the cell carries. */
class PassageTest {

    private static final Cell OPEN = Cell.of(0, 0);
    private static final Cell WALL = Cell.of(1, 0);
    private static final Cell ROUGH = Cell.of(2, 0);
    private static final Cell OUTSIDE = Cell.of(3, 0);

    /** Three cells in a row: open ground, a wall, difficult ground. */
    private static final Grid GRID = Grid.builder(3, 1).wall(WALL).difficult(ROUGH).build();

    private static final BiConsumer<Passage.Builder, Cell> SHARED = Passage.Builder::shared;
    private static final BiConsumer<Passage.Builder, Cell> SHARED_SLOW = Passage.Builder::sharedSlow;
    private static final BiConsumer<Passage.Builder, Cell> BLOCKED = Passage.Builder::blocked;

    private static Passage with(BiConsumer<Passage.Builder, Cell> mark, Cell cell) {
        Passage.Builder builder = Passage.builder(GRID);
        mark.accept(builder, cell);
        return builder.build();
    }

    @Test
    void withNoMarksItIsTheTerrain() {
        Passage passage = Passage.builder(GRID).build();

        assertThat(passage.grid()).isSameAs(GRID);
        assertThat(passage.canEnter(OPEN)).isTrue();
        assertThat(passage.canStop(OPEN)).isTrue();
        assertThat(passage.canEnter(ROUGH)).isTrue();
        assertThat(passage.canStop(ROUGH)).isTrue();
        assertThat(passage.canEnter(WALL)).isFalse();
        assertThat(passage.canStop(WALL)).isFalse();
        assertThat(passage.canEnter(OUTSIDE)).isFalse();
        assertThat(passage.canStop(OUTSIDE)).isFalse();
    }

    @Test
    void aStepCostsOneCellAndTwoOnDifficultGround() {
        Passage passage = Passage.builder(GRID).build();

        assertThat(passage.costFt(OPEN)).isEqualTo(5);
        assertThat(passage.costFt(ROUGH)).isEqualTo(10);
    }

    @Test
    void aStepCostsWhatTheGridsCellsMeasure() {
        Grid wide = Grid.builder(2, 1, 10).difficult(Cell.of(1, 0)).build();
        Passage passage = Passage.builder(wide).sharedSlow(Cell.of(0, 0)).build();

        assertThat(passage.costFt(Cell.of(0, 0))).isEqualTo(20);
        assertThat(passage.costFt(Cell.of(1, 0))).isEqualTo(20);
        assertThat(passage.terrainOnly().costFt(Cell.of(0, 0))).isEqualTo(10);
    }

    @Test
    void aSharedCellCanBeEnteredAtNoExtraCostAndNotStoppedOn() {
        Passage passage = with(SHARED, OPEN);

        assertThat(passage.canEnter(OPEN)).isTrue();
        assertThat(passage.canStop(OPEN)).isFalse();
        assertThat(passage.costFt(OPEN)).isEqualTo(5);
    }

    @Test
    void aSharedSlowCellCanBeEnteredAtDoubleCostAndNotStoppedOn() {
        Passage passage = with(SHARED_SLOW, OPEN);

        assertThat(passage.canEnter(OPEN)).isTrue();
        assertThat(passage.canStop(OPEN)).isFalse();
        assertThat(passage.costFt(OPEN)).isEqualTo(10);
    }

    @Test
    void aBlockedCellCanBeNeitherEnteredNorStoppedOn() {
        Passage passage = with(BLOCKED, OPEN);

        assertThat(passage.canEnter(OPEN)).isFalse();
        assertThat(passage.canStop(OPEN)).isFalse();
    }

    @Test
    void difficultGroundThatIsAlsoSharedSlowIsDoubledOnce() {
        assertThat(with(SHARED_SLOW, ROUGH).costFt(ROUGH)).isEqualTo(10);
        assertThat(with(SHARED, ROUGH).costFt(ROUGH)).isEqualTo(10);
    }

    @Test
    void aMarkLeavesEveryOtherCellAlone() {
        Passage passage = with(BLOCKED, OPEN);

        assertThat(passage.canEnter(ROUGH)).isTrue();
        assertThat(passage.canStop(ROUGH)).isTrue();
        assertThat(passage.costFt(ROUGH)).isEqualTo(10);
    }

    @Test
    void aCellMarkedTwiceKeepsTheStricterMarkWhicheverCameFirst() {
        for (List<BiConsumer<Passage.Builder, Cell>> order :
                List.of(List.of(SHARED, SHARED_SLOW), List.of(SHARED_SLOW, SHARED))) {
            Passage slow = marked(order);
            assertThat(slow.canEnter(OPEN)).isTrue();
            assertThat(slow.canStop(OPEN)).isFalse();
            assertThat(slow.costFt(OPEN)).isEqualTo(10);
        }
        for (List<BiConsumer<Passage.Builder, Cell>> order : List.of(
                List.of(SHARED, BLOCKED),
                List.of(BLOCKED, SHARED),
                List.of(SHARED_SLOW, BLOCKED),
                List.of(BLOCKED, SHARED_SLOW),
                List.of(SHARED, BLOCKED, SHARED_SLOW),
                List.of(BLOCKED, BLOCKED))) {
            Passage shut = marked(order);
            assertThat(shut.canEnter(OPEN)).isFalse();
            assertThat(shut.canStop(OPEN)).isFalse();
        }
    }

    private static Passage marked(List<BiConsumer<Passage.Builder, Cell>> marks) {
        Passage.Builder builder = Passage.builder(GRID);
        marks.forEach(mark -> mark.accept(builder, OPEN));
        return builder.build();
    }

    @Test
    void aBlockedCellIsNoLongerSharedSlow() {
        Passage.Builder builder = Passage.builder(GRID);
        builder.sharedSlow(OPEN).blocked(OPEN);

        assertThat(builder.build().costFt(OPEN)).isEqualTo(5);
    }

    @Test
    void refusesAMarkOnAWallOrOffTheGrid() {
        for (BiConsumer<Passage.Builder, Cell> mark : List.of(SHARED, SHARED_SLOW, BLOCKED)) {
            for (Cell cell : List.of(WALL, OUTSIDE, Cell.of(-1, 0), Cell.of(0, 1))) {
                Passage.Builder builder = Passage.builder(GRID);

                assertThatThrownBy(() -> mark.accept(builder, cell))
                        .as("%s", cell)
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessageContaining("(" + cell.x() + ", " + cell.y() + ")");
                assertThat(builder.build().canEnter(OPEN)).isTrue();
            }
        }
    }

    @Test
    void aRefusedMarkLeavesTheBuilderAsItWas() {
        Passage.Builder builder = Passage.builder(GRID).shared(OPEN);

        assertThatThrownBy(() -> builder.blocked(WALL)).isInstanceOf(IllegalArgumentException.class);

        Passage passage = builder.build();
        assertThat(passage.canEnter(OPEN)).isTrue();
        assertThat(passage.canStop(OPEN)).isFalse();
        assertThat(passage.canStop(ROUGH)).isTrue();
    }

    @Test
    void terrainOnlyDropsEveryMarkAndKeepsTheGrid() {
        Passage marked = Passage.builder(GRID).blocked(OPEN).sharedSlow(ROUGH).build();

        Passage terrain = marked.terrainOnly();

        assertThat(terrain.grid()).isSameAs(GRID);
        assertThat(terrain.canEnter(OPEN)).isTrue();
        assertThat(terrain.canStop(OPEN)).isTrue();
        assertThat(terrain.canStop(ROUGH)).isTrue();
        assertThat(terrain.costFt(ROUGH)).isEqualTo(10);
        assertThat(terrain.canEnter(WALL)).isFalse();
        assertThat(marked.canEnter(OPEN)).isFalse();
    }

    @Test
    void aBuiltPassageIsUnaffectedByLaterMarks() {
        Passage.Builder builder = Passage.builder(GRID).shared(ROUGH);
        Passage before = builder.build();

        builder.blocked(OPEN).blocked(ROUGH);
        Passage after = builder.build();

        assertThat(before.canEnter(OPEN)).isTrue();
        assertThat(before.canStop(OPEN)).isTrue();
        assertThat(before.canEnter(ROUGH)).isTrue();
        assertThat(after.canEnter(OPEN)).isFalse();
        assertThat(after.canEnter(ROUGH)).isFalse();
    }

    /** A builder hands its marks to the passage it builds and copies them only if it is marked again. */
    @Test
    void passagesBuiltOneAfterAnotherEachKeepTheMarksOfTheirMoment() {
        Passage.Builder builder = Passage.builder(GRID);
        Passage none = builder.build();
        Passage one = builder.shared(OPEN).build();
        Passage same = builder.build();
        Passage two = builder.blocked(ROUGH).build();

        assertThat(none.canStop(OPEN)).isTrue();
        assertThat(one.canStop(OPEN)).isFalse();
        assertThat(one.canEnter(ROUGH)).isTrue();
        assertThat(same.canStop(OPEN)).isFalse();
        assertThat(same.canEnter(ROUGH)).isTrue();
        assertThat(two.canStop(OPEN)).isFalse();
        assertThat(two.canEnter(ROUGH)).isFalse();
    }

    @Test
    void needsAGridAndCells() {
        Passage.Builder builder = Passage.builder(GRID);

        assertThatThrownBy(() -> Passage.builder(null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> builder.shared(null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> builder.sharedSlow(null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> builder.blocked(null)).isInstanceOf(NullPointerException.class);
    }
}
