package org.omnomnom.dnd.sim.domain.grid;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.Random;
import org.junit.jupiter.api.Test;
import org.omnomnom.dnd.sim.domain.scenario.MapLayout;
import org.omnomnom.dnd.sim.domain.scenario.Maps;

/**
 * The answers {@link Reachable} gives by heading for a target, compared with the answers it gives from the walks to
 * every cell ({@link Reachable#thorough}), which {@link ReachableTest} compares with a brute-force oracle. They must
 * be the same to the last cell of the route, for every question, on every battlefield.
 */
class DirectSearchTest {

    private static final RandomScene.Size SMALL = new RandomScene.Size(3, 5, 2, 6, 5);
    private static final RandomScene.Size SHORT_BUDGET = new RandomScene.Size(4, 7, 0, 2, 5);
    private static final RandomScene.Size LARGE = new RandomScene.Size(6, 14, 4, 12, 6);
    private static final RandomScene.Size LARGE_WITH_MANY_ZONES = new RandomScene.Size(6, 14, 4, 12, 80);
    private static final RandomScene.Size WIDE = new RandomScene.Size(18, 30, 4, 9, 8);

    /** One question on one battlefield, asked both ways. */
    private record Question(Passage passage, Cell start, int budgetFt, List<Zone> zones, Cell target, int rangeFt) {

        Reachable fresh() {
            return Reachable.from(passage, start, budgetFt, zones);
        }
    }

    /** How many questions were asked, and how many of them were answered without the walks to every cell. */
    private static final class Tally {

        private int asked;
        private int headed;

        void note(Reachable answered) {
            asked++;
            if (!answered.foundAll()) {
                headed++;
            }
        }
    }

    /**
     * Asks the three questions of a fresh search each, so that each is answered by heading for the target if it can
     * be, and compares the answers with those from the walks to every cell.
     */
    private static void assertSameAnswers(Question question, String scenario, Tally tally) {
        Reachable thorough = question.fresh().thorough();
        assertSameAnswers(question.fresh(), question.fresh(), question.fresh(), thorough, question, scenario, tally);
        int twice = 2 * Math.max(0, question.budgetFt()) + question.passage().grid().cellFt();
        Question dash = new Question(
                question.passage(), question.start(), twice, question.zones(), question.target(), question.rangeFt());
        assertSameAnswers(
                dash.fresh().within(question.budgetFt()),
                dash.fresh().within(question.budgetFt()),
                dash.fresh().within(question.budgetFt()),
                thorough,
                question,
                scenario + ", asked of a search with " + twice + " ft",
                tally);
    }

    private static void assertSameAnswers(
            Reachable first, Reachable second, Reachable third, Reachable thorough, Question question, String scenario, Tally tally) {
        Cell target = question.target();
        int rangeFt = question.rangeFt();
        String asking = scenario + ", target " + target + " at " + rangeFt + " ft, budget " + question.budgetFt() + " ft";
        assertThat(first.arrive(target, rangeFt)).as("%s: arrive", asking).isEqualTo(thorough.arrive(target, rangeFt));
        tally.note(first);
        assertThat(second.toward(target, rangeFt)).as("%s: toward", asking).isEqualTo(thorough.toward(target, rangeFt));
        tally.note(second);
        assertThat(third.towardWithoutExits(target, rangeFt))
                .as("%s: toward, leaving no zone", asking)
                .isEqualTo(thorough.towardWithoutExits(target, rangeFt));
        tally.note(third);
    }

    // ---- random battlefields -------------------------------------------------------------------------

    @Test
    void agreesWithTheWalksToEveryCellOnRandomBattlefields() {
        Tally tally = new Tally();
        for (long seed = 1; seed <= 4000; seed++) {
            RandomScene scene = sceneOf(seed);
            int cellFt = scene.passage().grid().cellFt();
            for (RandomScene.Aim aim : scene.aims()) {
                for (int budgetFt : List.of(scene.budgetFt(), scene.budgetFt() / 2, cellFt, cellFt - 1, 2 * cellFt + 1)) {
                    assertSameAnswers(
                            new Question(scene.passage(), scene.start(), budgetFt, scene.zones(), aim.target(), aim.rangeFt()),
                            scene.describe(seed),
                            tally);
                }
            }
        }

        assertThat(tally.headed)
                .as("of %s questions, those answered without the walks to every cell", tally.asked)
                .isGreaterThan(tally.asked * 9 / 10);
    }

