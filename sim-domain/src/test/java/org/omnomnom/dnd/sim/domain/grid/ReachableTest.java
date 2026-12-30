package org.omnomnom.dnd.sim.domain.grid;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.params.provider.Arguments.arguments;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Pins {@link Reachable}: battlefields drawn by hand whose walks are worked out on paper (see {@link Sketch} for how
 * they are drawn), the rules that must hold on every open grid, and random battlefields on which every answer is
 * compared with {@link WalkOracle}, which works the contract out the slow way.
 */
class ReachableTest {

    private static final int FT = GridMath.DEFAULT_CELL_FT;

    /** A turn's movement at Speed 30. */
    private static final int SPEED = 30;

    // ---- terrain -------------------------------------------------------------------------------------

    @Test
    void walksRoundAWallCuttingItsCorner() {
        Sketch sketch = Sketch.of(
                "..#..",
                "S.#34",
                ".12..");
        Cell beyond = sketch.cell('4');

        Reachable withEnough = sketch.reachable(20);
        assertThat(withEnough.canStopOn(beyond)).isTrue();
        assertThat(withEnough.routeTo(beyond)).contains(sketch.walk());

        Reachable oneStepShort = sketch.reachable(15);
        assertThat(oneStepShort.canStopOn(beyond)).isFalse();
        assertThat(oneStepShort.routeTo(beyond)).isEmpty();
    }

    @Test
    void neverStepsOntoAWallOrOffTheGrid() {
        Sketch sketch = Sketch.of(
                "S#.",
                "##.");
        Reachable reachable = sketch.reachable(SPEED);

        assertThat(reachable.canStopOn(sketch.start())).isTrue();
        for (int y = -2; y <= 3; y++) {
            for (int x = -2; x <= 4; x++) {
                Cell cell = Cell.of(x, y);
                assertThat(reachable.canStopOn(cell)).as("%s", cell).isEqualTo(cell.equals(sketch.start()));
                assertThat(reachable.routeTo(cell)).as("%s", cell).isEmpty();
            }
        }
    }

    @Test
    void chargesDoubleForDifficultGround() {
        Sketch sketch = Sketch.of("S~X");
        Cell rough = Cell.of(1, 0);
        Cell beyond = sketch.cell('X');

        assertThat(sketch.reachable(5).canStopOn(rough)).isFalse();
        assertThat(sketch.reachable(10).canStopOn(rough)).isTrue();
        assertThat(sketch.reachable(10).canStopOn(beyond)).isFalse();
        assertThat(sketch.reachable(15).routeTo(beyond)).contains(new Route(List.of(sketch.start(), rough, beyond)));
    }

    @Test
    void goesRoundDifficultGroundWhenThatIsCheaper() {
        Sketch sketch = Sketch.of(
                ".12.",
                "S~~3",
                "....");

        assertThat(sketch.reachable(15).routeTo(sketch.cell('3'))).contains(sketch.walk());
    }

    @Test
    void comesThroughTheCorridorsDoorwayToATargetOnItsRow() {
        Sketch corridor = Sketch.of(
                "........#.......",
                "........#.......",
                "........#.......",
                "........#...S...",
                "......T54321....",
                "........#.......",
                "........#.......",
                "........#.......",
                "........#.......");

        Approach approach = corridor.reachable(SPEED).toward(corridor.target(), 5);

        assertThat(approach).isEqualTo(new Approach(Optional.of(corridor.walk()), corridor.cell('5'), 25, 0, true));
    }

    @Test
    void comesThroughTheDoorwayToATargetThatIsNotOnItsRow() {
        Sketch corridor = Sketch.of(
                "........#.......",
                ".....T..#.......",
                "......6.#.......",
                ".......5#...S...",
                "........4321....",
                "........#.......",
                "........#.......",
                "........#.......",
                "........#.......");

        Approach approach = corridor.reachable(SPEED).toward(corridor.target(), 5);

        assertThat(approach).isEqualTo(new Approach(Optional.of(corridor.walk()), corridor.cell('6'), 30, 0, true));
    }

    @Test
    void headsForTheDoorwayWhenTheTargetIsTooFarForOneTurn() {
        Sketch corridor = Sketch.of(
                "........#.......",
                "..T.....#.......",
                "........#.......",
                "........#...S...",
                "......654321....",
                "........#.......",
                "........#.......",
                "........#.......",
                "........#.......");
        Reachable reachable = corridor.reachable(SPEED);

        // four cells this side of the wall are 15 ft short of the target; the one straight through the door is taken
        assertThat(reachable.toward(corridor.target(), 5))
                .isEqualTo(new Approach(Optional.of(corridor.walk()), corridor.cell('6'), 30, 0, false));
        assertThat(reachable.arrive(corridor.target(), 5)).isEmpty();
    }

    // ---- other creatures -----------------------------------------------------------------------------

    @Test
    void passesThroughAlliesAndNeverStopsOnOne() {
        Sketch file = Sketch.of("Saa..");
        Cell firstAlly = Cell.of(1, 0);
        Cell secondAlly = Cell.of(2, 0);
        Cell free = Cell.of(3, 0);

        Reachable reachable = file.reachable(SPEED);
        assertThat(reachable.canStopOn(firstAlly)).isFalse();
        assertThat(reachable.canStopOn(secondAlly)).isFalse();
        assertThat(reachable.routeTo(firstAlly)).isEmpty();
        assertThat(reachable.routeTo(free)).contains(new Route(List.of(file.start(), firstAlly, secondAlly, free)));

        // with 10 ft it gets no farther than the allies' cells, so it has nowhere to go
        Reachable short10 = file.reachable(10);
        assertThat(short10.canStopOn(free)).isFalse();
        assertThat(short10.toward(Cell.of(4, 0), 5)).isEqualTo(new Approach(Optional.empty(), file.start(), 0, 0, false));
    }

    @Test
    void anAllysCellCostsNoMoreThanOpenGround() {
        Sketch sketch = Sketch.of(
                ".....",
                "SaaX.",
                ".....");
        Cell beyond = sketch.cell('X');

        // straight through the allies: as short as going round them, and with no diagonal step
        assertThat(sketch.reachable(SPEED).routeTo(beyond))
                .contains(new Route(List.of(sketch.start(), Cell.of(1, 1), Cell.of(2, 1), beyond)));
    }

    @Test
    void passesADownedOpponentAtDoubleCost() {
        Sketch file = Sketch.of("SdX");
        Cell downed = Cell.of(1, 0);
        Cell beyond = file.cell('X');

        assertThat(file.reachable(10).canStopOn(beyond)).isFalse();
        assertThat(file.reachable(15).routeTo(beyond)).contains(new Route(List.of(file.start(), downed, beyond)));
        assertThat(file.reachable(SPEED).canStopOn(downed)).isFalse();
    }

    @Test
    void goesRoundADownedOpponentWhenThatIsCheaper() {
        Sketch sketch = Sketch.of(
                ".1..",
                "Sd2.",
                "....");

        assertThat(sketch.reachable(10).routeTo(sketch.cell('2'))).contains(sketch.walk());
    }

    @Test
    void anOpponentCannotBePassed() {
        Sketch file = Sketch.of("So.");

        Reachable reachable = file.reachable(SPEED);

        assertThat(reachable.canStopOn(Cell.of(1, 0))).isFalse();
        assertThat(reachable.canStopOn(Cell.of(2, 0))).isFalse();
    }

    @Test
    void closesUpToADoorwayAnOpponentHasShut() {
        Sketch sketch = Sketch.of(
                "...#...",
                "...#...",
                "S12o.T.",
                "...#...",
                "...#...");
        Reachable reachable = sketch.reachable(SPEED, sketch.zones('o', 5));

        // no walk leads to the target while the opponent holds the doorway, so the walk that would lead there if
        // nobody were on the map decides: the three cells before the doorway are equally near, the middle one is
        // reached without a diagonal step
        assertThat(reachable.toward(sketch.target(), 5))
                .isEqualTo(new Approach(Optional.of(sketch.walk()), sketch.cell('2'), 10, 0, false));
        assertThat(reachable.arrive(sketch.target(), 5)).isEmpty();
    }

    @Test
    void staysPutBeforeAShutDoorwayWhenItIsAsNearAsItCanGet() {
        Sketch sketch = Sketch.of(
                "...#...",
                "...#...",
                "..So.T.",
                "...#...",
                "...#...");

        Approach approach = sketch.reachable(SPEED).toward(sketch.target(), 5);

        assertThat(approach).isEqualTo(new Approach(Optional.empty(), sketch.start(), 0, 0, false));
    }

    @Test
    void closesUpWhenAllEightCellsRoundTheTargetAreTaken() {
        Sketch sketch = Sketch.of(
                ".......",
                "..aaa..",
                "S1aTa..",
                "..aaa..",
                ".......");
        Reachable reachable = sketch.reachable(SPEED);

        assertThat(reachable.arrive(sketch.target(), 5)).isEmpty();
        assertThat(reachable.toward(sketch.target(), 5))
                .isEqualTo(new Approach(Optional.of(sketch.walk()), sketch.cell('1'), 5, 0, false));
    }

