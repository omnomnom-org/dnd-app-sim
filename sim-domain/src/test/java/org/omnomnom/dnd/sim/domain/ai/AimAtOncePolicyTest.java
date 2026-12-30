package org.omnomnom.dnd.sim.domain.ai;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.Random;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.omnomnom.dnd.sim.domain.combat.Aim;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.CombatantSpec;
import org.omnomnom.dnd.sim.domain.combat.Encounter;
import org.omnomnom.dnd.sim.domain.combat.Outlook;
import org.omnomnom.dnd.sim.domain.combat.SaveAction;
import org.omnomnom.dnd.sim.domain.combat.TurnPolicy;
import org.omnomnom.dnd.sim.domain.combat.spell.Spell;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellKind;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Area;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.grid.Grid;
import org.omnomnom.dnd.sim.domain.grid.GridMath;
import org.omnomnom.dnd.sim.domain.rng.LabeledRandom;

/**
 * The aim of a spell ({@link AreaSpellTactics}) and of an action like a breath ({@link Aim#best}) is left where it is as soon as nothing
 * can be worth more. Here that is held against a look at
 * every way to aim it, on drawn fields: the aim that is taken is worth as much as the best there is, and each creature is worth an amount
 * of its own.
 */
class AimAtOncePolicyTest {

    private static final Grid FIELD = Grid.open(30, 16);
    private static final int FT = 5;
    private static final int FIELDS = 600;

    /** Those of the field that are not the caster, and what each is worth to catch or costs to catch. */
    private record Drawn(Combatant mage, List<Combatant> enemies, List<Combatant> friends, Map<String, Double> amounts)
            implements AreaSpellTactics.Measure {

        @Override
        public double worth(Combatant opponent) {
            return amounts.get(opponent.id());
        }

        @Override
        public double harm(Combatant friend) {
            return amounts.get(friend.id());
        }

        /** What an aim at this cell is worth, by the shape alone. */
        double at(Area area, Cell aim) {
            return enemies.stream().filter(one -> area.covers(mage.position(), aim, one.position(), FT)).mapToDouble(this::worth).sum()
                    - friends.stream().filter(one -> area.covers(mage.position(), aim, one.position(), FT)).mapToDouble(this::harm).sum();
        }

        /** The opponents near enough to be aimed at. */
        List<Combatant> inRange(Area area) {
            return enemies.stream().filter(one -> GridMath.distanceFt(mage.position(), one.position(), FT) <= area.aimedReachFt()).toList();
        }

        /**
         * The cells that there are to aim at besides the opponents: every cell of the field for a sphere. A cone or a line is
         * pointed through the cells five steps off ({@link org.omnomnom.dnd.sim.domain.grid.Placings}).
         */
        private Stream<Cell> points(Area area) {
            return area instanceof Area.Sphere
                    ? GridMath.cellsWithin(mage.position(), 30 * FT, FT).stream().filter(FIELD::inBounds)
                    : GridMath.cellsWithin(mage.position(), 5, 1).stream().filter(cell -> GridMath.stepDistance(mage.position(), cell) == 5);
        }

        /** Whether an aim at this cell catches an opponent. */
        boolean wins(Area area, Cell aim) {
            return enemies.stream().anyMatch(one -> area.covers(mage.position(), aim, one.position(), FT));
        }

        /** The best that there is at a point. */
        double atAPoint(Area area) {
            return points(area).mapToDouble(aim -> at(area, aim)).max().orElse(0);
        }

        /** The best there is to aim at; where all of it loses, a spell still goes at an opponent. */
        double most(Area area) {
            double atOne = inRange(area).stream().mapToDouble(one -> at(area, one.position())).max().orElseThrow();
            double atAPoint = atAPoint(area);
            return atAPoint > 0 ? Math.max(atOne, atAPoint) : atOne;
        }
    }

    private static SaveAction action(Area area) {
        return new SaveAction("Blast", SaveAction.Cost.ACTION, area, Ability.DEX, 15, Dice.of(0, 1, 28), DamageType.FIRE, List.of(), true, false,
                new SaveAction.Usage.AtWill(), List.of(), null, null);
    }

    private static Combatant at(String id, Side side, Cell cell) {
        return new Combatant(CombatantSpec.builder(id, id, side, 5, AbilityScores.allTens(), 13, 100).position(cell).build());
    }

