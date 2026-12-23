package org.omnomnom.dnd.sim.domain.grid;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * Pins the shapes of {@link Area}: footprints drawn by hand, the counts along the axes, the edge of every inequality, and
 * the symmetries a shape must keep wherever the creature stands and whatever it aims at.
 *
 * <p>Pictures are drawn as the grid is stored, x growing to the right and y growing downwards: {@code O} is the creature's
 * cell, {@code @} the creature's cell when the area covers it, {@code #} a covered cell and {@code .} any other.
 */
class AreaTest {

    private static final int FT = GridMath.DEFAULT_CELL_FT;

    /** Where the creature stands in the hand-drawn cases: off zero and off the diagonal, so no coordinate is special. */
    private static final Cell ORIGIN = Cell.of(7, 4);

    /** How many cells past an area's reach the brute-force scans look, to catch a shape that leaks beyond it. */
    private static final int MARGIN = 3;

    private static final List<Cell> AXES = List.of(Cell.of(1, 0), Cell.of(0, 1), Cell.of(-1, 0), Cell.of(0, -1));

    private static final UnaryOperator<Cell> QUARTER_TURN = c -> Cell.of(-c.y(), c.x());

    private static final List<UnaryOperator<Cell>> MIRRORS =
            List.of(c -> Cell.of(c.x(), -c.y()), c -> Cell.of(-c.x(), c.y()), c -> Cell.of(c.y(), c.x()));

    /** The shapes that have a direction; the 10 ft and 20 ft lines are an even number of cells wide. */
    private static final List<Area> DIRECTED = List.of(
            new Area.Cone(15),
            new Area.Cone(30),
            new Area.Line(30, 5),
            new Area.Line(30, 10),
            new Area.Line(30, 15),
            new Area.Line(30, 20));

    private static final List<Area> AREAS = Stream.concat(
                    DIRECTED.stream(), Stream.of(new Area.Emanation(10), new Area.Sphere(10, 15), new Area.Single(20)))
            .toList();

    private static final List<Cell> ORIGINS = List.of(Cell.of(0, 0), ORIGIN, Cell.of(-3, 11));

    /** Every aim offset up to five cells away in each direction, the creature's own cell included. */
    private static final List<Cell> NEAR_AIMS = GridMath.cellsWithin(Cell.of(0, 0), 5 * FT);

    private static final List<Cell> AIMS = Stream.concat(
                    NEAR_AIMS.stream(), Stream.of(Cell.of(40, 17), Cell.of(-23, 60), Cell.of(1000, -999), Cell.of(0, -300)))
            .toList();

    // ---- cone ----------------------------------------------------------------------------------------

    @Test
    void aFifteenFootConeAlongAnAxisIsOneThenOneThenThreeCells() {
        Area cone = new Area.Cone(15);
        assertFootprint(cone, at(1, 0),
                "...#",
                "O###",
                "...#");
        assertFootprint(cone, at(-1, 0),
                "#...",
                "###O",
                "#...");
        assertFootprint(cone, at(0, 1),
                ".O.",
                ".#.",
                ".#.",
                "###");
        assertFootprint(cone, at(0, -1),
                "###",
                ".#.",
                ".#.",
                ".O.");
    }

    @Test
    void aThirtyFootConeWidensByTwoCellsEveryTenFeet() {
        assertFootprint(new Area.Cone(30), at(1, 0),
                ".....##",
                "...####",
                "O######",
                "...####",
                ".....##");
    }

    @Test
    void aConeOffTheAxesKeepsToCellsNearerTheAimThanHalfTheirDistance() {
        Area cone = new Area.Cone(15);
        assertFootprint(cone, at(1, 1),
                "O...",
                ".##.",
                ".###",
                "..##");
        // Aimed two across and one down, the cells straight across sit exactly on the cone's edge and stay out.
        assertFootprint(cone, at(2, 1),
                "O...",
                ".###",
                "..##",
                "...#");
        assertFootprint(cone, at(-1, -2),
                "###.",
                ".##.",
                "..#.",
                "...O");
    }

    @Test
    void aCellExactlyOnTheEdgeOfAConeIsOutsideIt() {
        Area cone = new Area.Cone(30);
        // Along +x the edge is |y| = x / 2: (2, 1) and (4, 2) lie on it, (3, 1) and (5, 2) just inside it.
        for (int side : new int[] {1, -1}) {
            assertThat(cone.covers(ORIGIN, at(1, 0), at(2, side), FT)).isFalse();
            assertThat(cone.covers(ORIGIN, at(1, 0), at(4, 2 * side), FT)).isFalse();
            assertThat(cone.covers(ORIGIN, at(1, 0), at(3, side), FT)).isTrue();
            assertThat(cone.covers(ORIGIN, at(1, 0), at(5, 2 * side), FT)).isTrue();
            assertThat(cone.covers(ORIGIN, at(0, -3), at(side, -2), FT)).isFalse();
            assertThat(cone.covers(ORIGIN, at(0, -3), at(side, -3), FT)).isTrue();
        }
    }

    @Test
    void aConeEndsAtItsLengthMeasuredTheGridsWay() {
        Area cone = new Area.Cone(15);
        assertThat(cone.covers(ORIGIN, at(1, 0), at(3, 0), FT)).isTrue();
        assertThat(cone.covers(ORIGIN, at(1, 0), at(4, 0), FT)).isFalse();
        // A diagonal step is 5 ft like any other, so the corner three across and three down is 15 ft away.
        assertThat(cone.covers(ORIGIN, at(1, 1), at(3, 3), FT)).isTrue();
        assertThat(cone.covers(ORIGIN, at(1, 1), at(4, 4), FT)).isFalse();
    }

