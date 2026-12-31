package org.omnomnom.dnd.sim.domain.grid;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Random;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * What an area is worth by where it is aimed, on fields drawn by hand and against a search of its own that knows no more of a shape than which
 * cells it covers. In the pictures {@code @} is the creature that aims, {@code E} an opponent worth 10, {@code F} a friend worth as much,
 * {@code X} a wall and {@code .} open ground.
 */
class StakesTest {

    private static final int FT = GridMath.DEFAULT_CELL_FT;
    private static final double WORTH = 10;
    private static final int FIELDS = 200;

    private record Drawn(Grid grid, Cell from, Stakes stakes) {

        double worth(Area area, Cell aim) {
            return stakes.won(area, from, aim, FT) - stakes.lost(area, from, aim, FT);
        }
    }

    private static Drawn draw(String... rows) {
        Grid.Builder grid = Grid.builder(rows[0].length(), rows.length);
        Stakes stakes = new Stakes();
        Cell from = null;
        for (int y = 0; y < rows.length; y++) {
            for (int x = 0; x < rows[y].length(); x++) {
                Cell cell = new Cell(x, y);
                switch (rows[y].charAt(x)) {
                    case '@' -> from = cell;
                    case 'E' -> stakes.gain(cell, WORTH);
                    case 'F' -> stakes.lose(cell, WORTH);
                    case 'X' -> grid.wall(cell);
                    default -> {
                        // An open cell with nobody in it.
                    }
                }
            }
        }
        return new Drawn(grid.build(), from, stakes);
    }

    // ---- by hand ---------------------------------------------------------------------------------

    /** Of all the points that catch both and not him the first, row by row. */
    @Test
    void aSphereIsPlacedPastTheFriend() {
        Drawn field = draw(
                "..........",
                "@...FE....",
                ".....E....",
                "..........");
        Area ball = new Area.Sphere(10, 60);
        assertThat(field.stakes().bestPoint(ball, field.from(), field.grid())).hasValue(new Cell(7, 0));
        assertThat(field.worth(ball, new Cell(7, 0))).isEqualTo(2 * WORTH);
        assertThat(field.worth(ball, new Cell(5, 1))).as("at the opponent himself").isEqualTo(WORTH);
    }

    @Test
    void noPointIsInAWallOrOutOfRange() {
        Area ball = new Area.Sphere(5, 20);
        Drawn walled = draw(
                "@...XXX.",
                "...FXEX.",
                "....XXX.");
        assertThat(walled.stakes().bestPoint(ball, walled.from(), walled.grid())).isEmpty();
        Drawn ajar = draw(
                "@...XXX.",
                "...FXE..",
                "....XXX.");
        assertThat(ajar.stakes().bestPoint(ball, ajar.from(), ajar.grid())).as("25 ft off, and 20 is its range").isEmpty();
        assertThat(ajar.stakes().bestPoint(new Area.Sphere(5, 25), ajar.from(), ajar.grid())).hasValue(new Cell(5, 1));
    }

    /** What it is worth to nobody is no point, and neither is one where as much is lost as won. */
    @Test
    void whereNothingIsWonThereIsNoPoint() {
        Drawn between = draw("@....FEF..");
        assertThat(between.worth(new Area.Sphere(10, 60), new Cell(8, 0))).isZero();
        assertThat(between.stakes().bestPoint(new Area.Sphere(10, 60), between.from(), between.grid())).isEmpty();
        Drawn nobody = draw("@.......");
        assertThat(nobody.stakes().bestPoint(new Area.Sphere(5, 60), nobody.from(), nobody.grid())).isEmpty();
    }

    /** It counts itself where it then stands, in a sphere; a cone and a line never cover it. */
    @Test
    void whatItWouldLoseItselfCountsWhereItStands() {
        Drawn field = draw("@.E.......");
        Area ball = new Area.Sphere(10, 60);
        field.stakes().loseOneself(2 * WORTH);
        assertThat(field.worth(ball, new Cell(2, 0))).isEqualTo(-WORTH);
        assertThat(field.stakes().lost(ball, new Cell(5, 0), new Cell(2, 0), FT)).as("from farther off").isZero();
        assertThat(field.stakes().bestPoint(ball, field.from(), field.grid())).hasValue(new Cell(3, 0));
        assertThat(field.worth(new Area.Cone(15), new Cell(2, 0))).isEqualTo(WORTH);
    }

    @Test
    void aConeIsTurnedPastTheFriend() {
        Drawn field = draw(
                "..........",
                "..........",
                "@..E......",
                "...F......",
                "..........");
        Area cone = new Area.Cone(30);
        Cell aim = field.stakes().bestPoint(cone, field.from(), field.grid()).orElseThrow();
        assertThat(field.worth(cone, new Cell(3, 2))).as("straight at the opponent").isZero();
        assertThat(field.worth(cone, aim)).isEqualTo(WORTH);
    }

