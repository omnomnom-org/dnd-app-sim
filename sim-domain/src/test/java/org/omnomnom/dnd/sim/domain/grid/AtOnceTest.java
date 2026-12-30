package org.omnomnom.dnd.sim.domain.grid;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * What can be won at one time ({@link AtOnce}), against a search of its own that tries every aim and knows no more of a shape than which
 * cells it covers. An answer of no that the search disproves would lose an aim, so it is compared cell by cell.
 */
class AtOnceTest {

    private static final int FT = GridMath.DEFAULT_CELL_FT;
    private static final Cell FROM = new Cell(0, 0);
    /** Far enough off that the cells on the edge of a square this wide are all the ways to point a cone or a line at anything near. */
    private static final int FAR = 100;
    private static final int FIELDS = 400;

    /** The aims that are all there are for those within {@code steps} of the creature. */
    private static List<Cell> aims(Area area, int steps) {
        if (area instanceof Area.Sphere sphere) {
            return GridMath.cellsWithin(FROM, (steps + sphere.radiusFt() / FT) * FT, FT);
        }
        return GridMath.cellsWithin(FROM, FAR * FT, FT).stream().filter(cell -> GridMath.stepDistance(FROM, cell) == FAR).toList();
    }

    private static boolean coversBoth(Area area, List<Cell> aims, Cell one, Cell other) {
        return aims.stream().anyMatch(aim -> area.covers(FROM, aim, one, FT) && area.covers(FROM, aim, other, FT));
    }

    static Stream<Area> exactForTwo() {
        return Stream.of(new Area.Cone(15), new Area.Cone(30), new Area.Sphere(5, 1000), new Area.Sphere(10, 1000), new Area.Emanation(15));
    }

    /** Two creatures can be covered together exactly when more than one of them may be won. */
    @ParameterizedTest
    @MethodSource("exactForTwo")
    void twoAreWonTogetherExactlyWhereSomeAimCoversBoth(Area area) {
        List<Cell> near = GridMath.cellsWithin(FROM, 7 * FT, FT);
        List<Cell> aims = aims(area, 7);
        double[] one = {1, 1};
        for (int i = 0; i < near.size(); i++) {
            for (int j = i; j < near.size(); j++) {
                Cell first = near.get(i);
                Cell second = near.get(j);
                boolean can = coversBoth(area, aims, first, second);
                assertThat(AtOnce.mayWinMore(area, FROM, FT, List.of(first, second), one, 1)).as("%s and %s", first, second).isEqualTo(can);
                assertThat(AtOnce.mayWinMore(area, FROM, FT, List.of(second, first), one, 1)).as("%s and %s", second, first).isEqualTo(can);
            }
        }
    }

    /** Creatures in a square about the caster, each worth something of its own, some of them less than nothing. */
    private record Field(List<Cell> cells, double[] worth) {

        static Field of(Random random, double least) {
            int side = 3 + random.nextInt(12);
            List<Cell> cells = new ArrayList<>();
            double[] worth = new double[1 + random.nextInt(12)];
            for (int i = 0; i < worth.length; i++) {
                cells.add(new Cell(random.nextInt(2 * side + 1) - side, random.nextInt(2 * side + 1) - side));
                worth[i] = least + random.nextDouble() * 60;
            }
            return new Field(cells, worth);
        }

        /** The most any of the aims wins, added up in order. */
        double most(Area area, List<Cell> aims) {
            double most = 0;
            for (Cell aim : aims) {
                double won = 0;
                for (int i = 0; i < worth.length; i++) {
                    won += area.covers(FROM, aim, cells.get(i), FT) ? worth[i] : 0;
                }
                most = Math.max(most, won);
            }
            return most;
        }

        boolean mayWinMore(Area area, double than) {
            return AtOnce.mayWinMore(area, FROM, FT, cells, worth, than);
        }
    }

    static Stream<Area> shapes() {
        return Stream.of(new Area.Sphere(5, 1000), new Area.Sphere(20, 1000), new Area.Cone(15), new Area.Cone(60), new Area.Line(30, 5),
                new Area.Line(100, 10));
    }

