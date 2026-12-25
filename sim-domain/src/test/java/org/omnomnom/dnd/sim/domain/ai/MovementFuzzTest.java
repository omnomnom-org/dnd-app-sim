package org.omnomnom.dnd.sim.domain.ai;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import org.junit.jupiter.api.Test;
import org.omnomnom.dnd.sim.domain.combat.AttackKind;
import org.omnomnom.dnd.sim.domain.combat.AttackProfile;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.CombatantSpec;
import org.omnomnom.dnd.sim.domain.combat.Encounter;
import org.omnomnom.dnd.sim.domain.combat.Feature;
import org.omnomnom.dnd.sim.domain.combat.FeatureFactory;
import org.omnomnom.dnd.sim.domain.combat.HitEffect;
import org.omnomnom.dnd.sim.domain.combat.LegendaryOption;
import org.omnomnom.dnd.sim.domain.combat.OnHitContext;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.event.EventSink;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.grid.Grid;
import org.omnomnom.dnd.sim.domain.grid.GridMath;
import org.omnomnom.dnd.sim.domain.rng.LabeledRandom;
import org.omnomnom.dnd.sim.domain.scenario.MapLayout;
import org.omnomnom.dnd.sim.domain.scenario.Maps;

/**
 * Four hundred seeded fights of random creatures on the three maps, played by the default policy, with the rule of one
 * creature to a cell checked after every event. The creatures are made to stress movement: reaches of 5, 10 and 15 ft,
 * archers, Speeds from 20 to 50 ft, blows that paralyze or knock down (so walks are cut short), blows that drop a
 * mover, and bosses whose
 * legendary options walk or teleport. They start anywhere on the map, mixed together.
 */
class MovementFuzzTest {

    private static final int FIGHTS = 1200;
    private static final int ROUND_CAP = 30;

    /** Leaves what its owner hits with the condition, on a failed Constitution save against 13. */
    private static Feature blow(Condition condition) {
        return new Feature() {
            @Override
            public String id() {
                return condition.code() + "-blow";
            }

            @Override
            public Optional<HitEffect> onHitEffect(OnHitContext ctx) {
                return Optional.of(new HitEffect(Ability.CON, 13, condition));
            }
        };
    }

    /** What was seen over all the fights, so that the test can show it looked at something. */
    private static final class Seen {
        int walks;
        int teleports;
        int putBack;
        int strikes;
        int strikesThatHit;
        int crowdedTurns;
    }

    /** Checks one fight as its events arrive. */
    private static final class Watch implements EventSink {
        private final long seed;
        private final Grid grid;
        private final List<Combatant> all;
        private final Map<String, Combatant> byId = new HashMap<>();
        private final Seen seen;
        /** The creature whose last logged stretch ended on an occupied cell: it is in the middle of a walk. */
        private String walking;

        Watch(long seed, Grid grid, List<Combatant> all, Seen seen) {
            this.seed = seed;
            this.grid = grid;
            this.all = all;
            this.seen = seen;
            all.forEach(c -> byId.put(c.id(), c));
        }

        @Override
        public void accept(CombatEvent event) {
            if (event instanceof CombatEvent.Move move) {
                check(move);
            } else if (event instanceof CombatEvent.Opportunity(String attacker, String target, boolean hit, int damage, int taken)) {
                assertThat(byId.get(attacker).side()).as("seed %d: %s strikes an opponent", seed, attacker).isNotEqualTo(byId.get(target).side());
                assertThat(hit).as("seed %d: a strike that hits deals damage, and one that deals damage hit", seed).isEqualTo(damage > 0);
                seen.strikes++;
                seen.strikesThatHit += hit ? 1 : 0;
            }
            boolean betweenWalks = event instanceof CombatEvent.Turn || event instanceof CombatEvent.Round || event instanceof CombatEvent.End;
            checkCells(event, betweenWalks);
        }

        private void check(CombatEvent.Move move) {
            Combatant mover = byId.get(move.id());
            List<Cell> path = move.path();
            assertThat(path)
                    .as("seed %d: %s", seed, move)
                    .hasSizeGreaterThanOrEqualTo(2)
                    .startsWith(move.from())
                    .endsWith(move.to())
                    .allMatch(grid::isPassable);
            assertThat(mover.position()).as("seed %d: the mover stands where %s ends", seed, move).isEqualTo(move.to());
            boolean stepByStep = true;
            for (int i = 1; i < path.size(); i++) {
                stepByStep &= GridMath.isAdjacent(path.get(i - 1), path.get(i));
            }
            if (!stepByStep) {
                assertThat(path).as("seed %d: a move that is not step by step is a teleport: %s", seed, move).hasSize(2);
                assertThat(move.costFt()).isEqualTo(grid.distanceFt(move.from(), move.to()));
                seen.teleports++;
            } else if (move.costFt() == 0) {
                seen.putBack++;
            } else {
                assertThat(move.costFt()).as("seed %d: %s", seed, move).isBetween(5 * (path.size() - 1), 10 * (path.size() - 1));
                seen.walks++;
            }
            walking = sharesACell(mover) ? mover.id() : null;
        }

        private boolean sharesACell(Combatant creature) {
            return all.stream().anyMatch(o -> o != creature && !o.dead() && o.position().equals(creature.position()));
        }

