package org.omnomnom.dnd.sim.domain.grid;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * Pins {@link Zone#covers}: the cells a walk of at most as many steps as the reach has cells gets to from the centre
 * without stepping onto a wall, the centre itself left out. Battlefields are drawn as {@link Sketch} draws them, with
 * {@code C} for the centre. Every check is made twice: of the zone cell by cell, and of its {@link Zone#cover} worked
 * out once, which must answer the same.
 */
class ZoneTest {

    private static final int FT = GridMath.DEFAULT_CELL_FT;

    private static final Cell CENTRE = Cell.of(4, 3);

    private static final Grid OPEN = Grid.open(9, 7);

    /** The cells of the sketch drawn with {@code x} are exactly the cells the zone covers. */
    private static void assertCovers(int reachFt, String... rows) {
        Sketch sketch = Sketch.of(rows);
        Zone zone = new Zone(sketch.cell('C'), reachFt);
        Zone.Cover cover = zone.cover(sketch.grid());
        Set<Cell> covered = new HashSet<>();
        Set<Cell> coveredAtOnce = new HashSet<>();
        for (int y = -3; y < sketch.grid().height() + 3; y++) {
            for (int x = -3; x < sketch.grid().width() + 3; x++) {
                if (zone.covers(Cell.of(x, y), sketch.grid())) {
                    covered.add(Cell.of(x, y));
                }
                if (cover.covers(Cell.of(x, y))) {
                    coveredAtOnce.add(Cell.of(x, y));
                }
            }
        }
        assertThat(covered).containsExactlyInAnyOrderElementsOf(sketch.cells('x'));
        assertThat(coveredAtOnce).as("the cover worked out once").containsExactlyInAnyOrderElementsOf(sketch.cells('x'));
    }

    @Test
    void aReachOfFiveFeetCoversTheEightCellsRoundTheCentreAndNotTheCentre() {
        assertCovers(
                5,
                ".......",
                "..xxx..",
                "..xCx..",
                "..xxx..",
                ".......");
    }

    @Test
    void aReachOfTenFeetCoversTwoCellsOutDiagonalsIncluded() {
        assertCovers(
                10,
                ".......",
                ".xxxxx.",
                ".xxxxx.",
                ".xxCxx.",
                ".xxxxx.",
                ".xxxxx.",
                ".......");
    }

    @Test
    void aReachOfFiveFeetIsWhatItWasButForTheWallsThemselves() {
        assertCovers(
                5,
                ".....",
                ".x#x.",
                ".#Cx.",
                ".xxx.",
                ".....");
    }

    @Test
    void aReachOfTenFeetDoesNotCrossAWall() {
        assertCovers(
                10,
                ".......",
                ".......",
                "#######",
                ".xxCxx.",
                ".xxxxx.",
                ".xxxxx.",
                ".......");
    }

    @Test
    void aReachOfTenFeetGoesThroughADoorwayAndNoFartherThanTwoSteps() {
        assertCovers(
                10,
                ".......",
                "..xxx..",
                "###x###",
                ".xxCxx.",
                ".xxxxx.",
                ".xxxxx.");
    }

    @Test
    void aReachOfTenFeetGoesRoundTheEndOfAWallCuttingItsCorner() {
        assertCovers(
                10,
                "..xxxx.",
                "###xxx.",
                ".xxCxx.",
                ".xxxxx.",
                ".xxxxx.");
    }

    @Test
    void aReachOfFifteenFeetGetsRoundAWallOnlyAsFarAsItsThreeStepsGo() {
        assertCovers(
                15,
                ".........",
                ".x#####x.",
                ".xxxCxxx.",
                ".xxxxxxx.",
                ".xxxxxxx.",
                ".xxxxxxx.");
    }

    @Test
    void otherCreaturesAndDifficultGroundDoNotStopAReach() {
        assertCovers(
                10,
                ".......",
                ".xxxxx.",
                ".xxxxx.",
                ".xxCxx.",
                ".xxxxx.",
                ".xxxxx.",
                ".......");
        Sketch crowded = Sketch.of(
                ".......",
                ".~~~~~.",
                ".~ooo~.",
                ".~oCo~.",
                ".~ooo~.",
                ".~~~~~.",
                ".......");
        Zone zone = new Zone(crowded.cell('C'), 10);

        assertThat(crowded.cells('~')).isNotEmpty().allMatch(cell -> zone.covers(cell, crowded.grid()));
        assertThat(crowded.cells('o')).isNotEmpty().allMatch(cell -> zone.covers(cell, crowded.grid()));
    }

    @Test
    void aCentreOnAWallOrOffTheGridStillReachesTheGroundBesideIt() {
        Grid grid = Grid.builder(4, 3).wall(Cell.of(1, 1)).build();

        Zone onAWall = new Zone(Cell.of(1, 1), 5);
        Zone offTheGrid = new Zone(Cell.of(-1, 1), 10);

        assertThat(onAWall.covers(Cell.of(0, 0), grid)).isTrue();
        assertThat(onAWall.covers(Cell.of(2, 2), grid)).isTrue();
        assertThat(onAWall.covers(Cell.of(1, 1), grid)).isFalse();
        assertThat(offTheGrid.covers(Cell.of(0, 1), grid)).isTrue();
        assertThat(offTheGrid.covers(Cell.of(1, 0), grid)).isTrue();
        assertThat(offTheGrid.covers(Cell.of(1, 1), grid)).isFalse();
        assertThat(offTheGrid.covers(Cell.of(2, 1), grid)).isFalse();
        assertThat(offTheGrid.covers(Cell.of(-2, 1), grid)).isFalse();
    }

    @Test
    void aReachIsCountedInWholeCells() {
        assertThat(new Zone(CENTRE, 9).covers(Cell.of(6, 3), OPEN)).isFalse();
        assertThat(new Zone(CENTRE, 9).covers(Cell.of(5, 3), OPEN)).isTrue();
        Grid tenFootCells = Grid.builder(9, 7, 10).build();
        assertThat(new Zone(CENTRE, 10).covers(Cell.of(5, 3), tenFootCells)).isTrue();
        assertThat(new Zone(CENTRE, 10).covers(Cell.of(6, 3), tenFootCells)).isFalse();
        Grid fourFootCells = Grid.builder(9, 7, 4).build();
        assertThat(new Zone(CENTRE, 10).covers(Cell.of(6, 3), fourFootCells)).isTrue();
        assertThat(new Zone(CENTRE, 10).covers(Cell.of(7, 3), fourFootCells)).isFalse();
    }

    @Test
    void aReachOfLessThanOneCellCoversNothing() {
        for (int reach : new int[] {4, 0, -5}) {
            Zone zone = new Zone(CENTRE, reach);
            assertThat(GridMath.cellsWithin(CENTRE, 10))
                    .as("reach %d", reach)
                    .isNotEmpty()
                    .noneMatch(c -> zone.covers(c, OPEN));
        }
    }

    @Test
    void onOpenGroundItIsTheGridsOwnTestOfReachForEveryCellOfTheGrid() {
        for (int reach : new int[] {0, 5, 7, 10, 15, 1000}) {
            Zone zone = new Zone(CENTRE, reach);
            for (Cell cell : GridMath.cellsWithin(CENTRE, 30)) {
                assertThat(zone.covers(cell, OPEN))
                        .as("%s at reach %d", cell, reach)
                        .isEqualTo(OPEN.inBounds(cell) && GridMath.withinReach(CENTRE, cell, reach, FT));
            }
        }
    }

    /**
     * Brute force: on small grids with random walls, every walk of at most as many steps as the reach has cells is
     * walked from the centre, and the cells the walks step onto are the cells covered.
     */
    @Test
    void agreesWithEveryWalkOfItsLengthOnRandomGrids() {
        for (long seed = 1; seed <= 400; seed++) {
            Random random = new Random(seed);
            int cellFt = random.nextInt(4) == 0 ? 10 : 5;
            Grid.Builder terrain = Grid.builder(2 + random.nextInt(6), 2 + random.nextInt(6), cellFt);
            Grid shape = terrain.build();
            for (int y = 0; y < shape.height(); y++) {
                for (int x = 0; x < shape.width(); x++) {
                    if (random.nextInt(100) < 30) {
                        terrain.wall(Cell.of(x, y));
                    }
                }
            }
            Grid grid = terrain.build();
            Cell centre = Cell.of(random.nextInt(grid.width() + 2) - 1, random.nextInt(grid.height() + 2) - 1);
            int steps = random.nextInt(5);
            Zone zone = new Zone(centre, steps * cellFt + random.nextInt(cellFt));
            Set<Cell> walkedOnto = new HashSet<>();
            walk(grid, centre, steps, walkedOnto);
            walkedOnto.remove(centre);

            Zone.Cover cover = zone.cover(grid);
            List<Cell> covered = new ArrayList<>();
            List<Cell> coveredAtOnce = new ArrayList<>();
            for (int y = -2; y < grid.height() + 2; y++) {
                for (int x = -2; x < grid.width() + 2; x++) {
                    if (zone.covers(Cell.of(x, y), grid)) {
                        covered.add(Cell.of(x, y));
                    }
                    if (cover.covers(Cell.of(x, y))) {
                        coveredAtOnce.add(Cell.of(x, y));
                    }
                }
            }
            assertThat(covered).as("seed %d: %s on %s", seed, zone, grid).containsExactlyInAnyOrderElementsOf(walkedOnto);
            assertThat(coveredAtOnce)
                    .as("seed %d: the cover of %s worked out once", seed, zone)
                    .containsExactlyInAnyOrderElementsOf(walkedOnto);
        }
    }

    /**
     * A walk asks a threat's reach about every cell it steps from and onto, so the engine works a zone's cover out
     * once. The cover is the zone's own answer for every cell: here a reach of 10 ft that comes through a doorway.
     */
    @Test
    void aCoverWorkedOutOnceAnswersForEveryCellAsTheZoneDoes() {
        Sketch sketch = Sketch.of(
                ".......",
                "..xxx..",
                "###x###",
                ".xxCxx.",
                ".xxxxx.");
        Zone zone = new Zone(sketch.cell('C'), 10);

        Zone.Cover cover = zone.cover(sketch.grid());

        assertThat(sketch.cells('x')).isNotEmpty().allMatch(cover::covers);
        assertThat(cover.covers(sketch.cell('C'))).as("its own cell").isFalse();
        assertThat(cover.covers(Cell.of(1, 1))).as("two cells off, behind the wall").isFalse();
        assertThat(cover.covers(Cell.of(3, 0))).as("three steps off through the doorway").isFalse();
        assertThat(cover.covers(Cell.of(3, 2))).as("the doorway").isTrue();
        assertThat(cover.covers(Cell.of(2, 2))).as("a wall").isFalse();
        assertThat(cover.covers(Cell.of(3, 5))).as("off the grid").isFalse();
    }

    @Test
    void theCoverOfAReachOfLessThanOneCellOrOfACentreOffTheGridIsTheZonesToo() {
        Grid grid = Grid.builder(4, 3).wall(Cell.of(1, 1)).build();
        for (Zone zone : List.of(
                new Zone(CENTRE, 4), new Zone(CENTRE, 0), new Zone(CENTRE, -5), new Zone(Cell.of(1, 1), 5),
                new Zone(Cell.of(-1, 1), 10), new Zone(Cell.of(9, 9), 5), new Zone(Cell.of(0, 0), 1000))) {
            Zone.Cover cover = zone.cover(grid);
            for (Cell cell : GridMath.cellsWithin(Cell.of(1, 1), 20)) {
                assertThat(cover.covers(cell)).as("%s of %s", cell, zone).isEqualTo(zone.covers(cell, grid));
            }
        }
    }

    private static void walk(Grid grid, Cell from, int stepsLeft, Set<Cell> walkedOnto) {
        if (stepsLeft == 0) {
            return;
        }
        for (int dy = -1; dy <= 1; dy++) {
            for (int dx = -1; dx <= 1; dx++) {
                Cell to = Cell.of(from.x() + dx, from.y() + dy);
                if ((dx != 0 || dy != 0) && grid.isPassable(to)) {
                    walkedOnto.add(to);
                    walk(grid, to, stepsLeft - 1, walkedOnto);
                }
            }
        }
    }

    @Test
    void needsACentre() {
        assertThatThrownBy(() -> new Zone(null, 5)).isInstanceOf(NullPointerException.class);
    }
}