    /** Whoever comes after the sixty-fourth counts as well: a crowd in rows of ten, and the last of them is a friend. */
    @Test
    void aCrowdIsCountedToTheLast() {
        Grid grid = Grid.open(40, 10);
        Stakes stakes = new Stakes();
        for (int i = 0; i < 99; i++) {
            stakes.gain(new Cell(20 + i / 10, i % 10), i < 90 ? 1 : 2);
        }
        stakes.lose(new Cell(29, 9), 100);
        Area ball = new Area.Sphere(20, 200);
        Cell from = new Cell(0, 5);
        Cell aim = stakes.bestPoint(ball, from, grid).orElseThrow();
        assertThat(aim).as("the ninth of its rows is left out for the friend's sake").isEqualTo(new Cell(25, 4));
        assertThat(stakes.won(ball, from, aim, FT) - stakes.lost(ball, from, aim, FT)).isEqualTo(90);
    }

    /** The ways are looked at once, and asked again when something else is at stake. */
    @Test
    void theSameWaysServeForOtherWorths() {
        Placings ways = Placings.of(new Area.Sphere(5, 100), new Cell(0, 0), Grid.open(20, 1), List.of(new Cell(5, 0), new Cell(12, 0)),
                List.of(new Cell(6, 0)));
        assertThat(ways.best(new double[] {3, 2, 9})).hasValue(new Cell(4, 0));
        assertThat(ways.best(new double[] {2, 3, 9})).hasValue(new Cell(11, 0));
        assertThat(ways.best(new double[] {0, 0, 9})).isEmpty();
    }

    static Stream<Area> withoutAPoint() {
        return Stream.of(new Area.Emanation(30), new Area.Single(60));
    }

    @ParameterizedTest
    @MethodSource("withoutAPoint")
    void anAreaAboutTheCreatureOrOneTargetHasNoPoint(Area area) {
        Drawn field = draw("@..E......");
        assertThat(field.stakes().bestPoint(area, field.from(), field.grid())).isEmpty();
    }

    // ---- against a full search -------------------------------------------------------------------

    record Stood(Cell cell, double worth) {}

    /** A field of up to 22 by 14 with walls, up to eight opponents and up to six friends, each worth its own amount. */
    record Field(Grid grid, Cell from, List<Stood> all, double own, Stakes stakes) {

        static Field of(Random random) {
            return of(random, 60);
        }

        /** The same, with worths of 1 up to {@code greatest}. */
        static Field of(Random random, int greatest) {
            int width = 12 + random.nextInt(11);
            int height = 8 + random.nextInt(7);
            Grid.Builder grid = Grid.builder(width, height);
            for (int i = random.nextInt(20); i > 0; i--) {
                grid.wall(cellOf(random, width, height));
            }
            List<Stood> all = new ArrayList<>();
            Stakes stakes = new Stakes();
            for (int i = 1 + random.nextInt(8); i > 0; i--) {
                Stood one = new Stood(cellOf(random, width, height), 1 + random.nextInt(greatest));
                stakes.gain(one.cell(), one.worth());
                all.add(one);
            }
            for (int i = random.nextInt(7); i > 0; i--) {
                Stood one = new Stood(cellOf(random, width, height), -1 - random.nextInt(greatest));
                stakes.lose(one.cell(), -one.worth());
                all.add(one);
            }
            double own = random.nextInt(3) * WORTH;
            stakes.loseOneself(own);
            return new Field(grid.build(), cellOf(random, width, height), all, own, stakes);
        }

        private static Cell cellOf(Random random, int width, int height) {
            return new Cell(random.nextInt(width), random.nextInt(height));
        }

        double worth(Area area, Cell aim) {
            double itself = area.covers(from, aim, from, FT) ? own : 0;
            return all.stream().filter(one -> area.covers(from, aim, one.cell(), FT)).mapToDouble(Stood::worth).sum() - itself;
        }

        /** What the best cell of a wide square is worth: past the edges of the field too when only the direction counts. */
        double most(Area area, boolean onTheField) {
            return GridMath.cellsWithin(from, 30 * FT, FT).stream()
                    .filter(aim -> !onTheField || grid.inBounds(aim) && !grid.isWall(aim))
                    .mapToDouble(aim -> worth(area, aim)).filter(worth -> worth > 0).max().orElse(0);
        }

        double atAnOpponent(Area area) {
            return all.stream().filter(one -> one.worth() > 0).mapToDouble(one -> worth(area, one.cell())).max().orElse(0);
        }