    @Test
    void aConeNeverCoversItsOwnCellAndCannotBeAimedAtIt() {
        Area cone = new Area.Cone(15);
        assertThat(cone.canAim(ORIGIN, ORIGIN, FT)).isFalse();
        assertThat(cone.canAim(ORIGIN, at(1, 0), FT)).isTrue();
        assertThat(cone.canAim(ORIGIN, at(-400, 9), FT)).isTrue();
        assertThat(footprint(cone, ORIGIN, ORIGIN, FT)).isEmpty();
        for (Cell aim : NEAR_AIMS) {
            assertThat(cone.covers(ORIGIN, plus(ORIGIN, aim), ORIGIN, FT)).isFalse();
        }
    }

    // ---- line ----------------------------------------------------------------------------------------

    @Test
    void aFiveFootWideLineAlongAnAxisIsOneRowOfCells() {
        Area line = new Area.Line(30, 5);
        assertFootprint(line, at(1, 0), "O######");
        assertFootprint(line, at(-1, 0), "######O");
        assertFootprint(line, at(0, 1), "O", "#", "#", "#", "#", "#", "#");
        assertFootprint(line, at(0, -1), "#", "#", "#", "#", "#", "#", "O");
    }

    @Test
    void aFiveFootWideLineOffTheAxesTakesTheCellsWhoseCentresAreWithinHalfACell() {
        assertFootprint(new Area.Line(20, 5), at(1, 1),
                "O....",
                ".#...",
                "..#..",
                "...#.",
                "....#");
        assertFootprint(new Area.Line(20, 5), at(2, 1),
                "O#...",
                ".###.",
                "...##");
        assertFootprint(new Area.Line(30, 5), at(3, 1),
                "O#.....",
                "..###..",
                ".....##");
        assertFootprint(new Area.Line(20, 5), at(-1, -2),
                "#..",
                "##.",
                ".#.",
                ".##",
                "..O");
    }

    @Test
    void aTenFootWideLineTakesItsSecondRowOnTheSideAQuarterTurnFromTheAim() {
        Area line = new Area.Line(20, 10);
        assertFootprint(line, at(1, 0),
                "O####",
                ".####");
        assertFootprint(line, at(-1, 0),
                "####.",
                "####O");
        assertFootprint(line, at(0, 1),
                ".O",
                "##",
                "##",
                "##",
                "##");
        assertFootprint(line, at(0, -1),
                "##",
                "##",
                "##",
                "##",
                "O.");
    }

    @Test
    void aTenFootWideLineOffTheAxes() {
        Area line = new Area.Line(20, 10);
        // No cell centre is exactly a cell away from a diagonal, so there the band is the same on both sides.
        assertFootprint(line, at(1, 1),
                "O#...",
                "###..",
                ".###.",
                "..###",
                "...##");
        // Along (3, 4) cell centres can be exactly a cell away: one across and three down is, on the side that counts,
        // and so is two across and one down, on the side that does not.
        assertFootprint(line, at(3, 4),
                "O#...",
                "##...",
                ".##..",
                ".###.",
                "..###");
    }

    @Test
    void aCellExactlyHalfTheWidthFromTheAxisCountsOnOneSideOfAnEvenWidthOnly() {
        Cell aim = at(3, 4);
        Cell onTheCountedSide = at(1, 3);
        Cell onTheOtherSide = at(2, 1);
        assertThat(new Area.Line(25, 10).covers(ORIGIN, aim, onTheCountedSide, FT)).isTrue();
        assertThat(new Area.Line(25, 10).covers(ORIGIN, aim, onTheOtherSide, FT)).isFalse();
        assertThat(new Area.Line(25, 5).covers(ORIGIN, aim, onTheCountedSide, FT)).isFalse();
        assertThat(new Area.Line(25, 5).covers(ORIGIN, aim, onTheOtherSide, FT)).isFalse();
        assertThat(new Area.Line(25, 15).covers(ORIGIN, aim, onTheCountedSide, FT)).isTrue();
        assertThat(new Area.Line(25, 15).covers(ORIGIN, aim, onTheOtherSide, FT)).isTrue();
    }

    @Test
    void anEvenWidthLineCountsTheSameSideWhicheverWayItPoints() {
        // An aim whose length is a whole number of cells (5 or 13 here) has cell centres exactly one cell from its
        // axis. Each row names the one where cross is +5 or +13, which a 10 ft line counts, and the one where it is -5
        // or -13, which it does not: for (4, 3) and (1, 2) cross is 4*2 - 3*1 = 5, for (4, 3) and (3, 1) it is 4*1 - 3*3.
        record Edge(Cell aim, Cell counted, Cell notCounted) {}
        List<Edge> edges = List.of(
                new Edge(Cell.of(3, 4), Cell.of(1, 3), Cell.of(2, 1)),
                new Edge(Cell.of(4, 3), Cell.of(1, 2), Cell.of(3, 1)),
                new Edge(Cell.of(5, 12), Cell.of(1, 5), Cell.of(4, 7)),
                new Edge(Cell.of(12, 5), Cell.of(7, 4), Cell.of(5, 1)));
        Area oneWide = new Area.Line(40, 5);
        Area twoWide = new Area.Line(40, 10);
        Area threeWide = new Area.Line(40, 15);
        for (Edge edge : edges) {
            Cell aim = plus(ORIGIN, edge.aim());
            Cell counted = plus(ORIGIN, edge.counted());
            Cell notCounted = plus(ORIGIN, edge.notCounted());
            // A quarter turn carries the counted side round with the line, so the same holds in all four quadrants.
            for (int turn = 0; turn < 4; turn++) {
                String towards = "towards " + aim;
                assertThat(twoWide.covers(ORIGIN, aim, counted, FT)).as(towards).isTrue();
                assertThat(twoWide.covers(ORIGIN, aim, notCounted, FT)).as(towards).isFalse();
                assertThat(oneWide.covers(ORIGIN, aim, counted, FT)).as(towards).isFalse();
                assertThat(oneWide.covers(ORIGIN, aim, notCounted, FT)).as(towards).isFalse();
                assertThat(threeWide.covers(ORIGIN, aim, counted, FT)).as(towards).isTrue();
                assertThat(threeWide.covers(ORIGIN, aim, notCounted, FT)).as(towards).isTrue();
                aim = aboutTheOrigin(aim);
                counted = aboutTheOrigin(counted);
                notCounted = aboutTheOrigin(notCounted);
            }
        }
    }