    private static RandomScene sceneOf(long seed) {
        return switch ((int) (seed % 8)) {
            case 0 -> RandomScene.symmetric(seed);
            case 1 -> RandomScene.of(seed, SMALL);
            case 2 -> RandomScene.of(seed, SHORT_BUDGET);
            case 3 -> RandomScene.of(seed, LARGE_WITH_MANY_ZONES);
            case 4, 5 -> RandomScene.of(seed, WIDE);
            default -> RandomScene.of(seed, LARGE);
        };
    }

    // ---- the maps of the scenario library ------------------------------------------------------------

    /**
     * The three maps fights are run on, with the two sides scattered over them as a fight scatters them: each
     * creature in turn is the mover, its allies shared, its opponents blocked or, when down, slow to cross, and every
     * opponent that stands has a reach of 5 or 10 ft. It asks about every opponent, in melee and at range.
     */
    @Test
    void agreesWithTheWalksToEveryCellOnTheMapsOfTheScenarioLibrary() {
        Tally tally = new Tally();
        for (MapLayout map : Maps.all()) {
            for (long seed = 1; seed <= 120; seed++) {
                assertSameAnswersOn(map, seed, tally);
            }
        }

        assertThat(tally.headed)
                .as("of %s questions, those answered without the walks to every cell", tally.asked)
                .isGreaterThan(tally.asked * 9 / 10);
    }

    private static void assertSameAnswersOn(MapLayout map, long seed, Tally tally) {
        Random random = new Random(seed);
        Grid grid = map.grid();
        List<Cell> free = new ArrayList<>();
        for (int y = 0; y < grid.height(); y++) {
            for (int x = 0; x < grid.width(); x++) {
                if (grid.isPassable(Cell.of(x, y))) {
                    free.add(Cell.of(x, y));
                }
            }
        }
        Collections.shuffle(free, random);
        boolean opening = seed % 3 == 0;
        List<Cell> party = opening ? map.partyStarts() : free.subList(0, 1 + random.nextInt(6));
        List<Cell> enemies = opening ? map.enemyStarts() : free.subList(6, 7 + random.nextInt(24));
        Cell mover = party.get(random.nextInt(party.size()));
        Passage.Builder marks = Passage.builder(grid);
        List<Zone> zones = new ArrayList<>();
        party.stream().filter(cell -> !cell.equals(mover)).forEach(marks::shared);
        for (Cell enemy : enemies) {
            if (random.nextInt(8) == 0) {
                marks.sharedSlow(enemy);
            } else {
                marks.blocked(enemy);
                zones.add(new Zone(enemy, random.nextInt(6) == 0 ? 10 : 5));
            }
        }
        Passage passage = marks.build();
        String scenario = map.id() + ", seed " + seed + ", mover " + mover;
        for (Cell enemy : enemies) {
            for (int budgetFt : List.of(30, 60, 25, 5)) {
                int rangeFt = List.of(5, 5, 10, 30, 60).get(random.nextInt(5));
                assertSameAnswers(new Question(passage, mover, budgetFt, zones, enemy, rangeFt), scenario, tally);
            }
        }
    }

    // ---- hand-drawn: where heading for the target is easy to get wrong ---------------------------------

    private static final int SPEED = 30;

    /** The answer a fresh search gives by heading for the target, checked to have been given that way. */
    private static Approach headedToward(Reachable reachable, Cell target) {
        Approach approach = reachable.toward(target, 5);
        assertThat(reachable.foundAll()).as("the walks to every cell were found").isFalse();
        assertThat(approach).isEqualTo(reachable.thorough().toward(target, 5));
        return approach;
    }

    private static final String[] POCKET = {
        "........", //
        ".###o...", //
        ".1S....T", //
        "2###678.", //
        ".345....",
    };

    /**
     * The creature stands in a pocket that opens east, towards the target, onto the reach of an opponent, and west,
     * away from it. The walk that provokes nobody starts with a step away from the target and is twice as long as the
     * walk through the reach. With 40 ft it just fits, and is taken: fewer zones left comes before less movement.
     */
    @Test
    void theBestWalkFirstStepsAwayFromTheTargetToKeepOutOfAReach() {
        Sketch sketch = Sketch.of(POCKET);

        Approach approach = headedToward(sketch.reachable(40, sketch.zones('o', 5)), sketch.target());

        assertThat(approach).isEqualTo(new Approach(Optional.of(sketch.walk()), sketch.cell('8'), 40, 0, true));
    }