        double found(Area area) {
            return stakes.bestPoint(area, from, grid).map(aim -> worth(area, aim)).orElse(0.0);
        }
    }

    static Stream<Area.Sphere> spheres() {
        return Stream.of(new Area.Sphere(20, 150), new Area.Sphere(20, 40), new Area.Sphere(10, 60));
    }

    @ParameterizedTest
    @MethodSource("spheres")
    void noPointOfTheFieldIsBetterForASphere(Area.Sphere ball) {
        Random random = new Random(20);
        for (int i = 0; i < FIELDS; i++) {
            Field field = Field.of(random);
            assertThat(field.found(ball)).as("field %d", i).isEqualTo(field.most(ball, true));
            assertThat(field.stakes().bestPoint(ball, field.from(), field.grid())).as("field %d", i)
                    .matches(aim -> aim.isEmpty() || !field.grid().isWall(aim.get()) && ball.canAim(field.from(), aim.get(), FT));
        }
    }

    /** The ways there are, in the order in which the first of equals is taken. */
    private static List<Cell> waysInOrder(Area area, Field field) {
        if (area instanceof Area.Sphere sphere) {
            return GridMath.cellsWithin(field.from(), sphere.rangeFt(), FT).stream()
                    .filter(aim -> field.grid().inBounds(aim) && !field.grid().isWall(aim)).toList();
        }
        return GridMath.cellsWithin(field.from(), 5, 1).stream().filter(aim -> GridMath.stepDistance(field.from(), aim) == 5).toList();
    }

    static Stream<Area> placed() {
        return Stream.of(new Area.Sphere(20, 150), new Area.Sphere(10, 40), new Area.Sphere(5, 25), new Area.Cone(15), new Area.Cone(60),
                new Area.Line(100, 10));
    }

    /**
     * The very cell that a look at every way in turn finds, with few worths so that many are equal: what is left out of the look, and what
     * is not asked about the cells that cannot win, changes nothing.
     */
    @ParameterizedTest
    @MethodSource("placed")
    void thePointIsTheFirstOfTheBestOfAllWays(Area area) {
        Random random = new Random(23);
        for (int i = 0; i < FIELDS; i++) {
            Field field = Field.of(random, 3);
            Cell first = null;
            double most = 0;
            for (Cell aim : waysInOrder(area, field)) {
                double worth = field.worth(area, aim);
                if (worth > most) {
                    first = aim;
                    most = worth;
                }
            }
            assertThat(field.stakes().bestPoint(area, field.from(), field.grid())).as("field %d", i).isEqualTo(Optional.ofNullable(first));
        }
    }

    /** The walk's question: from any cell, towards anybody, against what was to be had where the creature stood. */
    @ParameterizedTest
    @MethodSource("placed")
    void whatIsMoreThanWasToBeHadIsToldExactlyAndTheRestIsNoMore(Area area) {
        Random random = new Random(31);
        for (int i = 0; i < FIELDS; i++) {
            Field field = Field.of(random, 3);
            Stakes stakes = field.stakes();
            double than = random.nextInt(6);
            for (Stood one : field.all()) {
                double worth = stakes.won(area, field.from(), one.cell(), FT) - stakes.lost(area, field.from(), one.cell(), FT);
                double told = stakes.worthIfMore(area, field.from(), one.cell(), FT, than);
                assertThat(told).as("field %d at %s", i, one.cell()).isEqualTo(worth > than ? worth : Math.min(told, than));
            }
        }
    }

    static Stream<Arguments> directed() {
        return Stream.of(Arguments.of(new Area.Cone(15), 0.95), Arguments.of(new Area.Cone(30), 0.95), Arguments.of(new Area.Cone(60), 0.95),
                Arguments.of(new Area.Line(60, 5), 0.9), Arguments.of(new Area.Line(100, 10), 0.9));
    }

    /**
     * Forty ways are not all there are: a narrow gap can lie between two of them. With the ways at the opponents themselves, which are looked at
     * before, they win all but a little of what every way together does: the narrower the area, the more is missed.
     */
    @ParameterizedTest
    @MethodSource("directed")
    void fortyWaysAreNearlyAsGoodAsAll(Area area, double share) {
        Random random = new Random(20);
        double found = 0;
        double most = 0;
        for (int i = 0; i < FIELDS; i++) {
            Field field = Field.of(random);
            double here = Math.max(field.found(area), field.atAnOpponent(area));
            double there = field.most(area, false);
            assertThat(here).as("field %d", i).isLessThanOrEqualTo(there);
            found += here;
            most += there;
        }
        assertThat(found / most).isGreaterThan(share);
    }
}