    @Test
    void aLineIsExactlyItsWidthAcrossAlongBothAxesInBothDirections() {
        int length = 12;
        for (int w = 1; w <= 6; w++) {
            Area line = new Area.Line(length * FT, w * FT);
            for (Cell ahead : AXES) {
                // An odd width is centred on the axis; an even width has its extra row a quarter turn from the aim.
                Cell aside = QUARTER_TURN.apply(ahead);
                Set<Cell> expected = new HashSet<>();
                for (int i = 1; i <= length; i++) {
                    for (int j = -((w - 1) / 2); j <= w / 2; j++) {
                        expected.add(Cell.of(i * ahead.x() + j * aside.x(), i * ahead.y() + j * aside.y()));
                    }
                }
                assertThat(expected).hasSize(length * w);
                assertThat(offsets(line, ORIGIN, ahead)).as("%s towards %s", line, ahead).isEqualTo(expected);
            }
        }
    }

    @Test
    void anEvenWidthLineLiesBetweenTheOddWidthsEitherSideOfIt() {
        for (Cell origin : ORIGINS) {
            for (Cell aim : AIMS) {
                Set<Cell> one = offsets(new Area.Line(30, 5), origin, aim);
                Set<Cell> two = offsets(new Area.Line(30, 10), origin, aim);
                Set<Cell> three = offsets(new Area.Line(30, 15), origin, aim);
                Set<Cell> four = offsets(new Area.Line(30, 20), origin, aim);
                Set<Cell> five = offsets(new Area.Line(30, 25), origin, aim);
                assertThat(two).as("aim %s", aim).containsAll(one);
                assertThat(three).as("aim %s", aim).containsAll(two);
                assertThat(four).as("aim %s", aim).containsAll(three);
                assertThat(five).as("aim %s", aim).containsAll(four);
            }
        }
    }

    @Test
    void aLinesWidthIsCountedInWholeCellsAndIsAtLeastOne() {
        Cell aim = at(2, 1);
        List<Cell> oneWide = footprint(new Area.Line(30, 5), ORIGIN, aim, FT);
        List<Cell> twoWide = footprint(new Area.Line(30, 10), ORIGIN, aim, FT);
        assertThat(twoWide).hasSizeGreaterThan(oneWide.size());
        assertThat(footprint(new Area.Line(30, 1), ORIGIN, aim, FT)).isEqualTo(oneWide);
        assertThat(footprint(new Area.Line(30, 9), ORIGIN, aim, FT)).isEqualTo(oneWide);
        assertThat(footprint(new Area.Line(30, 14), ORIGIN, aim, FT)).isEqualTo(twoWide);
    }

    @Test
    void aLineWiderThanItIsLongIsCutOffAtItsLength() {
        assertFootprint(new Area.Line(5, 20), at(1, 0),
                ".#",
                "O#",
                ".#");
    }

    @Test
    void aLineHasNothingBesideOrBehindTheCreature() {
        for (Area line : List.of(new Area.Line(30, 5), new Area.Line(30, 10), new Area.Line(30, 15))) {
            assertThat(line.canAim(ORIGIN, ORIGIN, FT)).isFalse();
            assertThat(line.canAim(ORIGIN, at(0, -1), FT)).isTrue();
            assertThat(line.canAim(ORIGIN, at(250, 9), FT)).isTrue();
            assertThat(footprint(line, ORIGIN, ORIGIN, FT)).isEmpty();
            for (Cell aim : NEAR_AIMS) {
                assertThat(line.covers(ORIGIN, plus(ORIGIN, aim), ORIGIN, FT)).isFalse();
            }
            assertThat(offsets(line, ORIGIN, Cell.of(1, 0))).allMatch(v -> v.x() > 0);
            assertThat(offsets(line, ORIGIN, Cell.of(0, -1))).allMatch(v -> v.y() < 0);
        }
    }

    // ---- counts the rules give -----------------------------------------------------------------------

    @Test
    void conesAndLinesAlongAnAxisHaveTheCountsTheRulesGive() {
        for (Cell ahead : AXES) {
            for (int distance : new int[] {1, 7}) {
                Cell aim = times(ahead, distance);
                assertThat(offsets(new Area.Cone(15), ORIGIN, aim)).hasSize(5);
                assertThat(offsets(new Area.Cone(30), ORIGIN, aim)).hasSize(18);
                assertThat(offsets(new Area.Cone(60), ORIGIN, aim)).hasSize(72);
                assertThat(offsets(new Area.Line(60, 5), ORIGIN, aim)).hasSize(12);
                assertThat(offsets(new Area.Line(60, 10), ORIGIN, aim)).hasSize(24);
            }
        }
    }

    @Test
    void aConeCoversMoreCellsAlongADiagonalThanAlongAnAxis() {
        Area cone = new Area.Cone(60);
        assertThat(offsets(cone, ORIGIN, Cell.of(1, 0))).hasSize(72);
        for (Cell diagonal : List.of(Cell.of(1, 1), Cell.of(-1, 1), Cell.of(-1, -1), Cell.of(1, -1))) {
            assertThat(offsets(cone, ORIGIN, diagonal)).as("towards %s", diagonal).hasSize(100);
        }
    }