    @Test
    void staysPutBehindTheRingWhenItIsAsNearAsItCanGet() {
        Sketch sketch = Sketch.of(
                ".......",
                "..ooo..",
                ".SoTo..",
                "..ooo..",
                ".......");

        Approach approach = sketch.reachable(SPEED).toward(sketch.target(), 5);

        assertThat(approach).isEqualTo(new Approach(Optional.empty(), sketch.start(), 0, 0, false));
    }

    @Test
    void walksThroughAlliesToTheOneFreeCellBesideTheTarget() {
        Sketch sketch = Sketch.of(
                ".......",
                ".Saaa..",
                "..aTX..",
                "..aaa..",
                ".......");
        Cell free = sketch.cell('X');
        Reachable reachable = sketch.reachable(SPEED);

        Approach approach = reachable.toward(sketch.target(), 5);

        assertThat(approach)
                .isEqualTo(new Approach(
                        Optional.of(new Route(List.of(sketch.start(), Cell.of(2, 1), Cell.of(3, 1), free))), free, 15, 0, true));
        assertThat(reachable.arrive(sketch.target(), 5)).contains(approach);
    }

    @Test
    void closingUpBehindAlliesKeepsTheOpponentsInTheWayInTheWay() {
        Sketch sketch = Sketch.of(
                "...o.....",
                "...o.aaa.",
                "S..o.aTa.",
                ".1.o.aaa.",
                "..2o.....",
                "..3o.....",
                ".........");

        // every cell beside the target is taken, so the walk still to do is to one of those cells, and it has to go
        // round the line of opponents by the south: the 3 is the cell nearest that way. With nobody on the map the
        // cell two to the right of S would be nearest, and that is not where it goes.
        Approach approach = sketch.reachable(15).toward(sketch.target(), 5);

        assertThat(approach).isEqualTo(new Approach(Optional.of(sketch.walk()), sketch.cell('3'), 15, 0, false));
    }

    @Test
    void closingUpOnATargetRingedByOpponentsKeepsTheOtherOpponentsInTheWay() {
        Sketch sketch = Sketch.of(
                "...o.....",
                "...o.ooo.",
                "S..o.oTo.",
                ".1.o.ooo.",
                "..2o.....",
                "..3o.....",
                ".........");

        // the cells beside the target cannot even be entered; the walk still to do ends with a step towards one
        Approach approach = sketch.reachable(15).toward(sketch.target(), 5);

        assertThat(approach).isEqualTo(new Approach(Optional.of(sketch.walk()), sketch.cell('3'), 15, 0, false));
    }

    // ---- reaches -------------------------------------------------------------------------------------

    @Test
    void spendsFiveFeetMoreToKeepOutOfAReach() {
        Sketch sketch = Sketch.of(
                ".S.o...T",
                ".1...56.",
                "..234...");
        Reachable reachable = sketch.reachable(SPEED, sketch.zones('o', 5));

        assertThat(reachable.toward(sketch.target(), 5))
                .isEqualTo(new Approach(Optional.of(sketch.walk()), sketch.cell('6'), 30, 0, true));
    }

    @Test
    void leavesTheReachWhenTheBudgetDoesNotAllowTheLongWay() {
        Sketch sketch = Sketch.of(
                ".S.o...T",
                "..12345.",
                "........");
        Reachable reachable = sketch.reachable(25, sketch.zones('o', 5));

        assertThat(reachable.toward(sketch.target(), 5))
                .isEqualTo(new Approach(Optional.of(sketch.walk()), sketch.cell('5'), 25, 1, true));
    }

    @Test
    void aWalkThatCannotArriveCanBeAskedForWithoutLeavingAReach() {
        Sketch sketch = Sketch.of(
                "........",
                ".o....T.",
                "S12X....",
                "........");
        Reachable reachable = sketch.reachable(15, sketch.zones('o', 5));
        Route toTheEdgeOfTheReach = sketch.walk();
        Route outOfIt = new Route(List.of(sketch.start(), sketch.cell('1'), sketch.cell('2'), sketch.cell('X')));

        // it starts inside the opponent's reach: the cell nearest the target is one step outside it
        assertThat(reachable.toward(sketch.target(), 5))
                .isEqualTo(new Approach(Optional.of(outOfIt), sketch.cell('X'), 15, 1, false));
        // without leaving the reach it still gets 10 ft nearer
        assertThat(reachable.towardWithoutExits(sketch.target(), 5))
                .isEqualTo(new Approach(Optional.of(toTheEdgeOfTheReach), sketch.cell('2'), 10, 0, false));
    }

    @Test
    void withoutLeavingAReachItMayHaveToStayWhereItIs() {
        Sketch file = Sketch.of("oS..T");
        Reachable reachable = file.reachable(SPEED, file.zones('o', 5));

        assertThat(reachable.toward(file.target(), 5).exits()).isEqualTo(1);
        assertThat(reachable.toward(file.target(), 5).arrives()).isTrue();
        assertThat(reachable.towardWithoutExits(file.target(), 5))
                .isEqualTo(new Approach(Optional.empty(), file.start(), 0, 0, false));
    }

    @Test
    void withoutLeavingAReachItArrivesWhenAWalkThatLeavesNoneDoes() {
        Sketch sketch = Sketch.of(
                ".S.o...T",
                ".1...56.",
                "..234...");
        Reachable roomy = sketch.reachable(SPEED, sketch.zones('o', 5));
        Reachable fiveFeetShort = sketch.reachable(25, sketch.zones('o', 5));

        assertThat(roomy.towardWithoutExits(sketch.target(), 5))
                .isEqualTo(roomy.toward(sketch.target(), 5))
                .isEqualTo(new Approach(Optional.of(sketch.walk()), sketch.cell('6'), 30, 0, true));
        // with 25 ft only a walk through the reach arrives. Round the reach, the walk gets one step short of the 6:
        // the cell below the 5 and the 5 itself are equally near, and the first takes one diagonal step fewer
        Cell belowThe5 = Cell.of(5, 2);
        List<Cell> roundTheReach = new ArrayList<>(sketch.walk().cells().subList(0, 5));
        roundTheReach.add(belowThe5);
        assertThat(fiveFeetShort.toward(sketch.target(), 5).exits()).isEqualTo(1);
        assertThat(fiveFeetShort.towardWithoutExits(sketch.target(), 5))
                .isEqualTo(new Approach(Optional.of(new Route(roundTheReach)), belowThe5, 25, 0, false));
    }

    @Test
    void theSafestWayToACellIsNotAlwaysTheWayToTheCellBeyondIt() {
        Sketch sketch = Sketch.of(
                "##o####",
                "S....QC",
                ".###.##",
                ".....##");
        Reachable reachable = sketch.reachable(SPEED, sketch.zones('o', 5));

        // the cell before the dead end is best reached the long way round, which leaves no reach and takes all 30 ft
        Sketch longWay = Sketch.of(
                "##o####",
                "S....6.",
                "1###5##",
                ".234.##");
        assertThat(reachable.routeTo(sketch.cell('Q'))).contains(longWay.walk());

        // the dead end lies 5 ft beyond it, so only the short way through the reach gets there
        Sketch shortWay = Sketch.of(
                "##o####",
                "S123456",
                ".###.##",
                ".....##");
        assertThat(reachable.canStopOn(sketch.cell('C'))).isTrue();
        assertThat(reachable.routeTo(sketch.cell('C'))).contains(shortWay.walk());
    }

    @Test
    void aReachDoesNotCrossAWall() {
        Sketch sketch = Sketch.of(
                "..Z....",
                "#######",
                "S12345T");

        // by distance alone the first five cells of the bottom row are within 10 ft of Z; no walk of two steps joins them
        assertThat(sketch.reachable(SPEED, sketch.zones('Z', 10)).toward(sketch.target(), 5))
                .isEqualTo(new Approach(Optional.of(sketch.walk()), sketch.cell('5'), 25, 0, true));
    }

    @Test
    void aReachComesThroughADoorwayAsFarAsItsLengthAllows() {
        Sketch sketch = Sketch.of(
                "..Z....",
                "##.####",
                "S12345T");

        // through the doorway the reach covers the three cells below it, the 1, the 2 and the 3: the step onto the 4 leaves it
        assertThat(sketch.reachable(SPEED, sketch.zones('Z', 10)).toward(sketch.target(), 5))
                .isEqualTo(new Approach(Optional.of(sketch.walk()), sketch.cell('5'), 25, 1, true));
    }

    @Test
    void steppingOntoTheCentreOfAZoneLeavesIt() {
        Sketch file = Sketch.of("S.Z..T");
        List<Zone> zones = file.zones('Z', 5);

        // the zone covers the cells either side of Z and not Z itself: the walk leaves it onto Z and again beyond it
        assertThat(file.reachable(SPEED, zones).toward(file.target(), 5).exits()).isEqualTo(2);
    }