    /** A few opponents and friends, close together on some fields and all over the ground on others. */
    private static Drawn draw(Random random) {
        int wide = 4 + random.nextInt(27);
        int high = 4 + random.nextInt(13);
        List<Cell> cells = new ArrayList<>();
        int opponents = 1 + random.nextInt(6);
        int friends = random.nextInt(4);
        while (cells.size() < opponents + friends) {
            Cell cell = new Cell(random.nextInt(wide), random.nextInt(high));
            if (!cells.contains(cell)) {
                cells.add(cell);
            }
        }
        List<Combatant> enemies = IntStream.range(0, opponents).mapToObj(i -> at("e" + i, Side.ENEMY, cells.get(i))).toList();
        List<Combatant> heroes = new ArrayList<>(IntStream.range(0, friends)
                .mapToObj(i -> at("f" + i, Side.PARTY, cells.get(opponents + i))).toList());
        Cell stands;
        do {
            stands = new Cell(random.nextInt(FIELD.width()), random.nextInt(FIELD.height()));
        } while (cells.contains(stands));
        Combatant mage = at("mage", Side.PARTY, stands);
        heroes.add(mage);
        Map<String, Double> amounts = Stream.concat(enemies.stream(), heroes.stream())
                .collect(Collectors.toMap(Combatant::id, one -> 1.0 + random.nextInt(4)));
        return new Drawn(mage, enemies, heroes, amounts);
    }

    private static Spell spell(Area area) {
        return new Spell("blast", "Blast", 3, Spell.CastingTime.ACTION, area.aimedReachFt(), false,
                SpellKind.SaveDamage.of(Ability.DEX, (slot, level) -> Dice.of(0, 1, 28), DamageType.FIRE, SpellKind.OnSuccess.HALF)
                        .over(area));
    }

    /** What the aim is worth that the caster takes on its turn, going for {@code target}. */
    private static double taken(Area area, Drawn field, Combatant target) {
        return onItsTurn(field, api -> new AreaSpellTactics(api, spell(area), api.enemies()).best(target, field).value());
    }

    /** What the caster sees on its turn, when nobody has moved. */
    private static <T> T onItsTurn(Drawn field, Function<Outlook, T> question) {
        List<Combatant> all = new ArrayList<>(field.enemies());
        all.addAll(field.friends());
        List<T> answers = new ArrayList<>();
        TurnPolicy asks = api -> answers.add(question.apply(api));
        Encounter.builder(FIELD, all, new LabeledRandom(7)).policyFor(c -> c == field.mage() ? asks : TurnPolicy.IDLE).build().runRound();
        return answers.getFirst();
    }

    static Stream<Area> areas() {
        return Stream.of(new Area.Sphere(20, 150), new Area.Sphere(10, 150), new Area.Cone(30), new Area.Line(60, 5));
    }

    @ParameterizedTest
    @MethodSource("areas")
    void noAimIsWorthMoreThanTheOneTaken(Area area) {
        Random random = new Random(41);
        int looked = 0;
        for (int i = 0; i < FIELDS; i++) {
            Drawn field = draw(random);
            List<Combatant> near = field.inRange(area);
            if (!near.isEmpty()) {
                Combatant target = near.get(random.nextInt(near.size()));
                assertThat(taken(area, field, target)).as("field %d", i).isEqualTo(field.most(area));
                looked++;
            }
        }
        assertThat(looked).as("fields with somebody to aim at").isGreaterThan(FIELDS / 4);
    }

    /** The amounts are whole numbers, so that many a point is better by one and no more. */
    @ParameterizedTest
    @MethodSource("areas")
    void noAimOfAnActionIsWorthMoreThanTheOneTaken(Area area) {
        Random random = new Random(43);
        int better = 0;
        for (int i = 0; i < FIELDS; i++) {
            Drawn field = draw(random);
            Optional<Aim> taken = onItsTurn(field, api -> Aim.best(api, action(area), field::worth, field::harm));
            OptionalDouble atOne = field.enemies().stream().map(Combatant::position).filter(cell -> field.wins(area, cell))
                    .mapToDouble(cell -> field.at(area, cell)).max();
            assertThat(taken.isPresent()).as("field %d", i).isEqualTo(atOne.isPresent());
            if (taken.isPresent()) {
                double atAPoint = field.atAPoint(area);
                double most = atAPoint > 0 ? Math.max(atOne.getAsDouble(), atAPoint) : atOne.getAsDouble();
                assertThat(taken.get().value()).as("field %d", i).isEqualTo(most);
                better += most > atOne.getAsDouble() ? 1 : 0;
            }
        }
        assertThat(better).as("fields where a point is better than every opponent").isGreaterThan(10);
    }

    /** Three that are worth the same, on three sides of a caster of a line: it stays with the one it goes for. */
    @Test
    void ofEqualAimsTheOneAtWhomTheCasterGoesForIsTaken() {
        List<Combatant> enemies = List.of(at("first", Side.ENEMY, new Cell(14, 2)), at("second", Side.ENEMY, new Cell(20, 8)),
                at("third", Side.ENEMY, new Cell(8, 8)));
        Combatant mage = at("mage", Side.PARTY, new Cell(14, 8));
        Drawn field = new Drawn(mage, enemies, List.of(mage), Map.of("first", 3.0, "second", 3.0, "third", 3.0, "mage", 1.0));
        for (Combatant target : enemies) {
            AreaSpellTactics.Aimed aimed = onItsTurn(field,
                    api -> new AreaSpellTactics(api, spell(new Area.Line(60, 5)), api.enemies()).best(target, field));
            assertThat(List.of(aimed.target().id(), aimed.cell())).containsExactly(target.id(), target.position());
        }
    }
}