    // ---- emanation -----------------------------------------------------------------------------------

    @Test
    void anEmanationIsEverythingWithinItsRadiusButTheCreaturesOwnCell() {
        assertFootprint(new Area.Emanation(5), ORIGIN,
                "###",
                "#O#",
                "###");
        assertFootprint(new Area.Emanation(10), ORIGIN,
                "#####",
                "#####",
                "##O##",
                "#####",
                "#####");
    }

    @Test
    void anEmanationIgnoresTheAim() {
        Area emanation = new Area.Emanation(10);
        List<Cell> unaimed = footprint(emanation, ORIGIN, ORIGIN, FT);
        assertThat(unaimed).hasSize(24);
        for (Cell aim : AIMS) {
            assertThat(emanation.canAim(ORIGIN, plus(ORIGIN, aim), FT)).isTrue();
            assertThat(footprint(emanation, ORIGIN, plus(ORIGIN, aim), FT)).isEqualTo(unaimed);
        }
    }

    // ---- sphere --------------------------------------------------------------------------------------

    @Test
    void aSphereIsEverythingWithinItsRadiusOfThePointAimedAt() {
        Area sphere = new Area.Sphere(5, 30);
        assertFootprint(sphere, at(3, 1),
                "O.###",
                "..###",
                "..###");
        assertFootprint(new Area.Sphere(10, 30), at(-3, 0),
                "#####.",
                "#####.",
                "#####O",
                "#####.",
                "#####.");
    }

    @Test
    void aSphereCoversTheCreaturesOwnCellWhenThatIsWithinItsRadius() {
        Area sphere = new Area.Sphere(5, 30);
        assertFootprint(sphere, ORIGIN,
                "###",
                "#@#",
                "###");
        assertFootprint(sphere, at(1, 0),
                "###",
                "@##",
                "###");
    }

    @Test
    void aSphereCanBeCentredAnywhereWithinItsRangeAndNowhereElse() {
        Area sphere = new Area.Sphere(10, 15);
        assertThat(sphere.canAim(ORIGIN, ORIGIN, FT)).isTrue();
        assertThat(sphere.canAim(ORIGIN, at(3, 0), FT)).isTrue();
        assertThat(sphere.canAim(ORIGIN, at(-3, 3), FT)).isTrue();
        assertThat(sphere.canAim(ORIGIN, at(4, 0), FT)).isFalse();
        assertThat(sphere.canAim(ORIGIN, at(1, -4), FT)).isFalse();
        // A point out of range covers nothing, not even the cells near the creature that are within the radius of it.
        assertThat(sphere.covers(ORIGIN, at(4, 0), at(4, 0), FT)).isFalse();
        assertThat(sphere.covers(ORIGIN, at(4, 0), at(2, 0), FT)).isFalse();
        assertThat(footprint(sphere, ORIGIN, at(4, 0), FT)).isEmpty();
    }

    @Test
    void aSphereAtTheEdgeOfItsRangeReachesItsRadiusFurther() {
        Area sphere = new Area.Sphere(10, 15);
        assertThat(sphere.covers(ORIGIN, at(3, 0), at(5, 0), FT)).isTrue();
        assertThat(sphere.covers(ORIGIN, at(3, 0), at(5, 2), FT)).isTrue();
        assertThat(sphere.covers(ORIGIN, at(3, 0), at(6, 0), FT)).isFalse();
        assertThat(sphere.covers(ORIGIN, at(3, 0), at(1, 0), FT)).isTrue();
        assertThat(sphere.covers(ORIGIN, at(3, 0), ORIGIN, FT)).isFalse();
    }

    // ---- single --------------------------------------------------------------------------------------

    @Test
    void aSingleTargetIsTheCellAimedAtAndNothingElse() {
        Area single = new Area.Single(10);
        assertFootprint(single, at(2, -1),
                "..#",
                "O..");
        assertThat(footprint(single, ORIGIN, at(2, 2), FT)).containsExactly(at(2, 2));
    }

    @Test
    void aSingleTargetMustBeAnotherCellWithinRange() {
        Area single = new Area.Single(10);
        assertThat(single.canAim(ORIGIN, at(1, 0), FT)).isTrue();
        assertThat(single.canAim(ORIGIN, at(-2, 2), FT)).isTrue();
        assertThat(single.canAim(ORIGIN, at(3, 0), FT)).isFalse();
        assertThat(single.canAim(ORIGIN, ORIGIN, FT)).isFalse();
        assertThat(single.covers(ORIGIN, at(3, 0), at(3, 0), FT)).isFalse();
        assertThat(single.covers(ORIGIN, ORIGIN, ORIGIN, FT)).isFalse();
        assertThat(footprint(single, ORIGIN, at(3, 0), FT)).isEmpty();
        assertThat(footprint(single, ORIGIN, ORIGIN, FT)).isEmpty();
    }

    // ---- what holds for every shape, origin and aim ---------------------------------------------------

    @Test
    void theCellAimedAtIsCoveredWheneverItIsWithinTheLengthOrRange() {
        List<Area> notAimedAtOneself =
                List.of(new Area.Cone(20), new Area.Line(20, 5), new Area.Line(20, 10), new Area.Single(20));
        Area sphere = new Area.Sphere(10, 20);
        for (Cell origin : ORIGINS) {
            for (Cell offset : GridMath.cellsWithin(Cell.of(0, 0), 30)) {
                Cell aim = plus(origin, offset);
                boolean within = GridMath.distanceFt(origin, aim) <= 20;
                for (Area area : notAimedAtOneself) {
                    assertThat(area.covers(origin, aim, aim, FT))
                            .as("%s aimed at %s", area, offset)
                            .isEqualTo(within && !aim.equals(origin));
                }
                assertThat(sphere.covers(origin, aim, aim, FT)).as("%s aimed at %s", sphere, offset).isEqualTo(within);
            }
        }
    }