        /** No creature on a wall; no two on a cell, but for the one creature that is in the middle of its walk. */
        private void checkCells(CombatEvent event, boolean betweenWalks) {
            Map<Cell, Combatant> standing = new HashMap<>();
            int near = 0;
            for (Combatant c : all) {
                if (c.dead()) {
                    continue;
                }
                assertThat(grid.isPassable(c.position())).as("seed %d: %s stands on ground after %s", seed, c.id(), event).isTrue();
                Combatant other = standing.put(c.position(), c);
                if (other != null) {
                    assertThat(betweenWalks).as("seed %d: %s and %s share %s after %s", seed, other.id(), c.id(), c.position(), event).isFalse();
                    assertThat(List.of(other.id(), c.id()))
                            .as("seed %d: %s and %s share %s after %s, and neither is in the middle of a walk", seed, other.id(), c.id(),
                                    c.position(), event)
                            .contains(walking);
                }
                near += c.isConscious() ? 1 : 0;
            }
            if (betweenWalks && near > 10) {
                seen.crowdedTurns++;
            }
        }
    }

    private static AttackProfile melee(Random random, int reachFt) {
        int damage = random.nextInt(5) == 0 ? 40 : 2 + random.nextInt(8);
        return AttackProfile.builder("Blade " + reachFt, AttackKind.MELEE, 3 + random.nextInt(8), Dice.of(1, 6, damage), DamageType.SLASHING)
                .reachFt(reachFt)
                .build();
    }

    private static AttackProfile bow(Random random) {
        return AttackProfile.builder("Bow", AttackKind.RANGED, 3 + random.nextInt(6), Dice.of(1, 6, 1 + random.nextInt(4)), DamageType.PIERCING)
                .rangeFt(30 + 10 * random.nextInt(6))
                .build();
    }

    private static List<AttackProfile> attacks(Random random) {
        return switch (random.nextInt(6)) {
            case 0 -> List.of(bow(random));
            case 1 -> List.of(melee(random, 5), bow(random));
            case 2 -> List.of(melee(random, 10));
            case 3 -> List.of(melee(random, 15), melee(random, 5));
            default -> List.of(melee(random, 5));
        };
    }

    private static Combatant creature(Random random, String id, Side side, Cell at) {
        int[] speeds = {20, 30, 30, 30, 40, 50};
        List<AttackProfile> attacks = attacks(random);
        CombatantSpec.Builder spec = CombatantSpec.builder(id, id, side, 5,
                        AbilityScores.of(10, 6 + random.nextInt(14), 8 + random.nextInt(10), 10, 10, 10), 8 + random.nextInt(11),
                        8 + random.nextInt(73))
                .speedFt(speeds[random.nextInt(speeds.length)])
                .attacks(attacks)
                .position(at);
        if (random.nextInt(5) == 0) {
            spec.features(List.of(FeatureFactory.shared(blow(random.nextBoolean() ? Condition.PARALYZED : Condition.PRONE))));
        }
        if (side == Side.ENEMY && random.nextInt(6) == 0) {
            boolean walks = random.nextBoolean();
            spec.legendaryActions(2).legendaryOptions(List.of(new LegendaryOption(walks ? "Lunge" : "Blink", attacks, 15 + 5 * random.nextInt(4), walks)));
        }
        return new Combatant(spec.build());
    }

    private static List<Combatant> creatures(Random random, Grid grid) {
        List<Cell> ground = new ArrayList<>();
        for (int y = 0; y < grid.height(); y++) {
            for (int x = 0; x < grid.width(); x++) {
                if (grid.isPassable(new Cell(x, y))) {
                    ground.add(new Cell(x, y));
                }
            }
        }
        Collections.shuffle(ground, random);
        List<Combatant> all = new ArrayList<>();
        int heroes = 2 + random.nextInt(4);
        int enemies = 2 + random.nextInt(11);
        for (int i = 0; i < heroes; i++) {
            all.add(creature(random, "hero-" + i, Side.PARTY, ground.get(all.size())));
        }
        for (int i = 0; i < enemies; i++) {
            all.add(creature(random, "enemy-" + i, Side.ENEMY, ground.get(all.size())));
        }
        return all;
    }

    @Test
    void inRandomFightsNoTwoCreaturesShareACellOutsideAWalkAndNoneStandsOnAWall() {
        Seen seen = new Seen();
        for (long seed = 1; seed <= FIGHTS; seed++) {
            MapLayout map = Maps.all().get((int) (seed % Maps.all().size()));
            List<Combatant> all = creatures(new Random(seed), map.grid());
            Watch watch = new Watch(seed, map.grid(), all, seen);

            Encounter.builder(map.grid(), all, new LabeledRandom(seed)).policyFor(c -> TacticalPolicy.DEFAULT).sink(watch).build().run(ROUND_CAP);

            watch.checkCells(new CombatEvent.End(0, null), true);
        }
        // the fights did what the check is there for: walks, teleports, strikes that hit, movers put back off a cell
        // they could not stay on, and crowded fields. There are fewer strikes than when a creature took whatever its
        // walk provoked (over 200 then): it now goes round a reach, or stays, unless it can afford the attack.
        assertThat(seen.walks).isGreaterThan(2000);
        assertThat(seen.teleports).isGreaterThan(20);
        assertThat(seen.strikes).isGreaterThan(100);
        assertThat(seen.strikesThatHit).isGreaterThan(50);
        assertThat(seen.putBack).isPositive();
        assertThat(seen.crowdedTurns).isGreaterThan(500);
    }
}