    @Test
    void aZoneListedTwiceCountsTwice() {
        Sketch file = Sketch.of("S.Z..T");
        Zone zone = new Zone(file.cell('Z'), 5);

        assertThat(file.reachable(SPEED, List.of(zone, zone)).toward(file.target(), 5).exits()).isEqualTo(4);
    }

    @Test
    void countsExitsOfMoreZonesThanAMachineWordHasBits() {
        Sketch file = Sketch.of("S.Z..T");

        Reachable reachable = file.reachable(SPEED, Collections.nCopies(70, new Zone(file.cell('Z'), 5)));

        assertThat(reachable.toward(file.target(), 5).exits()).isEqualTo(140);
    }

    @Test
    void aReachOfTenFeetIsLeftTwoCellsOut() {
        Sketch file = Sketch.of("oS..T");

        // 5 ft and 10 ft from the opponent are inside its reach; the step to 15 ft leaves it
        assertThat(file.reachable(SPEED, file.zones('o', 10)).toward(file.target(), 5))
                .isEqualTo(new Approach(
                        Optional.of(new Route(List.of(file.start(), Cell.of(2, 0), Cell.of(3, 0)))), Cell.of(3, 0), 10, 1, true));
        assertThat(file.reachable(SPEED, file.zones('o', 5)).toward(file.target(), 10))
                .isEqualTo(new Approach(Optional.of(new Route(List.of(file.start(), Cell.of(2, 0)))), Cell.of(2, 0), 5, 1, true));
    }

    @Test
    void theOrderOfTheZonesAndOfTheMarksChangesNothing() {
        Sketch sketch = Sketch.of(
                "..o.....a.",
                "S.....o...",
                "...a......",
                ".o....d..T",
                "....o.....");
        List<Zone> zones = new ArrayList<>(sketch.zones('o', 5));
        zones.add(new Zone(sketch.target(), 10));
        List<Zone> shuffled = new ArrayList<>(zones);
        Collections.shuffle(shuffled, new Random(7));
        assertThat(shuffled).isNotEqualTo(zones);
        Passage.Builder marksInAnotherOrder = Passage.builder(sketch.grid());
        marksInAnotherOrder.blocked(sketch.target());
        sketch.cells('d').forEach(marksInAnotherOrder::sharedSlow);
        sketch.cells('o').reversed().forEach(marksInAnotherOrder::blocked);
        sketch.cells('a').reversed().forEach(marksInAnotherOrder::shared);

        Reachable one = sketch.reachable(SPEED, zones);
        Reachable other = Reachable.from(marksInAnotherOrder.build(), sketch.start(), SPEED, shuffled);

        for (int y = 0; y < sketch.grid().height(); y++) {
            for (int x = 0; x < sketch.grid().width(); x++) {
                Cell cell = Cell.of(x, y);
                assertThat(other.routeTo(cell)).as("%s", cell).isEqualTo(one.routeTo(cell));
            }
        }
        assertThat(one.routeTo(Cell.of(5, 2))).isPresent();
        assertThat(other.toward(sketch.target(), 5)).isEqualTo(one.toward(sketch.target(), 5));
    }

    // ---- where to go ---------------------------------------------------------------------------------

    @Test
    void doesNotMoveWhenItAlreadyStandsInRange() {
        Sketch sketch = Sketch.of(
                "S.....T",
                ".......");
        Reachable reachable = sketch.reachable(SPEED);
        Approach stay = new Approach(Optional.empty(), sketch.start(), 0, 0, true);

        assertThat(reachable.toward(sketch.target(), 30)).isEqualTo(stay);
        assertThat(reachable.arrive(sketch.target(), 30)).contains(stay);
        assertThat(reachable.toward(sketch.target(), 25).route()).isPresent();
    }

    @Test
    void aRangeOfLessThanOneCellCountsAsOneCell() {
        Sketch sketch = Sketch.of("S12T");
        Reachable reachable = sketch.reachable(SPEED);
        Approach nextToIt = new Approach(Optional.of(sketch.walk()), sketch.cell('2'), 10, 0, true);

        for (int range : new int[] {5, 4, 0, -5}) {
            assertThat(reachable.toward(sketch.target(), range)).as("range %d", range).isEqualTo(nextToIt);
            assertThat(reachable.arrive(sketch.target(), range)).as("range %d", range).contains(nextToIt);
        }
    }

    @Test
    void aGoalCellIsAnyCellButTheTargetsOwnWithinRange() {
        Grid grid = Grid.open(9, 9);
        Cell target = Cell.of(4, 4);

        assertThat(Reachable.isGoal(grid, target, target, 5)).isFalse();
        assertThat(Reachable.isGoal(grid, target, target, 60)).isFalse();
        assertThat(Reachable.isGoal(grid, Cell.of(5, 5), target, 5)).isTrue();
        assertThat(Reachable.isGoal(grid, Cell.of(6, 4), target, 5)).isFalse();
        assertThat(Reachable.isGoal(grid, Cell.of(6, 2), target, 10)).isTrue();
        assertThat(Reachable.isGoal(grid, Cell.of(7, 4), target, 10)).isFalse();
        assertThat(Reachable.isGoal(grid, Cell.of(6, 4), target, 9)).isFalse();
        // a range of less than one cell counts as one cell
        assertThat(Reachable.isGoal(grid, Cell.of(3, 4), target, 0)).isTrue();
        assertThat(Reachable.isGoal(grid, Cell.of(3, 4), target, -10)).isTrue();
        assertThat(Reachable.isGoal(grid, Cell.of(2, 4), target, 0)).isFalse();
        // distance alone decides: off the grid is as good as on it
        assertThat(Reachable.isGoal(grid, Cell.of(-1, 0), Cell.of(0, 0), 5)).isTrue();
        // cells of 10 ft
        assertThat(Reachable.isGoal(Grid.builder(9, 9, 10).build(), Cell.of(6, 4), target, 15)).isFalse();
        assertThat(Reachable.isGoal(Grid.builder(9, 9, 10).build(), Cell.of(6, 4), target, 20)).isTrue();
    }

    @Test
    void theTargetsOwnCellIsNeverWhereToStand() {
        Sketch sketch = Sketch.of("S.X.");
        Cell unoccupied = sketch.cell('X');

        // nothing stands on the target cell, and still the creature stops beside it
        Approach approach = sketch.reachable(SPEED).toward(unoccupied, 5);

        assertThat(approach.destination()).isEqualTo(Cell.of(1, 0));
        assertThat(approach.arrives()).isTrue();
    }

    @Test
    void getsAsNearAsTheBudgetAllowsToATargetOutOfReachThisTurn() {
        Sketch sketch = Sketch.of(
                "............",
                "S123456....T",
                "............");
        Reachable reachable = sketch.reachable(SPEED);

        assertThat(reachable.toward(sketch.target(), 5))
                .isEqualTo(new Approach(Optional.of(sketch.walk()), sketch.cell('6'), 30, 0, false));
        assertThat(reachable.arrive(sketch.target(), 5)).isEmpty();
    }

