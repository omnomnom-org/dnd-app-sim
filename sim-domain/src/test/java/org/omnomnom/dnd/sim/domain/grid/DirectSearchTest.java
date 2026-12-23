package org.omnomnom.dnd.sim.domain.grid;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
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

        assertThat(tally.headed).as("of %s questions, those answered by heading for the target", tally.asked).isPositive();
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

        assertThat(tally.headed).as("of %s questions, those answered by heading for the target", tally.asked).isPositive();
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
}
