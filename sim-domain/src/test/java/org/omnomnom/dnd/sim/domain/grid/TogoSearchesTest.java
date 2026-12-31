package org.omnomnom.dnd.sim.domain.grid;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/**
 * The two searches that find the cells nearest a goal cell for a creature that heads for a target, each asked on its
 * own: {@link DirectTogo}, which runs from the goal cells towards the creature's rectangle, and {@link StraightTogo},
 * which only asks whether a straight walk leads from the rectangle's nearest cells. {@link DirectSearchTest} checks
 * the answers they lead to; here is what each hands back, which those answers do not always show.
 */
class TogoSearchesTest {

    private static Patch window(Grid grid, int left, int top, int width, int height) {
        Patch patch = Passage.builder(grid).build().patch(left, top, width, height);
        patch.fence(grid);
        return patch;
    }

    private static boolean[] wanted(Patch patch, Cell... cells) {
        boolean[] wanted = new boolean[patch.size()];
        for (Cell cell : cells) {
            wanted[patch.index(cell.x(), cell.y())] = true;
        }
        return wanted;
    }

    // ---- from the goal cells towards the rectangle ---------------------------------------------------

    /**
     * A window that cuts the grid off just behind the one wanted cell. The search comes to that cell after five
     * steps and stops: it does not look round from a wanted cell, so it never stands beside the ground cut off, and
     * its answer needs no wider window.
     */
    @Test
    void theSearchSaysHowFarTheNearestCellsAreAndDoesNotLookRoundFromThem() {
        Grid grid = Grid.open(7, 1);
        Patch patch = window(grid, 1, 0, 6, 1);
        int goal = patch.index(6, 0);

        DirectTogo found = DirectTogo.nearest(patch, new int[] {goal}, wanted(patch, Cell.of(1, 0)), new long[] {1, 0, 1, 0});

        assertThat(found.cells()).containsExactly(patch.index(1, 0));
        assertThat(found.amount()).isEqualTo(5);
        assertThat(found.fenced()).isFalse();
    }

    /** Difficult ground counts double where it is stepped onto, and every wanted cell equally near is handed back. */
    @Test
    void theSearchCountsWhatEachStepCostsAndFindsEveryCellEquallyNear() {
        Grid grid = Grid.builder(6, 3).difficult(Cell.of(3, 0)).difficult(Cell.of(3, 1)).difficult(Cell.of(3, 2)).build();
        Patch patch = window(grid, 0, 0, 6, 3);
        int[] goals = {patch.index(5, 1)};
        boolean[] wanted = wanted(patch, Cell.of(1, 0), Cell.of(1, 1), Cell.of(1, 2), Cell.of(0, 1));

        DirectTogo found = DirectTogo.nearest(patch, goals, wanted, new long[] {0, 0, 1, 2});

        // from column 1: onto column 2, the difficult column 3 for two, column 4, the goal
        assertThat(found.cells()).containsExactlyInAnyOrder(patch.index(1, 0), patch.index(1, 1), patch.index(1, 2));
        assertThat(found.amount()).isEqualTo(5);
        assertThat(found.fenced()).isFalse();
    }

    /** A way that could run round the outside of the window is owned up to. */
    @Test
    void theSearchSaysWhenItStoodBesideGroundTheWindowCutOff() {
        Grid grid = Grid.builder(7, 3).wall(Cell.of(3, 1)).build();
        Patch patch = window(grid, 0, 1, 7, 1);

        DirectTogo found = DirectTogo.nearest(
                patch, new int[] {patch.index(6, 1)}, wanted(patch, Cell.of(0, 1)), new long[] {0, 1, 0, 1});

        assertThat(found.cells()).isEmpty();
        assertThat(found.fenced()).isTrue();
    }

    // ---- the straight walk ---------------------------------------------------------------------------

    /** On open ground a straight walk leads from every cell of the rectangle's near edge, four steps from a goal. */
    @Test
    void onOpenGroundAStraightWalkLeadsFromEveryCellOfTheNearEdge() {
        Grid grid = Grid.open(8, 3);
        Patch patch = window(grid, 0, 0, 8, 3);
        int[] goals = {patch.index(6, 0), patch.index(6, 1), patch.index(6, 2)};

        StraightTogo found = StraightTogo.nearest(patch, goals, (x, y) -> true, new long[] {0, 0, 2, 2}, Cell.of(7, 1), 1);

        assertThat(found.found()).isTrue();
        assertThat(found.cells()).containsExactlyInAnyOrder(patch.index(2, 0), patch.index(2, 1), patch.index(2, 2));
        assertThat(found.amount()).isEqualTo(4);
    }

    /** Only the cells asked about are handed back, and only those a straight walk leads from: not through a wall. */
    @Test
    void aStraightWalkLeadsOnlyFromTheWantedCellsThatHaveOne() {
        Grid grid = Grid.builder(8, 3).wall(Cell.of(3, 0)).wall(Cell.of(3, 1)).build();
        Patch patch = window(grid, 0, 0, 8, 3);
        int[] goals = {patch.index(6, 0), patch.index(6, 1), patch.index(6, 2)};

        StraightTogo found =
                StraightTogo.nearest(patch, goals, (x, y) -> y != 2, new long[] {0, 0, 2, 2}, Cell.of(7, 1), 1);

        // Both cells a step nearer the target than the top cell of the edge are walls. From the middle cell the way
        // leads over the bottom row, and the bottom cell of the edge was not asked about.
        assertThat(found.found()).isTrue();
        assertThat(found.cells()).containsExactly(patch.index(2, 1));
        assertThat(found.amount()).isEqualTo(4);
    }

    /** Difficult ground costs two, so a walk over it is not straight, and the answer is left to the other search. */
    @Test
    void noStraightWalkLeadsOverDifficultGround() {
        Grid grid = Grid.builder(8, 1).difficult(Cell.of(4, 0)).build();
        Patch patch = window(grid, 0, 0, 8, 1);

        StraightTogo found =
                StraightTogo.nearest(patch, new int[] {patch.index(6, 0)}, (x, y) -> true, new long[] {0, 0, 1, 0}, Cell.of(7, 0), 1);

        assertThat(found.found()).isFalse();
    }

    /**
     * A window of two rows, with the grid going on above it. A straight walk leads from the wanted cell along the
     * lower row, but one of the cells a step nearer lies on the ground the window cut off, and it was looked at
     * first: the search cannot vouch for what it did not see, and says it has not found the answer.
     */
    @Test
    void aStraightWalkThatCouldHaveLeftTheWindowIsNotTrusted() {
        Grid grid = Grid.builder(8, 3).wall(Cell.of(2, 1)).build();
        Patch patch = window(grid, 0, 1, 8, 2);
        int[] goals = {patch.index(6, 1), patch.index(6, 2)};

        StraightTogo found = StraightTogo.nearest(patch, goals, (x, y) -> true, new long[] {1, 1, 1, 2}, Cell.of(7, 1), 1);

        assertThat(found.cells()).contains(patch.index(1, 1));
        assertThat(found.found()).isFalse();
    }

    /** A rectangle that reaches into the target's range has cells no walk is needed from: nothing to ask. */
    @Test
    void nothingIsAskedWhenTheRectangleReachesTheRange() {
        Grid grid = Grid.open(8, 1);
        Patch patch = window(grid, 0, 0, 8, 1);

        StraightTogo found =
                StraightTogo.nearest(patch, new int[] {patch.index(6, 0)}, (x, y) -> true, new long[] {0, 0, 6, 0}, Cell.of(7, 0), 1);

        assertThat(found.found()).isFalse();
        assertThat(found.cells()).isEmpty();
    }
}