    /**
     * Battlefields on which a turn's movement brings the creature to a cell from which it can act, each with the walk
     * numbered on it: the creature goes to the last number.
     */
    static Stream<Arguments> arrivals() {
        return Stream.of(
                arguments(
                        "stops two cells away with a reach of 10 ft",
                        Sketch.of(
                                ".......",
                                ".......",
                                "S1234.T",
                                ".......",
                                "......."),
                        10),
                // round by the south is as good; the last step from the north-east comes first
                arguments(
                        "walks round opponents to the one free cell beside the target",
                        Sketch.of(
                                "..234..",
                                ".1ooo5.",
                                ".SoT6..",
                                "..ooo..",
                                "......."),
                        5),
                // the 3 and the cell left of the T are equally good, 15 ft and two diagonal steps each
                arguments(
                        "of two equally good cells the one on the lower row wins",
                        Sketch.of(
                                "S....",
                                ".12..",
                                "..#3.",
                                "...T.",
                                "....."),
                        5),
                // the 3 and the cell right of the wall are equally good and on one row
                arguments(
                        "of two equally good cells on one row the one in the lower column wins",
                        Sketch.of(
                                "..S..",
                                ".1...",
                                ".2...",
                                ".3#..",
                                "..T.."),
                        5));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("arrivals")
    void arrivesByTheWalkDrawn(String what, Sketch sketch, int rangeFt) {
        Route walk = sketch.walk();

        Approach approach = sketch.reachable(SPEED).toward(sketch.target(), rangeFt);

        assertThat(approach).as(what).isEqualTo(new Approach(Optional.of(walk), walk.end(), walk.steps() * FT, 0, true));
    }

    // ---- pinned by hand as well as by the random battlefields ------------------------------------------

    @Test
    void aReachOfNineFeetIsAReachOfOneCell() {
        Sketch file = Sketch.of("o.S1T");

        // two cells from the opponent, the creature is outside a reach of 9 ft: nothing is left by walking on
        assertThat(file.reachable(SPEED, file.zones('o', 9)).toward(file.target(), 5))
                .isEqualTo(new Approach(Optional.of(file.walk()), file.cell('1'), 5, 0, true));
        assertThat(file.reachable(SPEED, file.zones('o', 10)).toward(file.target(), 5).exits()).isEqualTo(1);
    }

    @Test
    void aGoalCellFartherOffIsTakenWhenItsWalkLeavesNoReach() {
        Sketch sketch = Sketch.of(
                "..o.A#",
                "S...#T",
                ".12~B#");
        Cell rough = Cell.of(3, 2);
        Cell safe = sketch.cell('B');
        Reachable reachable = sketch.reachable(SPEED, sketch.zones('o', 5));

        // A is 20 ft away and can only be stepped onto out of the opponent's reach; B is 25 ft away, over rough
        // ground, by a walk that never enters the reach. Fewer reaches left comes before less movement.
        assertThat(reachable.routeTo(sketch.cell('A'))).isPresent();
        assertThat(reachable.toward(sketch.target(), 5))
                .isEqualTo(new Approach(
                        Optional.of(new Route(List.of(sketch.start(), sketch.cell('1'), sketch.cell('2'), rough, safe))),
                        safe,
                        25,
                        0,
                        true));
    }

    @Test
    void anAllyOnDifficultGroundIsPassedAtTheCostOfTheGround() {
        Grid grid = Grid.builder(3, 1).difficult(Cell.of(1, 0)).build();
        Passage passage = Passage.builder(grid).shared(Cell.of(1, 0)).build();
        Cell start = Cell.of(0, 0);
        Cell beyond = Cell.of(2, 0);

        assertThat(Reachable.from(passage, start, 10, List.of()).canStopOn(beyond)).isFalse();
        assertThat(Reachable.from(passage, start, 15, List.of()).routeTo(beyond))
                .contains(new Route(List.of(start, Cell.of(1, 0), beyond)));
    }

    @Test
    void theWalkStillToDoIsToAGoalCellThatIsFreeNotToANearerOneThatIsTaken() {
        Sketch sketch = Sketch.of(
                ".....",
                ".....",
                ".#T##",
                ".#aa.",
                ".1...",
                "..S..");

        // the cells south of the target are taken or walled, so the walk still to do goes round the wall's west end
        // to the cells north of it: 15 ft from the 1, 20 ft from the cell above S, which is nearer the allies
        Approach approach = sketch.reachable(5).toward(sketch.target(), 5);

        assertThat(approach).isEqualTo(new Approach(Optional.of(sketch.walk()), sketch.cell('1'), 5, 0, false));
    }

    @Test
    void theWalkStillToDoCountsDifficultGroundDoubleWhereItIsSteppedOnto() {
        Sketch sketch = Sketch.of(
                ".X...~.",
                "S####~T",
                ".1.....");

        // from X the walk still to do is three steps and a fourth onto rough ground, 25 ft; from the 1 it is four
        // steps on open ground, 20 ft. Counted in steps, or charged for the cell left, the two would be equal.
        Approach approach = sketch.reachable(5).toward(sketch.target(), 5);

        assertThat(approach).isEqualTo(new Approach(Optional.of(sketch.walk()), sketch.cell('1'), 5, 0, false));
    }

    @Test
    void feetAreCountedInTheGridsOwnCells() {
        Grid wide = Grid.builder(5, 1, 10).build();
        Cell start = Cell.of(0, 0);
        Cell target = Cell.of(4, 0);
        Reachable reachable = Reachable.from(Passage.builder(wide).blocked(target).build(), start, 40, List.of());

        assertThat(reachable.toward(target, 10))
                .isEqualTo(new Approach(
                        Optional.of(new Route(List.of(start, Cell.of(1, 0), Cell.of(2, 0), Cell.of(3, 0)))),
                        Cell.of(3, 0),
                        30,
                        0,
                        true));
        assertThat(reachable.within(20).toward(target, 10).feet()).isEqualTo(20);
    }

    @Test
    void aCreatureWhoseOwnCellIsMarkedStillStaysPutWhenItCannotGetNearer() {
        Sketch sketch = Sketch.of(
                "S~...T",
                "X~....");
        Passage sharingItsCell =
                Passage.builder(sketch.grid()).blocked(sketch.start()).blocked(sketch.target()).build();

        // the cell below is as far from the target as its own, and its own cell wins a tie although nothing may enter it
        Approach approach = Reachable.from(sharingItsCell, sketch.start(), 5, List.of()).toward(sketch.target(), 5);

        assertThat(Reachable.from(sharingItsCell, sketch.start(), 5, List.of()).canStopOn(sketch.cell('X'))).isTrue();
        assertThat(approach).isEqualTo(new Approach(Optional.empty(), sketch.start(), 0, 0, false));
    }

    // ---- walks that are equally good ------------------------------------------------------------------

    @Test
    void ofTwoWaysRoundAWallTheOneThatEndsFromTheNorthIsTakenBeforeTheOneFromTheSouth() {
        Sketch sketch = Sketch.of(
                ".2.",
                "1#3",
                "S#4",
                ".#.",
                "...");

        assertThat(sketch.reachable(SPEED).routeTo(sketch.cell('4'))).contains(sketch.walk());
    }

    @Test
    void ofTwoWaysRoundAWallTheOneThatEndsFromTheWestIsTakenBeforeTheOneFromTheEast() {
        Sketch sketch = Sketch.of(
                ".1S..",
                "2###.",
                ".34..");

        assertThat(sketch.reachable(SPEED).routeTo(sketch.cell('4'))).contains(sketch.walk());
    }

    @Test
    void ofTwoStraightLastStepsRoundACornerNorthComesBeforeWestAndEastBeforeSouth() {
        Sketch fromTheNorthWest = Sketch.of(
                "S1.",
                ".#2",
                "..3");
        Sketch fromTheSouthEast = Sketch.of(
                "32.",
                ".#1",
                "..S");

        assertThat(fromTheNorthWest.reachable(SPEED).routeTo(fromTheNorthWest.cell('3'))).contains(fromTheNorthWest.walk());
        assertThat(fromTheSouthEast.reachable(SPEED).routeTo(fromTheSouthEast.cell('3'))).contains(fromTheSouthEast.walk());
    }

    @Test
    void ofTwoDiagonalLastStepsTheWesternOneIsTaken() {
        Sketch fromTheNorth = Sketch.of(
                ".S.",
                "1#.",
                ".2.");
        Sketch fromTheSouth = Sketch.of(
                ".2.",
                "1#.",
                ".S.");

        assertThat(fromTheNorth.reachable(SPEED).routeTo(fromTheNorth.cell('2'))).contains(fromTheNorth.walk());
        assertThat(fromTheSouth.reachable(SPEED).routeTo(fromTheSouth.cell('2'))).contains(fromTheSouth.walk());
    }

    @Test
    void ofTwoDiagonalLastStepsTheNorthernOneIsTaken() {
        Sketch fromTheWest = Sketch.of(
                ".1.",
                "S#2",
                "...");
        Sketch fromTheEast = Sketch.of(
                ".1.",
                "2#S",
                "...");

        assertThat(fromTheWest.reachable(SPEED).routeTo(fromTheWest.cell('2'))).contains(fromTheWest.walk());
        assertThat(fromTheEast.reachable(SPEED).routeTo(fromTheEast.cell('2'))).contains(fromTheEast.walk());
    }

    @Test
    void ofTwoDiagonalLastStepsFromOppositeSidesTheNorthEasternOneIsTaken() {
        Sketch sketch = Sketch.of(
                "S....",
                ".123.",
                "..##4",
                "..#5.",
                ".....");

        // the mirror image of this walk comes down the west side and ends with a step from the south-west
        assertThat(sketch.reachable(SPEED).routeTo(sketch.cell('5'))).contains(sketch.walk());
    }

    @Test
    void ofTwoDiagonalLastStepsFromOppositeSidesTheNorthEasternOneIsTakenComingFromTheSouthEastToo() {
        Sketch sketch = Sketch.of(
                "..4..",
                ".5#3.",
                ".##2.",
                "...1.",
                "....S");

        // the mirror image goes round by the south-west; the north-east comes first whichever side the start is on
        assertThat(sketch.reachable(SPEED).routeTo(sketch.cell('5'))).contains(sketch.walk());
    }

    @Test
    void aStraightLastStepIsTakenBeforeADiagonalOne() {
        Sketch sketch = Sketch.of(
                "S..",
                ".12");

        // one step east and one diagonal either way round: the diagonal comes first, so that the last step is straight
        assertThat(sketch.reachable(SPEED).routeTo(sketch.cell('2'))).contains(sketch.walk());
    }

    // ---- the budget and the start --------------------------------------------------------------------

    @Test
    void withLessThanOneStepOfMovementItGetsNowhere() {
        Sketch sketch = Sketch.of("S..T");

        for (int budget : new int[] {-30, -1, 0, 4}) {
            Reachable reachable = sketch.reachable(budget);
            assertThat(reachable.canStopOn(sketch.start())).as("budget %d", budget).isTrue();
            assertThat(reachable.canStopOn(Cell.of(1, 0))).as("budget %d", budget).isFalse();
            assertThat(reachable.toward(sketch.target(), 5))
                    .as("budget %d", budget)
                    .isEqualTo(new Approach(Optional.empty(), sketch.start(), 0, 0, false));
        }
    }

    @Test
    void aBudgetThatIsNotAWholeNumberOfCellsIsRoundedDown() {
        Sketch sketch = Sketch.of("S...");

        Reachable reachable = sketch.reachable(14);

        assertThat(reachable.canStopOn(Cell.of(2, 0))).isTrue();
        assertThat(reachable.canStopOn(Cell.of(3, 0))).isFalse();
    }

    @Test
    void aBudgetOfTwoCellsWorthForEveryCellOfTheGridIsNotCutShort() {
        Sketch slog = Sketch.of("S~~X");
        Cell farEnd = slog.cell('X');

        // three steps over ground that costs double, the last onto open ground: 25 ft on a grid of four cells
        assertThat(slog.reachable(20).canStopOn(farEnd)).isFalse();
        assertThat(slog.reachable(25).canStopOn(farEnd)).isTrue();

        Sketch allRough = Sketch.of("S~~~");
        Cell end = Cell.of(3, 0);
        Route wholeRow = new Route(List.of(allRough.start(), Cell.of(1, 0), Cell.of(2, 0), end));

        // 30 ft, which is six cells' worth on a grid of four cells: more than one cell's worth a cell
        assertThat(allRough.reachable(25).canStopOn(end)).isFalse();
        assertThat(allRough.reachable(30).routeTo(end)).contains(wholeRow);
        assertThat(allRough.reachable(Integer.MAX_VALUE).routeTo(end)).contains(wholeRow);
    }

    @Test
    void aBudgetFarBeyondAnyWalkIsNoDifferentFromOneThatCoversTheGrid() {
        Sketch sketch = Sketch.of(
                "S.#..",
                "..#..",
                "....T");

        Reachable huge = sketch.reachable(Integer.MAX_VALUE, sketch.zones('T', 5));
        Reachable enough = sketch.reachable(100, sketch.zones('T', 5));

        for (int y = 0; y < 3; y++) {
            for (int x = 0; x < 5; x++) {
                Cell cell = Cell.of(x, y);
                assertThat(huge.routeTo(cell)).as("%s", cell).isEqualTo(enough.routeTo(cell));
            }
        }
        assertThat(huge.routeTo(Cell.of(4, 0))).isPresent();
    }

    @Test
    void theStartIsNotCheckedAgainstThePassage() {
        Grid grid = Grid.builder(3, 1).wall(Cell.of(0, 0)).build();
        Cell onAWall = Cell.of(0, 0);
        Cell offTheGrid = Cell.of(3, 0);
        Passage open = Passage.builder(grid).build();
        Passage blockedMiddle = Passage.builder(grid).blocked(Cell.of(1, 0)).build();

        assertThat(Reachable.from(open, onAWall, SPEED, List.of()).routeTo(Cell.of(2, 0)))
                .contains(new Route(List.of(onAWall, Cell.of(1, 0), Cell.of(2, 0))));
        assertThat(Reachable.from(open, offTheGrid, SPEED, List.of()).routeTo(Cell.of(1, 0)))
                .contains(new Route(List.of(offTheGrid, Cell.of(2, 0), Cell.of(1, 0))));
        Reachable fromABlockedCell = Reachable.from(blockedMiddle, Cell.of(1, 0), SPEED, List.of());
        assertThat(fromABlockedCell.canStopOn(Cell.of(1, 0))).isTrue();
        assertThat(fromABlockedCell.routeTo(Cell.of(1, 0))).isEmpty();
        assertThat(fromABlockedCell.routeTo(Cell.of(2, 0))).contains(new Route(List.of(Cell.of(1, 0), Cell.of(2, 0))));
    }

    @Test
    void aStartFarOffTheGridGetsNowhereAndDoesNotFail() {
        Passage open = Passage.builder(Grid.open(4, 4)).build();
        Cell lost = Cell.of(-100, 50);

        Reachable reachable = Reachable.from(open, lost, SPEED, List.of(new Zone(Cell.of(1, 1), 5)));

        assertThat(reachable.canStopOn(lost)).isTrue();
        assertThat(reachable.canStopOn(Cell.of(0, 0))).isFalse();
        assertThat(reachable.toward(Cell.of(2, 2), 5)).isEqualTo(new Approach(Optional.empty(), lost, 0, 0, false));
        assertThat(reachable.toward(Cell.of(-100, 51), 5)).isEqualTo(new Approach(Optional.empty(), lost, 0, 0, true));
    }

    @Test
    void aStartAtTheVeryEdgeOfWhatACoordinateCanHoldGetsNowhereAndDoesNotFail() {
        Passage open = Passage.builder(Grid.open(6, 6)).build();
        int most = Integer.MAX_VALUE;
        int least = Integer.MIN_VALUE;
        List<Cell> starts = List.of(
                Cell.of(most, 3),
                Cell.of(3, most),
                Cell.of(most, most),
                Cell.of(least, 3),
                Cell.of(3, least),
                Cell.of(least, least),
                Cell.of(least, most),
                Cell.of(most, least),
                Cell.of(3, least + 1),
                Cell.of(least + 1, 3));
        for (Cell lost : starts) {
            Cell beside = Cell.of(lost.x() == most ? most - 1 : lost.x() + 1, lost.y());
            Approach stay = new Approach(Optional.empty(), lost, 0, 0, false);

            Reachable reachable = assertTimeoutPreemptively(
                    Duration.ofSeconds(10), () -> Reachable.from(open, lost, SPEED, List.of(new Zone(beside, 10))));

            assertThat(reachable.canStopOn(lost)).as("%s", lost).isTrue();
            assertThat(reachable.canStopOn(beside)).as("%s", lost).isFalse();
            assertThat(assertTimeoutPreemptively(Duration.ofSeconds(10), () -> reachable.toward(Cell.of(2, 2), 5)))
                    .as("%s", lost)
                    .isEqualTo(stay);
            assertThat(assertTimeoutPreemptively(Duration.ofSeconds(10), () -> reachable.towardWithoutExits(Cell.of(2, 2), 5)))
                    .as("%s", lost)
                    .isEqualTo(stay);
            assertThat(assertTimeoutPreemptively(Duration.ofSeconds(10), () -> reachable.arrive(beside, 5)))
                    .as("%s", lost)
                    .contains(new Approach(Optional.empty(), lost, 0, 0, true));
            assertHeadedAsTheWalksToEveryCell(open, lost, beside);
        }
    }

    /**
     * The same start asked afresh, so that each question is answered by heading for its target, with the answers
     * read from the walks to every cell beside them; and the ground of a rectangle that far off laid out on its own.
     */
    private static void assertHeadedAsTheWalksToEveryCell(Passage open, Cell lost, Cell beside) {
        List<Zone> zones = List.of(new Zone(beside, 10));
        Reachable thorough = Reachable.from(open, lost, SPEED, zones).thorough();
        for (Cell target : List.of(Cell.of(2, 2), beside, lost)) {
            assertThat(Reachable.from(open, lost, SPEED, zones).toward(target, 5))
                    .as("from %s toward %s", lost, target)
                    .isEqualTo(thorough.toward(target, 5));
            assertThat(Reachable.from(open, lost, SPEED, zones).towardWithoutExits(target, 5))
                    .as("from %s toward %s, leaving no zone", lost, target)
                    .isEqualTo(thorough.towardWithoutExits(target, 5));
            assertThat(Reachable.from(open, lost, SPEED, zones).arrive(target, 5))
                    .as("from %s, arrive at %s", lost, target)
                    .isEqualTo(thorough.arrive(target, 5));
        }
        Patch far = open.patch(lost.x(), lost.y(), 1, 1);
        assertThat(far.cost(far.at(0, 0))).as("the ground at %s", lost).isZero();
    }

    @Test
    void rejectsMissingArguments() {
        Passage open = Passage.builder(Grid.open(2, 2)).build();
        Cell start = Cell.of(0, 0);
        List<Zone> none = List.of();

        assertThatThrownBy(() -> Reachable.from(null, start, SPEED, none)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> Reachable.from(open, null, SPEED, none)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> Reachable.from(open, start, SPEED, null)).isInstanceOf(NullPointerException.class);
    }

    // ---- one search, several budgets ------------------------------------------------------------------

    @Test
    void oneSearchAnswersForASmallerBudgetToo() {
        Sketch sketch = Sketch.of(
                ".S.o...T",
                "........",
                "........");
        List<Zone> zones = sketch.zones('o', 5);
        Reachable withADash = sketch.reachable(60, zones);

        // with 30 ft the walk round the reach arrives, with 25 ft only the walk through it: see the two tests above
        assertThat(withADash.within(SPEED).toward(sketch.target(), 5))
                .isEqualTo(sketch.reachable(SPEED, zones).toward(sketch.target(), 5))
                .extracting(Approach::feet, Approach::exits, Approach::arrives)
                .containsExactly(30, 0, true);
        assertThat(withADash.within(25).toward(sketch.target(), 5))
                .isEqualTo(sketch.reachable(25, zones).toward(sketch.target(), 5))
                .extracting(Approach::feet, Approach::exits, Approach::arrives)
                .containsExactly(25, 1, true);
        // and a cell that 60 ft reaches is out of reach again
        Cell farCorner = Cell.of(7, 2);
        assertThat(withADash.canStopOn(farCorner)).isTrue();
        assertThat(withADash.within(25).canStopOn(farCorner)).isFalse();
        assertThat(withADash.within(25).routeTo(farCorner)).isEmpty();
    }

    @Test
    void aSmallerBudgetOfASmallerBudgetAndTheSameBudgetAreAnsweredAsWell() {
        Sketch sketch = Sketch.of("S....T");
        Reachable reachable = sketch.reachable(SPEED);

        assertThat(reachable.within(SPEED).toward(sketch.target(), 5)).isEqualTo(reachable.toward(sketch.target(), 5));
        assertThat(reachable.within(20).within(10).canStopOn(Cell.of(2, 0))).isTrue();
        assertThat(reachable.within(20).within(10).canStopOn(Cell.of(3, 0))).isFalse();
        assertThat(reachable.within(34).canStopOn(Cell.of(4, 0))).isTrue();
        assertThat(reachable.within(-5).canStopOn(Cell.of(1, 0))).isFalse();
        assertThat(reachable.within(-5).canStopOn(sketch.start())).isTrue();
    }

    @Test
    void aLargerBudgetThanWasSearchedIsRefused() {
        Sketch sketch = Sketch.of("S....T");
        Reachable reachable = sketch.reachable(20);
        Reachable smaller = reachable.within(10);

        assertThatThrownBy(() -> reachable.within(25))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("20 ft")
                .hasMessageContaining("25 ft");
        assertThatThrownBy(() -> smaller.within(15)).isInstanceOf(IllegalArgumentException.class);
    }

    /**
     * The differential test of {@link Reachable#within}: on random battlefields one search with a large budget is
     * asked for every smaller budget, a foot at a time, and each answer is compared with a separate search made with
     * that budget: every cell to stop on, every route, and every way of going towards four targets.
     */
    @Test
    void aSearchAskedForASmallerBudgetAgreesWithASeparateSearchAtThatBudget() {
        for (long seed = 5001; seed <= 5400; seed++) {
            RandomScene scene = seed % 4 == 0 ? RandomScene.symmetric(seed) : RandomScene.of(seed, seed % 2 == 0 ? LARGE : SMALL);
            int cellFt = scene.passage().grid().cellFt();
            Reachable large = Reachable.from(scene.passage(), scene.start(), scene.budgetFt() + 2 * cellFt, scene.zones());
            for (int budget = -cellFt; budget <= scene.budgetFt() + 2 * cellFt; budget += 1 + (int) (seed % 4)) {
                assertSame(scene, large.within(budget), budget, scene.describe(seed) + ", asked for " + budget + " ft");
            }
        }
    }

    private static void assertSame(RandomScene scene, Reachable view, int budgetFt, String scenario) {
        Reachable separate = Reachable.from(scene.passage(), scene.start(), budgetFt, scene.zones());
        Grid grid = scene.passage().grid();
        for (int y = -1; y <= grid.height(); y++) {
            for (int x = -1; x <= grid.width(); x++) {
                Cell cell = Cell.of(x, y);
                assertThat(view.canStopOn(cell)).as("%s: can stop on %s", scenario, cell).isEqualTo(separate.canStopOn(cell));
                assertThat(view.routeTo(cell)).as("%s: route to %s", scenario, cell).isEqualTo(separate.routeTo(cell));
            }
        }
        for (RandomScene.Aim aim : scene.aims()) {
            assertThat(view.toward(aim.target(), aim.rangeFt()))
                    .as("%s: toward %s", scenario, aim)
                    .isEqualTo(separate.toward(aim.target(), aim.rangeFt()));
            assertThat(view.towardWithoutExits(aim.target(), aim.rangeFt()))
                    .as("%s: toward %s leaving no zone", scenario, aim)
                    .isEqualTo(separate.towardWithoutExits(aim.target(), aim.rangeFt()));
            assertThat(view.arrive(aim.target(), aim.rangeFt()))
                    .as("%s: arrive at %s", scenario, aim)
                    .isEqualTo(separate.arrive(aim.target(), aim.rangeFt()));
        }
    }

    // ---- the open grid -------------------------------------------------------------------------------

    @Test
    void onOpenGroundEveryWalkIsTheLineWithItsDiagonalStepsFirst() {
        Grid grid = Grid.open(7, 6);
        Passage open = Passage.builder(grid).build();
        for (Cell from : cellsOf(grid)) {
            Reachable reachable = Reachable.from(open, from, 6 * FT, List.of());
            for (Cell to : cellsOf(grid)) {
                Optional<Route> expected = from.equals(to) ? Optional.empty() : Optional.of(new Route(line(from, to)));
                assertThat(reachable.routeTo(to)).as("%s to %s", from, to).isEqualTo(expected);
            }
        }
    }

    @Test
    void onOpenGroundTheCellsInReachAreThoseWithinTheBudget() {
        Grid grid = Grid.open(9, 9);
        Passage open = Passage.builder(grid).build();
        Cell centre = Cell.of(4, 4);
        for (int budget = 0; budget <= 25; budget += 5) {
            Reachable reachable = Reachable.from(open, centre, budget, List.of());
            for (Cell cell : cellsOf(grid)) {
                assertThat(reachable.canStopOn(cell))
                        .as("%s with %d ft", cell, budget)
                        .isEqualTo(grid.distanceFt(centre, cell) <= budget);
            }
        }
    }

    /** Today's straight line: a step along both axes until one of them is done, then straight on. */
    private static List<Cell> line(Cell from, Cell to) {
        List<Cell> cells = new ArrayList<>(List.of(from));
        Cell at = from;
        while (!at.equals(to)) {
            at = Cell.of(at.x() + Integer.signum(to.x() - at.x()), at.y() + Integer.signum(to.y() - at.y()));
            cells.add(at);
        }
        return cells;
    }

    private static List<Cell> cellsOf(Grid grid) {
        List<Cell> cells = new ArrayList<>();
        for (int y = 0; y < grid.height(); y++) {
            for (int x = 0; x < grid.width(); x++) {
                cells.add(Cell.of(x, y));
            }
        }
        return cells;
    }

    // ---- against the oracle --------------------------------------------------------------------------

    /**
     * Windows cut as close as can be, and never given up for the whole grid before they cover it: nearly every search
     * for a walk still to do then runs into the edge of its window and has to be widened, often several times.
     */
    private static final Reachable.Windowing TIGHT_WINDOWS = new Reachable.Windowing(0, 1);

    private static final RandomScene.Size SMALL = new RandomScene.Size(3, 5, 2, 6, 5);
    private static final RandomScene.Size SHORT_BUDGET = new RandomScene.Size(4, 7, 0, 2, 5);
    private static final RandomScene.Size SEVEN_STEPS = new RandomScene.Size(3, 4, 7, 7, 4);
    private static final RandomScene.Size LARGE = new RandomScene.Size(6, 14, 4, 12, 6);
    private static final RandomScene.Size LARGE_WITH_MANY_ZONES = new RandomScene.Size(6, 14, 4, 12, 80);

    /**
     * Brute force. On grids of at most 5 x 5 cells and budgets of at most six steps every walk within the budget is
     * walked, and every answer of the planner is compared with what the walks say.
     */
    @Test
    void agreesWithEveryWalkEnumeratedOnSmallRandomGrids() {
        for (long seed = 1; seed <= 500; seed++) {
            RandomScene scene = RandomScene.of(seed, SMALL);
            WalkOracle walks = WalkOracle.byEnumeration(scene.passage(), scene.start(), scene.budgetFt(), scene.zones());

            assertThat(WalkOracle.byDefinition(scene.passage(), scene.start(), scene.budgetFt(), scene.zones()).table())
                    .as(scene.describe(seed))
                    .isEqualTo(walks.table());
            for (Cell cell : walks.held()) {
                if (!cell.equals(scene.start())) {
                    assertThat(walks.lowestWalk(cell)).as(scene.describe(seed)).isEqualTo(walks.canonical(cell));
                }
            }
            assertAgrees(scene, walks, scene.describe(seed));
        }
    }

    /** The same with at most two steps on larger grids, where most targets are too far for one turn. */
    @Test
    void agreesWithEveryWalkEnumeratedWhenTheBudgetIsShort() {
        for (long seed = 3001; seed <= 3300; seed++) {
            RandomScene scene = RandomScene.of(seed, SHORT_BUDGET);

            assertAgrees(
                    scene,
                    WalkOracle.byEnumeration(scene.passage(), scene.start(), scene.budgetFt(), scene.zones()),
                    scene.describe(seed));
        }
    }

    /**
     * The same on grids that are their own mirror image eight times over, seen from a start in the middle. Walks
     * there come in sets that are exactly as good, so every route shows the order in which ties are broken.
     */
    @Test
    void agreesWithEveryWalkEnumeratedOnSymmetricGrids() {
        for (long seed = 4001; seed <= 4150; seed++) {
            RandomScene scene = RandomScene.symmetric(seed);

            assertAgrees(
                    scene,
                    WalkOracle.byEnumeration(scene.passage(), scene.start(), scene.budgetFt(), scene.zones()),
                    scene.describe(seed));
        }
    }

    /** The same with seven steps, where the walks number up to two million a grid, on fewer grids. */
    @Test
    void agreesWithEveryWalkEnumeratedForSevenSteps() {
        for (long seed = 1001; seed <= 1016; seed++) {
            RandomScene scene = RandomScene.of(seed, SEVEN_STEPS);

            assertAgrees(
                    scene,
                    WalkOracle.byEnumeration(scene.passage(), scene.start(), scene.budgetFt(), scene.zones()),
                    scene.describe(seed));
        }
    }

    /**
     * Beyond what can be enumerated: grids of up to 14 x 14 cells, budgets of up to twelve steps and up to 80 zones,
     * compared with the contract's rule applied cell by cell, which the test above checks against the enumeration.
     */
    @Test
    void agreesWithTheContractsRuleOnLargerRandomGrids() {
        for (long seed = 2001; seed <= 2150; seed++) {
            RandomScene scene = RandomScene.of(seed, seed % 10 == 0 ? LARGE_WITH_MANY_ZONES : LARGE);

            assertAgrees(
                    scene,
                    WalkOracle.byDefinition(scene.passage(), scene.start(), scene.budgetFt(), scene.zones()),
                    scene.describe(seed));
        }
    }

    private static void assertAgrees(RandomScene scene, WalkOracle walks, String scenario) {
        Reachable separate = Reachable.from(scene.passage(), scene.start(), scene.budgetFt(), scene.zones());
        assertAgrees(scene, walks, scenario, separate);
        int twice = 2 * Math.max(0, scene.budgetFt()) + scene.passage().grid().cellFt();
        Reachable view = Reachable.from(scene.passage(), scene.start(), twice, scene.zones()).within(scene.budgetFt());
        assertAgrees(scene, walks, scenario + ", asked of a search with " + twice + " ft", view);
    }

    private static void assertAgrees(RandomScene scene, WalkOracle walks, String scenario, Reachable reachable) {
        Set<Cell> held = walks.held();
        for (Cell cell : walks.domain()) {
            assertThat(reachable.canStopOn(cell)).as("%s: can stop on %s", scenario, cell).isEqualTo(held.contains(cell));
            if (held.contains(cell) && !cell.equals(scene.start())) {
                List<Cell> route = reachable.routeTo(cell).orElseThrow().cells();
                assertThat(route).as("%s: route to %s", scenario, cell).isEqualTo(walks.canonical(cell));
                assertThat(walks.keyOf(route)).as("%s: key of the route to %s", scenario, cell).isEqualTo(walks.best(cell));
            } else {
                assertThat(reachable.routeTo(cell)).as("%s: route to %s", scenario, cell).isEmpty();
            }
        }
        assertLeastHarm(reachable, walks, scene.start(), true, scenario);
        assertLeastHarm(reachable, walks, scene.start(), false, scenario);
        Grid grid = scene.passage().grid();
        assertThat(Reachable.from(scene.passage(), scene.start(), scene.budgetFt(), scene.zones()).stepEvaluations())
                .as("%s: step evaluations", scenario)
                .isLessThanOrEqualTo((Math.max(0, scene.budgetFt()) / grid.cellFt() + 1L) * grid.width() * grid.height() * 8);
        Reachable tight = Reachable.from(scene.passage(), scene.start(), scene.budgetFt(), scene.zones(), TIGHT_WINDOWS);
        for (RandomScene.Aim aim : scene.aims()) {
            String aiming = scenario + ", target " + aim.target() + " at " + aim.rangeFt() + " ft";
            assertApproach(reachable, walks, aim, aiming);
            assertThat(tight.toward(aim.target(), aim.rangeFt()))
                    .as("%s, in windows with no room", aiming)
                    .isEqualTo(reachable.toward(aim.target(), aim.rangeFt()));
            assertThat(tight.towardWithoutExits(aim.target(), aim.rangeFt()))
                    .as("%s, in windows with no room, leaving no zone", aiming)
                    .isEqualTo(reachable.towardWithoutExits(aim.target(), aim.rangeFt()));
        }
    }

    /** A quarter of the cells is as harmless as can be, in stripes that lie across the grid, so that there is much to choose from. */
    private static double harm(Cell cell) {
        return Math.floorMod(2 * cell.x() + 3 * cell.y(), 4);
    }

    /** The least harmful cell it can end on; of equals the one with the best walk, then by row and column. */
    private static void assertLeastHarm(Reachable reachable, WalkOracle walks, Cell start, boolean unprovoked, String scenario) {
        Cell expected = walks.held().stream()
                .filter(cell -> cell.equals(start) || !unprovoked || walks.best(cell).exits() == 0)
                .min(Comparator.comparingDouble(ReachableTest::harm).thenComparing(walks::best).thenComparing(Cell::y).thenComparing(Cell::x))
                .orElseThrow();
        WalkOracle.Key key = walks.best(expected);
        assertThat(reachable.toLeast(ReachableTest::harm, unprovoked)).as("%s, to the least harm, unprovoked: %s", scenario, unprovoked)
                .isEqualTo(new Approach(reachable.routeTo(expected), expected, key.feet(), key.exits(), true));
    }

    private static void assertApproach(Reachable reachable, WalkOracle walks, RandomScene.Aim aim, String scenario) {
        for (Cell cell : walks.domain()) {
            assertThat(Reachable.isGoal(walks.grid(), cell, aim.target(), aim.rangeFt()))
                    .as("%s: is %s a goal cell", scenario, cell)
                    .isEqualTo(walks.isGoal(cell, aim.target(), aim.rangeFt()));
        }
        WalkOracle.Expected expected = walks.toward(aim.target(), aim.rangeFt(), false);

        Approach approach = reachable.toward(aim.target(), aim.rangeFt());

        assertThat(approach).as(scenario).isEqualTo(approachTo(reachable, walks, expected));
        assertThat(reachable.arrive(aim.target(), aim.rangeFt()))
                .as(scenario)
                .isEqualTo(expected.goalHeld() ? Optional.of(approach) : Optional.empty());
        assertThat(reachable.towardWithoutExits(aim.target(), aim.rangeFt()))
                .as("%s, leaving no zone", scenario)
                .isEqualTo(approachTo(reachable, walks, walks.toward(aim.target(), aim.rangeFt(), true)));
    }

    private static Approach approachTo(Reachable reachable, WalkOracle walks, WalkOracle.Expected expected) {
        WalkOracle.Key key = walks.best(expected.destination());
        return new Approach(
                reachable.routeTo(expected.destination()), expected.destination(), key.feet(), key.exits(), expected.arrives());
    }

    // ---- cost ----------------------------------------------------------------------------------------

    /**
     * The search must follow the budget, not the grid. On a grid of a million cells a turn's movement reaches at most
     * the 13 x 13 cells round the start. With no zone about, one walk is kept for each of them, and each of the 121
     * that has movement left is tried in eight directions: 968 steps weighed, where a search over the whole grid
     * would weigh millions. A zone adds walks only for the cells that can be reached both through it and round it.
     * Counting steps instead of timing them keeps this exact on any machine.
     */
    @Test
    void theSearchFollowsTheBudgetAndNotTheSizeOfTheGrid() {
        Grid vast = Grid.open(1000, 1000);
        Cell start = Cell.of(500, 500);
        Passage passage = Passage.builder(vast).blocked(Cell.of(503, 500)).build();

        assertThat(Reachable.from(Passage.builder(vast).build(), start, SPEED, List.of()).stepEvaluations())
                .isEqualTo(8 * 121);

        Reachable reachable = Reachable.from(passage, start, SPEED, List.of(new Zone(Cell.of(503, 500), 5)));

        assertThat(reachable.stepEvaluations()).isLessThanOrEqualTo(2 * 8 * 121);
        assertThat(reachable.routeTo(Cell.of(506, 494))).contains(new Route(line(start, Cell.of(506, 494))));
        assertThat(reachable.canStopOn(Cell.of(507, 500))).isFalse();
        assertThat(reachable.arrive(Cell.of(503, 500), 5).orElseThrow().destination()).isEqualTo(Cell.of(502, 500));
        assertThat(reachable.groundCells()).isZero();
        // six cells east is as near as it gets; the walks there that leave no reach end two rows up or two rows down
        assertThat(reachable.toward(Cell.of(520, 500), 5).destination()).isEqualTo(Cell.of(506, 498));
        assertThat(reachable.toward(Cell.of(900, 500), 5).destination()).isEqualTo(Cell.of(506, 498));
    }

    /**
     * The search for the walk still to do follows a window round the creature's cells and the target, not the grid.
     * Here the target is 14 cells beyond the cells the creature can get to, on a grid of a million: the window is
     * those cells and the goal cells with 16 cells of room, 60 x 45 cells, laid out once and kept.
     */
    @Test
    void theWalkStillToDoIsSearchedForInAWindowAndNotOverTheGrid() {
        Grid vast = Grid.open(1000, 1000);
        Reachable reachable = Reachable.from(Passage.builder(vast).build(), Cell.of(500, 500), SPEED, List.of());
        Approach sixCellsEast =
                new Approach(Optional.of(new Route(line(Cell.of(500, 500), Cell.of(506, 500)))), Cell.of(506, 500), 30, 0, false);

        assertThat(reachable.toward(Cell.of(520, 500), 5)).isEqualTo(sixCellsEast);
        assertThat(reachable.groundCells()).isEqualTo(60 * 45);

        assertThat(reachable.toward(Cell.of(520, 500), 5)).isEqualTo(sixCellsEast);
        assertThat(reachable.towardWithoutExits(Cell.of(520, 500), 5)).isEqualTo(sixCellsEast);
        assertThat(reachable.groundCells()).as("the same window is not laid out again").isEqualTo(60 * 45);
    }

    /**
     * A window is widened when a walk round its outside could be shorter than what was found inside it. A wall 41
     * cells long stands between the creature and its target, 4 cells apart: the first window, 23 x 21 cells, shows no
     * way at all, and the second is the whole grid, in which the way round the wall's north end is found.
     */
    @Test
    void aWindowIsWidenedWhenTheWayRunsRoundItsOutside() {
        Grid.Builder terrain = Grid.builder(60, 60);
        for (int y = 10; y <= 50; y++) {
            terrain.wall(Cell.of(9, y));
        }
        Grid grid = terrain.build();
        Cell start = Cell.of(5, 30);
        Cell target = Cell.of(13, 30);
        Reachable reachable = Reachable.from(Passage.builder(grid).blocked(target).build(), start, 15, List.of());

        // round the north end and round the south end are equally long, 190 ft from the row three cells up or down
        assertThat(reachable.toward(target, 5))
                .isEqualTo(new Approach(
                        Optional.of(new Route(line(start, Cell.of(5, 27)))), Cell.of(5, 27), 15, 0, false));
        assertThat(reachable.groundCells()).isEqualTo(23 * 21 + 62 * 62);
    }

    /**
     * The same with the way round running by the window's east or west side only. The grid is nine rows high, so the
     * first window, 13 cells wide, spans it from top to bottom: nothing lies beyond its top or bottom. A wall 81 cells
     * long lies across between the creature and its target, and the way runs round its west or east end, far outside
     * the window. The sides of a window have to be fenced like its top and bottom, or the search would take them for
     * the edge of the grid and find no way at all.
     */
    @Test
    void aWindowIsWidenedWhenTheWayRunsRoundItsEastOrWestSide() {
        Grid.Builder terrain = Grid.builder(200, 9);
        for (int x = 60; x <= 140; x++) {
            terrain.wall(Cell.of(x, 4));
        }
        Grid grid = terrain.build();
        Cell start = Cell.of(100, 2);
        Cell target = Cell.of(100, 6);
        Reachable reachable = Reachable.from(Passage.builder(grid).blocked(target).build(), start, 15, List.of());

        // round the west end and round the east end are equally long, 390 ft from the cell three to the west or east
        assertThat(reachable.toward(target, 5))
                .isEqualTo(new Approach(
                        Optional.of(new Route(line(start, Cell.of(97, 2)))), Cell.of(97, 2), 15, 0, false));
    }

    /**
     * Two targets as far to the east as to the west give two windows of one size in different places. The view of the
     * ground kept for the first must not be taken for the second's.
     */
    @Test
    void aSearchAskedAboutATargetToTheEastAndThenOneToTheWestLaysOutBothWindows() {
        Grid vast = Grid.open(1000, 1000);
        Cell start = Cell.of(500, 500);
        Reachable reachable = Reachable.from(Passage.builder(vast).build(), start, SPEED, List.of());

        assertThat(reachable.toward(Cell.of(520, 500), 5))
                .isEqualTo(new Approach(
                        Optional.of(new Route(line(start, Cell.of(506, 500)))), Cell.of(506, 500), 30, 0, false));
        assertThat(reachable.toward(Cell.of(480, 500), 5))
                .isEqualTo(new Approach(
                        Optional.of(new Route(line(start, Cell.of(494, 500)))), Cell.of(494, 500), 30, 0, false));
        assertThat(reachable.groundCells()).as("two windows of 60 x 45 cells").isEqualTo(2 * 60 * 45);
    }

    /**
     * A target ringed by opponents, the west side of the ring on difficult ground. No goal cell is free, so the
     * creature closes up to the cell from which the walk onto a goal cell is shortest, and stepping onto a goal cell
     * an opponent stands on costs what its ground costs. From where it stands, west of the ring, that last step is
     * onto difficult ground: 10 ft. From the cell to its south-east the last step is onto the plain south side: 5 ft.
     * So it moves there. Were the taken cell counted as plain ground, staying put would be as good, and it would stay.
     */
    @Test
    void aGoalCellAnOpponentStandsOnIsSteppedOntoAtTheCostOfItsGround() {
        Cell target = Cell.of(3, 2);
        Grid grid = Grid.builder(7, 7).fillRect(2, 1, 1, 3, null, true).build();
        Passage.Builder marks = Passage.builder(grid);
        for (int y = 1; y <= 3; y++) {
            for (int x = 2; x <= 4; x++) {
                marks.blocked(Cell.of(x, y));
            }
        }
        Cell start = Cell.of(1, 3);
        Reachable reachable = Reachable.from(marks.build(), start, 5, List.of());

        assertThat(reachable.arrive(target, 5)).isEmpty();
        assertThat(reachable.toward(target, 5))
                .isEqualTo(new Approach(
                        Optional.of(new Route(List.of(start, Cell.of(2, 4)))), Cell.of(2, 4), 5, 0, false));
    }

    /**
     * A timing check with a very wide margin, to catch a search that has lost its bound, not one that is a little
     * slower: the step counts above do that exactly. It measures planning one move on the 22 x 14 party map with 36
     * creatures on it: the walks of a hero with 30 reaches to mind and of a goblin with six, each followed by the
     * approach to an opponent across the map. The best of five rounds of 200 such pairs is taken, after a warm-up, so
     * that a pause of the machine in one round does not count.
     *
     * <p>On the machine this was written on (four cores at 2.1 GHz) a pair took 40 to 46 microseconds in the test JVM
     * with coverage instrumentation, and 90 to 220 while other builds kept the machine at a load of twelve. The bound
     * is 10 milliseconds a pair: over two hundred times the first and nearly fifty times the worst, so a slow or
     * crowded machine passes, while a search that weighed every cell of the grid for every cell it walked, or that
     * did not stop, would not.
     */
    @Test
    void planningAMoveOnThePartyMapTakesMicrosecondsNotMilliseconds() {
        PartyMap map = new PartyMap();
        for (int i = 0; i < 300; i++) {
            map.planBothMoves();
        }
        long best = Long.MAX_VALUE;
        for (int round = 0; round < 5; round++) {
            long began = System.nanoTime();
            for (int i = 0; i < 200; i++) {
                map.planBothMoves();
            }
            best = Math.min(best, System.nanoTime() - began);
        }

        assertThat(best / 200).as("nanoseconds to plan a hero's and a goblin's move").isLessThan(10_000_000);
    }

    /** The party map of the scenario library: six heroes on the left, 30 goblins on the right. */
    private static final class PartyMap {

        private final Grid grid = Grid.open(22, 14);
        private final List<Cell> heroes =
                List.of(Cell.of(1, 5), Cell.of(1, 7), Cell.of(1, 9), Cell.of(2, 6), Cell.of(2, 8), Cell.of(2, 4));
        private final List<Cell> goblins = new ArrayList<>();

        PartyMap() {
            for (int x = 18; x <= 20; x++) {
                for (int y = 2; y <= 11; y++) {
                    goblins.add(Cell.of(x, y));
                }
            }
        }

        /** Plans a hero's move towards a goblin and a goblin's towards a hero; the answers are checked for sense. */
        void planBothMoves() {
            Approach hero = plan(heroes, goblins, heroes.get(0), goblins.get(4));
            Approach goblin = plan(goblins, heroes, goblins.get(4), heroes.get(0));
            assertThat(hero.feet()).isEqualTo(SPEED);
            assertThat(goblin.feet()).isEqualTo(SPEED);
        }

        private Approach plan(List<Cell> allies, List<Cell> opponents, Cell mover, Cell target) {
            Passage.Builder marks = Passage.builder(grid);
            allies.stream().filter(ally -> !ally.equals(mover)).forEach(marks::shared);
            opponents.forEach(marks::blocked);
            List<Zone> zones = opponents.stream().map(opponent -> new Zone(opponent, 5)).toList();
            return Reachable.from(marks.build(), mover, SPEED, zones).toward(target, 5);
        }
    }
}