    @Test
    void onlyTheDirectionOfTheAimMattersToAConeOrALineNotItsDistance() {
        for (Area area : DIRECTED) {
            for (Cell origin : ORIGINS) {
                for (Cell aim : NEAR_AIMS) {
                    Set<Cell> nearby = offsets(area, origin, aim);
                    for (int farther : new int[] {2, 3, 10, 100_000}) {
                        assertThat(offsets(area, origin, times(aim, farther)))
                                .as("%s from %s towards %s, %s times as far", area, origin, aim, farther)
                                .isEqualTo(nearby);
                    }
                }
            }
        }
    }

    @Test
    void movingTheCreatureMovesTheFootprintWithIt() {
        forEachCase((area, origin, aim) -> assertThat(offsets(area, origin, aim))
                .as("%s from %s towards %s", area, origin, aim)
                .isEqualTo(offsets(area, Cell.of(0, 0), aim)));
    }

    @Test
    void aQuarterTurnOfTheCreatureAndTheAimTurnsTheFootprintWithThem() {
        forEachCase((area, origin, aim) -> assertThat(offsets(area, QUARTER_TURN.apply(origin), QUARTER_TURN.apply(aim)))
                .as("%s from %s towards %s", area, origin, aim)
                .isEqualTo(mapped(offsets(area, origin, aim), QUARTER_TURN)));
    }

    @Test
    void mirroringTheCreatureAndTheAimMirrorsEveryShapeButAnEvenWidthLine() {
        forEachCase((area, origin, aim) -> {
            if (isEvenWidthLine(area)) {
                return;
            }
            for (UnaryOperator<Cell> mirror : MIRRORS) {
                assertThat(offsets(area, mirror.apply(origin), mirror.apply(aim)))
                        .as("%s from %s towards %s", area, origin, aim)
                        .isEqualTo(mapped(offsets(area, origin, aim), mirror));
            }
        });
    }

    @Test
    void mirroringAnEvenWidthLineMovesItsExtraRowToTheOtherSide() {
        Area line = new Area.Line(20, 10);
        UnaryOperator<Cell> upsideDown = MIRRORS.get(0);
        Set<Cell> east = offsets(line, ORIGIN, Cell.of(1, 0));
        assertThat(east).contains(Cell.of(1, 1)).doesNotContain(Cell.of(1, -1));
        assertThat(mapped(east, upsideDown)).contains(Cell.of(1, -1)).doesNotContain(Cell.of(1, 1));
        assertThat(offsets(line, upsideDown.apply(ORIGIN), Cell.of(1, 0))).isEqualTo(east);
    }

    @Test
    void nothingBeyondTheReachIsEverCovered() {
        forEachCase((area, origin, aim) -> {
            assertThat(offsets(area, origin, aim))
                    .as("%s from %s towards %s", area, origin, aim)
                    .allMatch(v -> GridMath.distanceFt(Cell.of(0, 0), v) <= area.reachFt());
            // Nor around the cell aimed at, however far beyond the scan that is.
            for (Cell nearTheAim : GridMath.cellsWithin(plus(origin, aim), 2 * FT)) {
                if (GridMath.distanceFt(origin, nearTheAim) > area.reachFt()) {
                    assertThat(area.covers(origin, plus(origin, aim), nearTheAim, FT))
                            .as("%s from %s towards %s covers %s", area, origin, aim, nearTheAim)
                            .isFalse();
                }
            }
        });
    }

    @Test
    void anAimThatIsNotAllowedCoversNothing() {
        List<Area> refused = new ArrayList<>();
        forEachCase((area, origin, aim) -> {
            if (!area.canAim(origin, plus(origin, aim), FT)) {
                refused.add(area);
                assertThat(offsets(area, origin, aim)).as("%s from %s towards %s", area, origin, aim).isEmpty();
            }
        });
        // Every shape but the emanation refuses some aim in the cases, so none of them passes for want of trying.
        assertThat(new HashSet<>(refused)).hasSize(AREAS.size() - 1);
    }

    @Test
    void theReachIsTheFarthestACoveredCellCanBe() {
        assertThat(new Area.Cone(60).reachFt()).isEqualTo(60);
        assertThat(new Area.Line(90, 10).reachFt()).isEqualTo(90);
        assertThat(new Area.Emanation(20).reachFt()).isEqualTo(20);
        assertThat(new Area.Sphere(20, 90).reachFt()).isEqualTo(110);
        assertThat(new Area.Single(120).reachFt()).isEqualTo(120);
        // Each shape does cover a cell that far away.
        assertThat(new Area.Cone(60).covers(ORIGIN, at(1, 0), at(12, 0), FT)).isTrue();
        assertThat(new Area.Line(90, 10).covers(ORIGIN, at(0, 1), at(0, 18), FT)).isTrue();
        assertThat(new Area.Emanation(20).covers(ORIGIN, ORIGIN, at(-4, 4), FT)).isTrue();
        assertThat(new Area.Sphere(20, 90).covers(ORIGIN, at(18, 0), at(22, 0), FT)).isTrue();
        assertThat(new Area.Single(120).covers(ORIGIN, at(0, -24), at(0, -24), FT)).isTrue();
    }

    @Test
    void aSpheresReachStopsAtTheLargestIntInsteadOfWrapping() {
        int max = Integer.MAX_VALUE;
        assertThat(new Area.Sphere(1, max - 2).reachFt()).isEqualTo(max - 1);
        assertThat(new Area.Sphere(1, max - 1).reachFt()).isEqualTo(max);
        assertThat(new Area.Sphere(1, max).reachFt()).isEqualTo(max);
        assertThat(new Area.Sphere(max, 1).reachFt()).isEqualTo(max);
        assertThat(new Area.Sphere(2_000_000_000, 2_000_000_000).reachFt()).isEqualTo(max);
        assertThat(new Area.Sphere(max, max).reachFt()).isEqualTo(max);
    }