    /** One foot short of that walk, the walk through the reach is all that arrives, and it leaves the reach once. */
    @Test
    void theLongerWalkThatLeavesNoZoneIsNotTakenWhenItDoesNotFitTheBudget() {
        Sketch sketch = Sketch.of(POCKET);
        Cell start = sketch.start();
        Route through = new Route(List.of(start, Cell.of(3, 2), Cell.of(4, 2), Cell.of(5, 2), Cell.of(6, 2)));

        Approach approach = headedToward(sketch.reachable(39, sketch.zones('o', 5)), sketch.target());

        assertThat(approach).isEqualTo(new Approach(Optional.of(through), Cell.of(6, 2), 20, 1, true));
    }

    /**
     * Asked to provoke nobody with the same 39 ft, the creature cannot arrive. It closes up inside the reach instead,
     * which it may enter and not leave: the cell before the goal cell is one step short, and three steps away.
     */
    @Test
    void closingUpWithoutLeavingAZoneMayEndInsideTheReach() {
        Sketch sketch = Sketch.of(POCKET);
        Reachable reachable = sketch.reachable(39, sketch.zones('o', 5));
        Route into = new Route(List.of(sketch.start(), Cell.of(3, 2), Cell.of(4, 2), Cell.of(5, 2)));

        Approach approach = reachable.towardWithoutExits(sketch.target(), 5);

        assertThat(approach).isEqualTo(new Approach(Optional.of(into), Cell.of(5, 2), 15, 0, false));
        assertThat(reachable.foundAll()).isFalse();
    }

    private static final String[] WALLED_OFF = {
        "...#...", //
        ".S.#.T.", //
        "..1#5..", //
        "..2#4..", //
        "...3...",
    };

    /**
     * A wall stands between the creature and the target, three steps away as the crow flies. The way round its end
     * is five steps, which the count of steps to the target cannot know; it must only never say more than the truth.
     */
    @Test
    void aGoalCellBehindAWallIsFoundRoundTheWallsEnd() {
        Sketch sketch = Sketch.of(WALLED_OFF);

        Approach approach = headedToward(sketch.reachable(SPEED), sketch.target());

        assertThat(approach).isEqualTo(new Approach(Optional.of(sketch.walk()), sketch.cell('5'), 25, 0, true));
    }

    /**
     * With one step less the creature cannot arrive, though the target is well within its budget in steps: the search
     * for an arrival runs dry. It closes up to the cell before the goal cell, on the far side of the wall.
     */
    @Test
    void whenTheWayRoundTheWallIsTooLongTheCreatureClosesUpAlongIt() {
        Sketch sketch = Sketch.of(WALLED_OFF);
        Route round = new Route(List.of(sketch.start(), sketch.cell('1'), sketch.cell('2'), sketch.cell('3'), sketch.cell('4')));
        Reachable reachable = sketch.reachable(20);

        assertThat(reachable.arrive(sketch.target(), 5)).isEmpty();
        assertThat(headedToward(sketch.reachable(20), sketch.target()))
                .isEqualTo(new Approach(Optional.of(round), sketch.cell('4'), 20, 0, false));
        assertThat(reachable.foundAll()).isFalse();
    }

    /**
     * The goal cell straight ahead is taken, and the two beside it are equally good: two steps, one of them
     * diagonal. The cell with the lower x is taken. Two walks to it are equally good as well, and the one whose last
     * step comes from the north is the route.
     */
    @Test
    void aTieBetweenGoalCellsGoesToTheLowerCellAndATieBetweenWalksToTheFirstNeighbour() {
        Sketch sketch = Sketch.of(
                "...S...", //
                "..1....", //
                "..2o...", //
                "...T...");

        Approach approach = headedToward(sketch.reachable(SPEED), sketch.target());

        assertThat(approach).isEqualTo(new Approach(Optional.of(sketch.walk()), sketch.cell('2'), 10, 0, true));
    }

    /**
     * Difficult ground lies on the straight way: four steps for 30 ft. The way along the edge is four steps for
     * 20 ft, and of the two goal cells it leads to with one diagonal step, the one with the lower y is taken.
     */
    @Test
    void difficultGroundOnTheStraightWayIsWalkedRound() {
        Sketch sketch = Sketch.of(
                ".1234..", //
                "S.~~.T.", //
                ".......");

        Approach approach = headedToward(sketch.reachable(SPEED), sketch.target());

        assertThat(approach).isEqualTo(new Approach(Optional.of(sketch.walk()), sketch.cell('4'), 20, 0, true));
    }

