package org.omnomnom.dnd.sim.domain.combat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.omnomnom.dnd.sim.domain.combat.Skirmish.at;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.grid.Grid;
import org.omnomnom.dnd.sim.domain.grid.Passage;
import org.omnomnom.dnd.sim.domain.grid.Route;

/** Where a creature runs to is told in {@link CompulsionsTest}; here, that the short search and the full one agree on whether it can. */
class FlightTest {

    private static final int WIDTH = 11;
    private static final int HEIGHT = 9;
    private static final int FIGHTS = 600;

    /** What stands on the ground beside the runner and whom it runs from. */
    private enum Crowd { NOBODY, FRIENDS, FOES, BOTH }

    /** A ground with walls and rubble on it, from open to so full that hardly a way is left, and creatures on what is free. */
    private static final class Ground {
        private final Random random;
        private final Skirmish skirmish;
        private final Combatant runner;
        private final Combatant dragon;

        Ground(long seed, Crowd crowd) {
            this.random = new Random(seed);
            double walls = random.nextDouble() * 0.6;
            Grid.Builder ground = Grid.builder(WIDTH, HEIGHT);
            List<Cell> free = new ArrayList<>();
            for (int i = 0; i < WIDTH * HEIGHT; i++) {
                Cell cell = at(i % WIDTH, i / WIDTH);
                if (random.nextDouble() < walls) {
                    ground.wall(cell);
                } else {
                    free.add(cell);
                    if (random.nextInt(4) == 0) {
                        ground.fillRect(cell.x(), cell.y(), 1, 1, null, true);
                    }
                }
            }
            Collections.shuffle(free, random);
            this.runner = Skirmish.hero("runner", 50, free.get(0));
            this.dragon = Skirmish.foe("dragon", free.get(1));
            List<Combatant> all = new ArrayList<>(List.of(runner, dragon));
            int others = crowd == Crowd.NOBODY ? 0 : random.nextInt(free.size() / 2);
            for (Cell cell : free.stream().skip(2).limit(others).toList()) {
                boolean friend = crowd == Crowd.FRIENDS || crowd == Crowd.BOTH && random.nextBoolean();
                all.add(new Combatant(Skirmish.spec("other " + cell, friend ? Side.PARTY : Side.ENEMY, 50, cell)
                        .attacks(List.of(Skirmish.melee("Claw", 5, 3))).build()));
            }
            if (all.size() > 2 && random.nextBoolean()) {
                runner.effects().apply(EffectSpec.of(all.getLast().id(), "Scare", Ending.OPEN, Condition.FRIGHTENED), 0);
            }
            this.skirmish = Skirmish.on(ground.build(), all.toArray(Combatant[]::new));
        }

        Flight flight() {
            return new Flight(skirmish.ctx(), runner, List.of(dragon));
        }

        /** The best end of all walks there are within the budget, each of them walked; empty when none is farther off than the start. */
        Optional<Walked> bestOfAll(int budgetFt) {
            Grid grid = skirmish.ctx().grid();
            Passage passage = MovementRules.passageFor(skirmish.ctx(), runner);
            Set<Walked> all = new HashSet<>();
            Deque<Walked> next = new ArrayDeque<>(List.of(new Walked(runner.position(), 0, 0, 0)));
            while (!next.isEmpty()) {
                Walked so = next.remove();
                for (Cell to : neighbours(so.end())) {
                    if (passage.canEnter(to) && !comesNearerToAFear(grid, so.end(), to)) {
                        Walked then = so.on(to, passage.costFt(to), exits(so.end(), to));
                        if (then.spentFt() <= budgetFt && all.add(then)) {
                            next.add(then);
                        }
                    }
                }
            }
            int hereFt = grid.distanceFt(runner.position(), dragon.position());
            return all.stream()
                    .filter(walk -> passage.canStop(walk.end()) && grid.distanceFt(walk.end(), dragon.position()) > hereFt)
                    .min(Comparator.comparingInt((Walked walk) -> -grid.distanceFt(walk.end(), dragon.position()))
                            .thenComparingInt(Walked::exits).thenComparingInt(Walked::spentFt).thenComparingInt(Walked::diagonals)
                            .thenComparingInt(walk -> walk.end().y()).thenComparingInt(walk -> walk.end().x()));
        }

        /** What a way comes to. */
        Walked walked(Route way) {
            Passage passage = MovementRules.passageFor(skirmish.ctx(), runner);
            Walked so = new Walked(way.cells().getFirst(), 0, 0, 0);
            for (Cell to : way.cells().subList(1, way.cells().size())) {
                so = so.on(to, passage.costFt(to), exits(so.end(), to));
            }
            return so;
        }