    @Test
    void theAimedReachIsHowFarATargetCanBeWhenTheAreaIsAimedAtIt() {
        assertThat(new Area.Cone(60).aimedReachFt()).isEqualTo(60);
        assertThat(new Area.Line(90, 10).aimedReachFt()).isEqualTo(90);
        assertThat(new Area.Emanation(20).aimedReachFt()).isEqualTo(20);
        assertThat(new Area.Sphere(20, 90).aimedReachFt()).isEqualTo(90);
        assertThat(new Area.Single(120).aimedReachFt()).isEqualTo(120);
        for (Area area : AREAS) {
            assertThat(area.aimedReachFt()).as("%s", area).isLessThanOrEqualTo(area.reachFt());
        }
    }

    @Test
    void aSphereCoversATargetBeyondItsAimedReachOnlyWhenAimedShortOfIt() {
        Area sphere = new Area.Sphere(20, 90);
        Cell target = at(20, 0);
        assertThat(GridMath.distanceFt(ORIGIN, target)).isBetween(sphere.aimedReachFt() + FT, sphere.reachFt());
        assertThat(sphere.covers(ORIGIN, target, target, FT)).isFalse();
        assertThat(sphere.covers(ORIGIN, at(18, 0), target, FT)).isTrue();
    }

    @Test
    void aTargetExactlyAtTheAimedReachIsCoveredWhenAimedAtAndOneSquareFartherIsNot() {
        for (Area area : AREAS) {
            int steps = area.aimedReachFt() / FT;
            assertThat(steps * FT).as("%s is a whole number of cells", area).isEqualTo(area.aimedReachFt());
            for (Cell origin : ORIGINS) {
                // Every cell of the square ring at the aimed reach, and of the ring one square beyond it.
                for (Cell offset : GridMath.cellsWithin(Cell.of(0, 0), (steps + 1) * FT)) {
                    int away = GridMath.stepDistance(Cell.of(0, 0), offset);
                    if (away >= steps) {
                        Cell target = plus(origin, offset);
                        assertThat(area.covers(origin, target, target, FT))
                                .as("%s from %s aimed at a target at %s", area, origin, offset)
                                .isEqualTo(away == steps);
                    }
                }
            }
        }
    }

    // ---- listing the cells ---------------------------------------------------------------------------

    @Test
    void cellsListsTheFootprintRowByRow() {
        assertThat(Area.cells(new Area.Cone(15), ORIGIN, at(1, 0), FT))
                .containsExactly(at(3, -1), at(1, 0), at(2, 0), at(3, 0), at(3, 1));
        assertThat(Area.cells(new Area.Line(10, 10), ORIGIN, at(0, -1), FT))
                .containsExactly(at(0, -2), at(1, -2), at(0, -1), at(1, -1));
        assertThat(Area.cells(new Area.Sphere(5, 10), ORIGIN, at(-2, 2), FT))
                .containsExactly(
                        at(-3, 1), at(-2, 1), at(-1, 1), at(-3, 2), at(-2, 2), at(-1, 2), at(-3, 3), at(-2, 3), at(-1, 3));
        assertThat(Area.cells(new Area.Single(10), ORIGIN, at(2, 2), FT)).containsExactly(at(2, 2));
        assertThat(Area.cells(new Area.Single(10), ORIGIN, at(3, 3), FT)).isEmpty();
    }

    @Test
    void cellsListsExactlyWhatCoversAccepts() {
        forEachCase((area, origin, aim) -> assertThat(Area.cells(area, origin, plus(origin, aim), FT))
                .as("%s from %s towards %s", area, origin, aim)
                .containsExactlyElementsOf(footprint(area, origin, plus(origin, aim), FT)));
    }