    /** A target too far to arrive at on open ground: the creature goes as far as it can, straight. */
    @Test
    void closesUpStraightOnATargetOutOfReach() {
        Sketch sketch = Sketch.of("S123456..T");

        Approach approach = headedToward(sketch.reachable(SPEED), sketch.target());

        assertThat(approach).isEqualTo(new Approach(Optional.of(sketch.walk()), sketch.cell('6'), 30, 0, false));
    }

    /** A target walled in on every side has no goal cell on any ground, by any rule: the creature stays. */
    @Test
    void aTargetThatCannotBeArrivedAtByAnyRuleLeavesTheCreatureWhereItIs() {
        Sketch sketch = Sketch.of(
                "....###", //
                "S...#T#", //
                "....###");
        Reachable reachable = sketch.reachable(SPEED);

        assertThat(reachable.arrive(sketch.target(), 5)).isEmpty();
        assertThat(headedToward(sketch.reachable(SPEED), sketch.target()))
                .isEqualTo(new Approach(Optional.empty(), sketch.start(), 0, 0, false));
        assertThat(reachable.foundAll()).isFalse();
    }

    /** With no movement, or less than a step's worth, the creature arrives only if it already stands on a goal cell. */
    @Test
    void withNoMovementTheCreatureStaysAndArrivesOnlyWhereItStands() {
        Sketch beside = Sketch.of("ST..");
        Sketch apart = Sketch.of("S.T.");

        for (int budgetFt : List.of(0, 4, -5)) {
            assertThat(headedToward(beside.reachable(budgetFt), beside.target()))
                    .as("beside the target with %s ft", budgetFt)
                    .isEqualTo(new Approach(Optional.empty(), beside.start(), 0, 0, true));
            assertThat(headedToward(apart.reachable(budgetFt), apart.target()))
                    .as("a cell from the target with %s ft", budgetFt)
                    .isEqualTo(new Approach(Optional.empty(), apart.start(), 0, 0, false));
            assertThat(apart.reachable(budgetFt).arrive(apart.target(), 5)).isEmpty();
        }
    }

    /** A creature that stands just off the grid walks onto it; one that stands farther off has no step to take. */
    @Test
    void aStartOffTheGridWalksOntoItOrStays() {
        Sketch sketch = Sketch.of(
                ".....", //
                "...T.", //
                ".....");
        Cell beside = Cell.of(-1, 1);
        Cell away = Cell.of(-3, 1);
        Route onto = new Route(List.of(beside, Cell.of(0, 1), Cell.of(1, 1), Cell.of(2, 1)));

        assertThat(headedToward(Reachable.from(sketch.passage(), beside, SPEED, List.of()), sketch.target()))
                .isEqualTo(new Approach(Optional.of(onto), Cell.of(2, 1), 15, 0, true));
        // cells of the grid lie within its budget in steps and it can get to none of them, which heading for them
        // cannot tell from a wall in the way: the walks to every cell, all none of them, give the answer
        assertThat(Reachable.from(sketch.passage(), away, SPEED, List.of()).toward(sketch.target(), 5))
                .isEqualTo(new Approach(Optional.empty(), away, 0, 0, false));
        assertThat(Reachable.from(sketch.passage(), away, SPEED, List.of()).arrive(sketch.target(), 5)).isEmpty();
    }

    // ---- what heading for a target costs -----------------------------------------------------------

    /**
     * On open ground the search follows the straight walk and little else: it weighs the eight steps from each cell
     * of the walk but the last, whether the walk arrives or only closes up. The walks to every cell would weigh
     * eight for each of the 169 cells within six steps.
     */
    @Test
    void onOpenGroundTheSearchWeighsTheStepsFromTheCellsOfTheWalkAndNoOthers() {
        Passage open = Passage.builder(Grid.open(30, 30)).build();
        Cell start = Cell.of(2, 15);
        Reachable arriving = Reachable.from(open, start, SPEED, List.of());
        Reachable closingUp = Reachable.from(open, start, SPEED, List.of());

        assertThat(arriving.toward(Cell.of(8, 15), 5).feet()).isEqualTo(25);
        assertThat(closingUp.toward(Cell.of(20, 15), 5).feet()).isEqualTo(30);

        assertThat(arriving.headedStepEvaluations()).isEqualTo(5 * 8);
        assertThat(closingUp.headedStepEvaluations()).isEqualTo(6 * 8);
        assertThat(arriving.foundAll() || closingUp.foundAll()).isFalse();
    }