        private static List<Cell> neighbours(Cell at) {
            return IntStream.range(0, 9).filter(i -> i != 4).mapToObj(i -> at(at.x() + i % 3 - 1, at.y() + i / 3 - 1)).toList();
        }

        private boolean comesNearerToAFear(Grid grid, Cell from, Cell to) {
            return Stream.concat(Stream.of(dragon), MovementRules.fearedBy(skirmish.ctx(), runner).stream())
                    .anyMatch(feared -> grid.distanceFt(to, feared.position()) < grid.distanceFt(from, feared.position()));
        }

        private int exits(Cell from, Cell to) {
            return (int) MovementRules.threatsTo(skirmish.ctx(), runner).stream()
                    .filter(threat -> threat.zone().covers(from, skirmish.ctx().grid()) && !threat.zone().covers(to, skirmish.ctx().grid())).count();
        }
    }

    /** Where a walk ends and what it cost: movement, reaches that it left, diagonal steps. */
    private record Walked(Cell end, int spentFt, int exits, int diagonals) {

        Walked on(Cell to, int costFt, int left) {
            return new Walked(to, spentFt + costFt, exits + left, diagonals + (to.x() != end.x() && to.y() != end.y() ? 1 : 0));
        }
    }

    @ParameterizedTest
    @EnumSource(Crowd.class)
    void theShortSearchAnswersAsTheFullOneDoes(Crowd crowd) {
        int ways = 0;
        for (int seed = 0; seed < FIGHTS; seed++) {
            Ground ground = new Ground(seed, crowd);
            int budgetFt = 5 * ground.random.nextInt(9) + ground.random.nextInt(5);
            boolean leadsAnywhere = ground.flight().leadsAnywhere(budgetFt);
            assertThat(leadsAnywhere).as("%s, ground %d, %d ft", crowd, seed, budgetFt).isEqualTo(ground.flight().farthest(budgetFt).isPresent());
            ways += leadsAnywhere ? 1 : 0;
        }
        assertThat(ways).as("both answers come up").isBetween(FIGHTS / 10, FIGHTS * 9 / 10);
    }

    /** The search follows no walk that is worse than one it has. Here every walk there is is walked, and the best of them is the one it finds. */
    @ParameterizedTest
    @EnumSource(Crowd.class)
    void itRunsTheBestOfAllWays(Crowd crowd) {
        int exits = 0;
        for (int seed = 0; seed < FIGHTS / 4; seed++) {
            Ground ground = new Ground(seed, crowd);
            int budgetFt = 5 * ground.random.nextInt(8);
            Optional<Walked> best = ground.bestOfAll(budgetFt);
            assertThat(ground.flight().farthest(budgetFt).map(ground::walked)).as("%s, ground %d, %d ft", crowd, seed, budgetFt).isEqualTo(best);
            exits += best.map(Walked::exits).orElse(0);
        }
        assertThat(exits > 0).as("some ways lead out of a reach").isEqualTo(crowd == Crowd.FOES || crowd == Crowd.BOTH);
    }

    /** The only cell farther off lies behind rubble: 10 ft of movement, and 5 ft are not enough. */
    @Test
    void itAsksWhatTheWayCosts() {
        Grid.Builder ground = Grid.builder(4, 1).fillRect(2, 0, 1, 1, null, true);
        Combatant runner = Skirmish.hero("runner", 50, at(1, 0));
        Combatant dragon = Skirmish.foe("dragon", at(0, 0));
        Flight flight = new Flight(Skirmish.on(ground.build(), runner, dragon).ctx(), runner, List.of(dragon));

        assertThat(flight.leadsAnywhere(5)).isFalse();
        assertThat(flight.leadsAnywhere(10)).isTrue();
    }

    /** A friend may be passed and not stood on: with one on the next cell the way has to lead beyond it, and in a dead end it leads nowhere. */
    @Test
    void itAsksWhereItCanStop() {
        Combatant runner = Skirmish.hero("runner", 50, at(1, 0));
        Combatant friend = Skirmish.hero("friend", 50, at(2, 0));
        Combatant dragon = Skirmish.foe("dragon", at(0, 0));

        assertThat(new Flight(Skirmish.on(Grid.open(4, 1), runner, friend, dragon).ctx(), runner, List.of(dragon)).leadsAnywhere(30)).isTrue();
        assertThat(new Flight(Skirmish.on(Grid.open(3, 1), runner, friend, dragon).ctx(), runner, List.of(dragon)).leadsAnywhere(30)).isFalse();
    }
}