    @Test
    void cellsCannotBeModified() {
        List<Cell> covered = Area.cells(new Area.Cone(15), ORIGIN, at(1, 0), FT);
        List<Cell> nothing = Area.cells(new Area.Cone(15), ORIGIN, ORIGIN, FT);
        assertThat(covered).hasSize(5);
        assertThat(nothing).isEmpty();
        Cell another = at(9, 9);
        assertThatThrownBy(() -> covered.add(another)).isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> covered.set(0, another)).isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> covered.remove(0)).isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(covered::clear).isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> nothing.add(another)).isInstanceOf(UnsupportedOperationException.class);
        assertThat(covered).hasSize(5);
    }

    // ---- cell size, sizes and big numbers ------------------------------------------------------------

    @Test
    void sizesAreMeasuredInCellsOfTheGivenSize() {
        Set<Cell> fifteenFootCone = relativeTo(drawn(
                "...#",
                "O###",
                "...#"), ORIGIN);
        assertThat(relativeTo(footprint(new Area.Cone(30), ORIGIN, at(1, 0), 10), ORIGIN)).isEqualTo(fifteenFootCone);
        assertThat(relativeTo(footprint(new Area.Cone(3), ORIGIN, at(1, 0), 1), ORIGIN)).isEqualTo(fifteenFootCone);
        // On 10 ft cells a 10 ft wide line is one cell wide and a 60 ft one six cells long.
        assertThat(footprint(new Area.Line(60, 10), ORIGIN, at(1, 0), 10))
                .containsExactly(at(1, 0), at(2, 0), at(3, 0), at(4, 0), at(5, 0), at(6, 0));
        assertThat(footprint(new Area.Emanation(10), ORIGIN, ORIGIN, 10)).hasSize(8);
        assertThat(new Area.Sphere(10, 20).canAim(ORIGIN, at(2, 0), 10)).isTrue();
        assertThat(new Area.Sphere(10, 20).canAim(ORIGIN, at(3, 0), 10)).isFalse();
        assertThat(footprint(new Area.Sphere(10, 20), ORIGIN, at(2, 0), 10)).hasSize(9);
        assertThat(new Area.Single(20).canAim(ORIGIN, at(2, 2), 10)).isTrue();
        assertThat(new Area.Single(20).canAim(ORIGIN, at(3, 0), 10)).isFalse();
    }

    @Test
    void cellsListsTheFootprintOnCellsOfAnySize() {
        for (Area area : AREAS) {
            for (int cellFt : new int[] {1, 10}) {
                Cell aim = at(2, 1);
                assertThat(Area.cells(area, ORIGIN, aim, cellFt))
                        .as("%s on %s ft cells", area, cellFt)
                        .containsExactlyElementsOf(footprint(area, ORIGIN, aim, cellFt));
            }
        }
        assertThat(Area.cells(new Area.Cone(3), ORIGIN, at(1, 0), 1))
                .containsExactly(at(3, -1), at(1, 0), at(2, 0), at(3, 0), at(3, 1));
    }

    @Test
    void theLargestShapesInTheSeedReachTheirFullSize() {
        // A 150 ft cone is 30 cells long and, at its far end, 29 wide.
        Area cone = new Area.Cone(150);
        assertThat(cone.covers(ORIGIN, at(1, 0), at(30, 0), FT)).isTrue();
        assertThat(cone.covers(ORIGIN, at(1, 0), at(31, 0), FT)).isFalse();
        assertThat(cone.covers(ORIGIN, at(1, 0), at(30, -14), FT)).isTrue();
        assertThat(cone.covers(ORIGIN, at(1, 0), at(30, -15), FT)).isFalse();
        // A 500 ft emanation is 100 cells in every direction, diagonals included.
        Area emanation = new Area.Emanation(500);
        assertThat(emanation.covers(ORIGIN, ORIGIN, at(100, 0), FT)).isTrue();
        assertThat(emanation.covers(ORIGIN, ORIGIN, at(101, 0), FT)).isFalse();
        assertThat(emanation.covers(ORIGIN, ORIGIN, at(-100, 100), FT)).isTrue();
        assertThat(emanation.covers(ORIGIN, ORIGIN, at(-100, 101), FT)).isFalse();
        // A single target can be 600 ft, 120 cells, away.
        Area single = new Area.Single(600);
        assertThat(single.covers(ORIGIN, at(0, 120), at(0, 120), FT)).isTrue();
        assertThat(single.covers(ORIGIN, at(0, 121), at(0, 121), FT)).isFalse();
        assertThat(single.covers(ORIGIN, at(120, -120), at(120, -120), FT)).isTrue();
        // A 120 ft by 10 ft line is 24 cells long and two wide to its end.
        Area line = new Area.Line(120, 10);
        assertThat(line.covers(ORIGIN, at(-1, 0), at(-24, 0), FT)).isTrue();
        assertThat(line.covers(ORIGIN, at(-1, 0), at(-24, -1), FT)).isTrue();
        assertThat(line.covers(ORIGIN, at(-1, 0), at(-25, 0), FT)).isFalse();
        assertThat(line.covers(ORIGIN, at(-1, 0), at(-25, -1), FT)).isFalse();
    }

    @Test
    void aSizeThatIsNotAWholeNumberOfCellsReachesOnlyTheWholeCells() {
        List<Cell> fifteen = footprint(new Area.Cone(15), ORIGIN, at(2, 1), FT);
        assertThat(footprint(new Area.Cone(19), ORIGIN, at(2, 1), FT)).isEqualTo(fifteen);
        assertThat(footprint(new Area.Cone(20), ORIGIN, at(2, 1), FT)).hasSizeGreaterThan(fifteen.size());
        assertThat(footprint(new Area.Emanation(9), ORIGIN, ORIGIN, FT)).hasSize(8);
    }

    @Test
    void sizesMustBePositive() {
        for (int size : new int[] {0, -5}) {
            assertThatThrownBy(() -> new Area.Cone(size)).isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> new Area.Line(size, 5)).isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> new Area.Line(30, size)).isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> new Area.Emanation(size)).isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> new Area.Sphere(size, 30)).isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> new Area.Sphere(10, size)).isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> new Area.Single(size)).isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Test
    void anyPositiveSizeIsAccepted() {
        assertThat(new Area.Cone(1).reachFt()).isEqualTo(1);
        assertThat(new Area.Line(1, 1).reachFt()).isEqualTo(1);
        assertThat(new Area.Line(7, 500).widthFt()).isEqualTo(500);
        assertThat(new Area.Emanation(1).reachFt()).isEqualTo(1);
        assertThat(new Area.Sphere(1, 1).reachFt()).isEqualTo(2);
        assertThat(new Area.Single(1).reachFt()).isEqualTo(1);
    }

    @Test
    void aConeKeepsItsShapeWhenTheAimIsAsFarAwayAsACoordinateCanBe() {
        Area cone = new Area.Cone(15);
        int far = 2_000_000_000;
        // From one corner of the coordinates towards the others: the offsets to the aim do not fit an int.
        Cell corner = Cell.of(-far, -far);
        assertThat(relativeTo(footprint(cone, corner, Cell.of(far, -far), FT), corner))
                .isEqualTo(relativeTo(drawn(
                        "...#",
                        "O###",
                        "...#"), ORIGIN));
        assertThat(relativeTo(footprint(cone, corner, Cell.of(-far, far), FT), corner))
                .isEqualTo(relativeTo(drawn(
                        ".O.",
                        ".#.",
                        ".#.",
                        "###"), ORIGIN));
        assertThat(relativeTo(footprint(cone, corner, Cell.of(far, far), FT), corner))
                .isEqualTo(relativeTo(drawn(
                        "O...",
                        ".##.",
                        ".###",
                        "..##"), ORIGIN));
        assertThat(relativeTo(footprint(cone, corner, Cell.of(far, 0), FT), corner))
                .isEqualTo(relativeTo(drawn(
                        "O...",
                        ".###",
                        "..##",
                        "...#"), ORIGIN));
    }

    @Test
    void aLineIsExactForCellsTwentyFiveThousandSquaresApart() {
        int far = 25_000;
        // 25,000 cells long and 25,000 wide, along +x: its far end spans the rows from 12,499 above the axis to 12,500
        // below it. The products behind that answer are far too big for an int.
        Area line = new Area.Line(far * FT, far * FT);
        Cell aim = at(far, 0);
        assertThat(line.covers(ORIGIN, aim, at(far, -far / 2), FT)).isFalse();
        assertThat(line.covers(ORIGIN, aim, at(far, 1 - far / 2), FT)).isTrue();
        assertThat(line.covers(ORIGIN, aim, at(far, far / 2), FT)).isTrue();
        assertThat(line.covers(ORIGIN, aim, at(far, far / 2 + 1), FT)).isFalse();
        // A thin line towards one far corner does not cover a cell next to the opposite corner. That product is the
        // biggest the test can meet at this distance, within a factor of two of what a long holds.
        Area thin = new Area.Line(far * FT, FT);
        assertThat(thin.covers(ORIGIN, at(far, -far), at(far, far - 1), FT)).isFalse();
        assertThat(thin.covers(ORIGIN, at(far, -far), at(far, -far), FT)).isTrue();
    }

    // ---- helpers -------------------------------------------------------------------------------------

    private interface Case {
        void check(Area area, Cell origin, Cell aimOffset);
    }

    /** Runs a check for every shape, from every origin, towards every aim offset. */
    private static void forEachCase(Case check) {
        for (Area area : AREAS) {
            for (Cell origin : ORIGINS) {
                for (Cell aim : AIMS) {
                    check.check(area, origin, aim);
                }
            }
        }
    }

    private static void assertFootprint(Area area, Cell aim, String... picture) {
        assertThat(footprint(area, ORIGIN, aim, FT))
                .as("%s aimed at %s", area, aim)
                .containsExactlyElementsOf(drawn(picture));
    }

    /**
     * Every cell the area covers, found by asking {@code covers} about each cell out to {@link #MARGIN} cells past the
     * reach, row by row. It does not rely on {@link Area#cells}.
     */
    private static List<Cell> footprint(Area area, Cell origin, Cell aim, int cellFt) {
        int steps = area.reachFt() / cellFt + MARGIN;
        List<Cell> covered = new ArrayList<>();
        for (int dy = -steps; dy <= steps; dy++) {
            for (int dx = -steps; dx <= steps; dx++) {
                Cell cell = Cell.of(origin.x() + dx, origin.y() + dy);
                if (area.covers(origin, aim, cell, cellFt)) {
                    covered.add(cell);
                }
            }
        }
        return covered;
    }

    /** The footprint on 5 ft cells as offsets from the origin, the aim being an offset from the origin too. */
    private static Set<Cell> offsets(Area area, Cell origin, Cell aimOffset) {
        return relativeTo(footprint(area, origin, plus(origin, aimOffset), FT), origin);
    }

    private static Set<Cell> relativeTo(List<Cell> cells, Cell origin) {
        Set<Cell> out = new HashSet<>();
        for (Cell cell : cells) {
            out.add(Cell.of(cell.x() - origin.x(), cell.y() - origin.y()));
        }
        assertThat(out).hasSameSizeAs(cells);
        return out;
    }

    private static Set<Cell> mapped(Set<Cell> cells, UnaryOperator<Cell> transform) {
        Set<Cell> out = new HashSet<>();
        cells.forEach(cell -> out.add(transform.apply(cell)));
        return out;
    }

    /** The cells a picture marks as covered, row by row, with the picture's creature standing on {@link #ORIGIN}. */
    private static List<Cell> drawn(String... picture) {
        Cell creature = null;
        for (int y = 0; y < picture.length; y++) {
            int x = Math.max(picture[y].indexOf('O'), picture[y].indexOf('@'));
            if (x >= 0) {
                assertThat(creature).as("a picture has one creature").isNull();
                creature = Cell.of(x, y);
            }
        }
        assertThat(creature).as("a picture has one creature").isNotNull();
        List<Cell> covered = new ArrayList<>();
        for (int y = 0; y < picture.length; y++) {
            for (int x = 0; x < picture[y].length(); x++) {
                char mark = picture[y].charAt(x);
                assertThat(mark).as("mark in a picture").isIn('O', '@', '#', '.');
                if (mark == '#' || mark == '@') {
                    covered.add(at(x - creature.x(), y - creature.y()));
                }
            }
        }
        return covered;
    }

    /** The cell a quarter turn round {@link #ORIGIN} from the given one. */
    private static Cell aboutTheOrigin(Cell cell) {
        return plus(ORIGIN, QUARTER_TURN.apply(Cell.of(cell.x() - ORIGIN.x(), cell.y() - ORIGIN.y())));
    }

    private static boolean isEvenWidthLine(Area area) {
        return area instanceof Area.Line line && line.widthFt() / FT % 2 == 0;
    }

    private static Cell at(int dx, int dy) {
        return Cell.of(ORIGIN.x() + dx, ORIGIN.y() + dy);
    }

    private static Cell plus(Cell a, Cell b) {
        return Cell.of(a.x() + b.x(), a.y() + b.y());
    }

    private static Cell times(Cell c, int factor) {
        return Cell.of(c.x() * factor, c.y() * factor);
    }
}