    /** A target the budget cannot reach even in steps is ruled out for arriving without a step weighed. */
    @Test
    void aTargetTooFarInStepsIsRuledOutWithoutASearch() {
        Passage open = Passage.builder(Grid.open(30, 30)).build();
        Reachable reachable = Reachable.from(open, Cell.of(2, 15), SPEED, List.of());

        assertThat(reachable.arrive(Cell.of(20, 15), 5)).isEmpty();
        assertThat(reachable.arrive(Cell.of(10, 15), 5)).isEmpty();

        assertThat(reachable.headedStepEvaluations()).isZero();
        assertThat(reachable.foundAll()).isFalse();
    }

    // ---- where the walks to every cell are still found ---------------------------------------------

    /**
     * Beyond a wall lie cells within the creature's budget in steps that are a step from a goal cell, and it cannot
     * get to them: the doorway is difficult ground and takes its last movement. Heading for those cells finds no
     * walk, so the nearest cell it can get to lies farther from the target than that way looked, and the walks to
     * every cell are found to say which: the doorway, two steps short.
     */
    @Test
    void whenTheNearestCellsInStepsCannotBeGotToTheWalksToEveryCellDecide() {
        Sketch sketch = Sketch.of(
                "....#.....", //
                "S...#..T..", //
                ".1..#.....", //
                "..2.#.....", //
                "...3~.....");
        Cell doorway = Cell.of(4, 4);
        Route route = new Route(List.of(sketch.start(), sketch.cell('1'), sketch.cell('2'), sketch.cell('3'), doorway));
        Reachable reachable = sketch.reachable(25);

        Approach approach = reachable.toward(sketch.target(), 5);

        assertThat(approach).isEqualTo(new Approach(Optional.of(route), doorway, 25, 0, false));
        assertThat(reachable.foundAll()).as("the walks to every cell were found").isTrue();
    }

    /** Once the walks to every cell are there, whatever asked for them, every later answer is read from them. */
    @Test
    void aSearchThatHasFoundTheWalksToEveryCellAnswersFromThem() {
        Sketch sketch = Sketch.of(WALLED_OFF);
        Reachable reachable = sketch.reachable(SPEED);

        assertThat(reachable.foundAll()).isFalse();
        assertThat(reachable.canStopOn(sketch.cell('5'))).isTrue();

        assertThat(reachable.foundAll()).isTrue();
        assertThat(reachable.within(20).foundAll()).as("a smaller budget shares them").isTrue();
        assertThat(reachable.toward(sketch.target(), 5))
                .isEqualTo(new Approach(Optional.of(sketch.walk()), sketch.cell('5'), 25, 0, true));
    }

    /** A budget too large for the search's packed numbers is answered from the walks to every cell, and rightly. */
    @Test
    void aBudgetBeyondWhatTheSearchPacksIsAnsweredFromTheWalksToEveryCell() {
        Grid wide = Grid.open(70, 70);
        Passage passage = Passage.builder(wide).blocked(Cell.of(3, 0)).build();
        Reachable reachable = Reachable.from(passage, Cell.of(0, 0), 5 * 5000, List.of());

        Approach approach = reachable.toward(Cell.of(3, 0), 5);

        assertThat(approach)
                .isEqualTo(new Approach(
                        Optional.of(new Route(List.of(Cell.of(0, 0), Cell.of(1, 0), Cell.of(2, 0)))), Cell.of(2, 0), 10, 0, true));
        assertThat(reachable.foundAll()).isTrue();
        Reachable oneTooMany = Reachable.from(passage, Cell.of(0, 0), 5 * 4096, List.of());
        assertThat(oneTooMany.toward(Cell.of(3, 0), 5)).isEqualTo(approach);
        assertThat(oneTooMany.foundAll()).as("4,096 cells' worth is one more than packs").isTrue();
        Reachable most = Reachable.from(passage, Cell.of(0, 0), 5 * 4095, List.of());
        assertThat(most.toward(Cell.of(3, 0), 5)).isEqualTo(approach);
        assertThat(most.foundAll()).as("4,095 cells' worth packs").isFalse();
        assertThat(Reachable.from(passage, Cell.of(0, 0), 5 * 4095, List.of()).arrive(Cell.of(3, 0), 5)).contains(approach);
    }
}