    /** Whatever some aim wins is allowed for, to the last bit: a little less than that may be beaten. */
    @ParameterizedTest
    @MethodSource("shapes")
    void noAimWinsMoreThanIsAllowedFor(Area area) {
        Random random = new Random(23);
        List<Cell> aims = aims(area, 15);
        for (int i = 0; i < FIELDS; i++) {
            Field field = Field.of(random, -20);
            double most = field.most(area, aims);
            if (most > 0) {
                assertThat(field.mayWinMore(area, Math.nextDown(most))).as("field %d, where %s can be won", i, most).isTrue();
            }
        }
    }

    static Stream<Area> squares() {
        return Stream.of(new Area.Sphere(5, 1000), new Area.Sphere(10, 1000), new Area.Sphere(20, 1000));
    }

    /** For a sphere no more is allowed for than some point wins, when nothing stands against it: a square a cell wider would be. */
    @ParameterizedTest
    @MethodSource("squares")
    void noMoreIsAllowedForThanASphereWins(Area area) {
        Random random = new Random(23);
        List<Cell> aims = aims(area, 15);
        for (int i = 0; i < FIELDS; i++) {
            Field field = Field.of(random, 1);
            assertThat(field.mayWinMore(area, field.most(area, aims))).as("field %d", i).isFalse();
        }
    }

    /** A single target is one, however many stand on its cell, and one within reach. */
    @Test
    void oneTargetIsWonAtATime() {
        Area one = new Area.Single(30);
        List<Cell> cells = List.of(new Cell(6, 0), new Cell(6, 0), new Cell(7, 0));
        double[] won = {4, 5, 9};
        assertThat(AtOnce.mayWinMore(one, FROM, FT, cells, won, 4.5)).isTrue();
        assertThat(AtOnce.mayWinMore(one, FROM, FT, cells, won, 5)).isFalse();
    }

    /** A placing that covers nobody wins nothing, which is more than a loss. */
    @Test
    void lessThanNothingIsAlwaysBeaten() {
        assertThat(AtOnce.mayWinMore(new Area.Sphere(5, 60), FROM, FT, List.of(new Cell(2, 0)), new double[] {-3}, -1)).isTrue();
        assertThat(AtOnce.mayWinMore(new Area.Sphere(5, 60), FROM, FT, List.of(new Cell(2, 0)), new double[] {-3}, 0)).isFalse();
    }

    static Stream<Area> placed() {
        return Stream.of(new Area.Sphere(20, 150), new Area.Sphere(10, 40), new Area.Cone(15), new Area.Cone(30), new Area.Line(60, 5),
                new Area.Line(100, 10));
    }

    /**
     * Where the search is left out, it would have found nothing better: on fields with walls, friends and the creature itself to lose,
     * with what the best aim at an opponent is worth as what there is to beat.
     */
    @ParameterizedTest
    @MethodSource("placed")
    void theSearchThatIsLeftOutFindsNothingBetter(Area area) {
        Random random = new Random(20);
        int left = 0;
        for (int i = 0; i < FIELDS; i++) {
            StakesTest.Field field = StakesTest.Field.of(random);
            List<StakesTest.Stood> opponents = field.all().stream().filter(one -> one.worth() > 0).toList();
            double atAnOpponent = field.atAnOpponent(area);
            double than = Math.max(atAnOpponent, 0);
            if (!AtOnce.mayWinMore(area, field.from(), FT, opponents.stream().map(StakesTest.Stood::cell).toList(),
                    opponents.stream().mapToDouble(StakesTest.Stood::worth).toArray(), than)) {
                assertThat(field.found(area)).as("field %d", i).isLessThanOrEqualTo(than);
                assertThat(field.most(area, false)).as("any aim on field %d", i).isLessThanOrEqualTo(than);
                left++;
            }
        }
        assertThat(left).as("fields on which it is left out").isPositive();
    }
}
