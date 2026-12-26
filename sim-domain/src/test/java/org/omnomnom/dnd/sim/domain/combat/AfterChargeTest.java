package org.omnomnom.dnd.sim.domain.combat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.omnomnom.dnd.sim.domain.combat.Skirmish.at;
import static org.omnomnom.dnd.sim.domain.combat.Skirmish.route;

import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellcastingSpec;
import org.omnomnom.dnd.sim.domain.content.spell.SpellCatalog;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.dice.Advantage;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.grid.Grid;
import org.omnomnom.dnd.sim.domain.grid.Route;

/**
 * "If the target is a Medium or smaller creature and the boar moved 20+ feet straight toward it immediately before the hit, the
 * target takes an extra 3 (1d6) Piercing damage and has the Prone condition."
 */
class AfterChargeTest {

    private static final int SPEED = 60;
    private static final Cell HEROS_CELL = at(10, 5);
    private static final AfterCharge TWENTY_FEET = new AfterCharge(20);
    /** 3 damage, and 100 more and Prone after a charge. */
    private static final AttackProfile GORE = AttackProfile.builder("Gore", AttackKind.MELEE, 20, Dice.of(0, 1, 3), DamageType.PIERCING)
            .onHit(Rider.of(Condition.PRONE, Rider.Until.OPEN).when(TWENTY_FEET))
            .conditionalDamage(List.of(new AttackProfile.Conditional(
                    new ExtraDamage(Dice.of(0, 1, 100), DamageType.PIERCING), TWENTY_FEET, false))).build();
    private static final SpecialMove.Charge CHARGE = new SpecialMove.Charge("Charge", true);

    private final Combatant hero = Skirmish.hero("hero", 1000, HEROS_CELL);

    private static Combatant boar(int x, int y) {
        return new Combatant(Skirmish.spec("boar", Side.ENEMY, 100, at(x, y)).speedFt(SPEED).attacks(List.of(GORE)).extraAttacks(1)
                .specialMoves(List.of(CHARGE)).build());
    }

    private static Skirmish skirmish(Combatant... all) {
        return Skirmish.on(Grid.open(30, 12), all);
    }

    /** Along the hero's row, from one column to another. */
    private static Route along(int from, int to) {
        return new Route(Stream.iterate(from, x -> from <= to ? x <= to : x >= to, x -> x + (from <= to ? 1 : -1)).map(x -> at(x, 5)).toList());
    }

    private void assertCharged(TurnApi turn, boolean charged) {
        assertThat(turn.attack(hero, GORE)).hasValue(charged ? 103 : 3);
        assertThat(hero.hasCondition(Condition.PRONE)).isEqualTo(charged);
    }

    private static Stream<Arguments> walks() {
        return Stream.of(
                Arguments.of("20 ft straight", along(5, 9), true),
                Arguments.of("35 ft straight", along(2, 9), true),
                Arguments.of("15 ft", along(6, 9), false),
                Arguments.of("20 ft on the diagonal", route(at(5, 0), at(6, 1), at(7, 2), at(8, 3), at(9, 4)), true),
                Arguments.of("away, then 20 ft straight", route(at(6, 5), at(5, 5), at(5, 4), at(6, 4), at(7, 4), at(8, 4), at(9, 4)), true),
                Arguments.of("20 ft of which one step comes no nearer", route(at(6, 5), at(7, 5), at(7, 4), at(8, 4), at(9, 4)), false),
                Arguments.of("past it", route(at(6, 5), at(7, 5), at(8, 5), at(9, 5), at(9, 4), at(10, 4)), false));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("walks")
    void theLastTwentyFeetHaveToComeNearerWithEveryStep(String walk, Route route, boolean charged) {
        Combatant boar = boar(route.start().x(), route.start().y());
        TurnApi turn = skirmish(boar, hero).turnOf(boar, SPEED);
        assertThat(turn.move(route)).as(walk).isEqualTo(MoveOutcome.ARRIVED);
        assertCharged(turn, charged);
    }

    @Test
    void onlyTheFirstAttackAfterTheWalkIsACharge() {
        Combatant boar = boar(5, 5);
        TurnApi turn = skirmish(boar, hero).turnOf(boar, SPEED);
        turn.move(along(5, 9));
        assertCharged(turn, true);
        assertThat(turn.attack(hero, GORE)).as("the second attack").hasValue(3);
    }

    @Test
    void anAttackOnTheWayEndsTheCharge() {
        Combatant boar = boar(5, 5);
        Combatant other = Skirmish.hero("other", 1000, at(7, 6));
        TurnApi turn = skirmish(boar, hero, other).turnOf(boar, SPEED);
        turn.move(along(5, 7));
        assertThat(turn.attack(other, GORE)).hasValue(3);
        turn.move(along(7, 9));
        assertCharged(turn, false);
    }

    /** An attack that is not made at all, its target out of reach, is no attack roll. */
    @Test
    void whatWasNotRolledEndsNothing() {
        Combatant boar = boar(5, 5);
        TurnApi turn = skirmish(boar, hero).turnOf(boar, SPEED);
        turn.move(along(5, 8));
        assertThat(turn.attack(hero, GORE)).isEmpty();
        turn.move(along(8, 9));
        assertCharged(turn, true);
    }

    /** The troll's and the xorn's Bonus Action: more of the same movement. */
    @Test
    void walksThatFollowOnEachOtherAreOneCharge() {
        Combatant boar = boar(5, 5);
        TurnApi turn = skirmish(boar, hero).turnOf(boar, 10);
        turn.move(along(5, 7));
        assertThat(turn.charge(CHARGE)).isTrue();
        turn.move(along(7, 9));
        assertCharged(turn, true);
    }

    @Test
    void whoIsMovedAfterTheWalkHasNotChargedImmediatelyBefore() {
        Combatant boar = boar(4, 5);
        TurnApi turn = skirmish(boar, hero).turnOf(boar, SPEED);
        turn.move(along(4, 8));
        boar.setPosition(at(9, 5));
        assertCharged(turn, false);
    }

    @Test
    void aWalkFromElsewhereStartsAgain() {
        Combatant boar = boar(5, 5);
        TurnApi turn = skirmish(boar, hero).turnOf(boar, SPEED);
        turn.move(along(5, 7));
        boar.setPosition(at(6, 5));
        turn.move(along(6, 9));
        assertCharged(turn, false);
    }

    /** The feet that something else moved it are no feet it has walked, nor do they join what it walked before and after. */
    @Test
    void whoIsPushedOnBetweenTwoWalksHasNotWalkedThemAsOne() {
        Combatant boar = boar(4, 5);
        TurnApi turn = skirmish(boar, hero).turnOf(boar, SPEED);
        turn.move(along(4, 7));
        boar.setPosition(at(8, 5));
        turn.move(along(8, 9));
        assertCharged(turn, false);
    }

    /** What is walked in one turn is no charge in the next, nor is an attack made on another creature's turn. */
    @Test
    void aChargeIsOfTheCreaturesOwnTurn() {
        Combatant boar = boar(5, 5);
        Skirmish skirmish = skirmish(boar, hero);
        skirmish.turnOf(boar, SPEED).move(along(5, 9));
        assertThat(skirmish.resolvers().weapons().resolve(boar, hero, GORE, WeaponAttackResolver.Source.LEGENDARY)).hasValue(new Dealt(3, 3));
        assertCharged(skirmish.turnOf(boar, SPEED), false);
    }

    @Test
    void difficultGroundIsFeetAllTheSame() {
        Combatant boar = boar(5, 5);
        Grid.Builder ground = Grid.builder(30, 12);
        Stream.of(6, 7, 8, 9).forEach(x -> ground.difficult(at(x, 5)));
        TurnApi turn = Skirmish.on(ground.build(), boar, hero).turnOf(boar, SPEED);
        turn.move(along(5, 9));
        assertThat(turn.resources().movementFt()).isEqualTo(SPEED - 40);
        assertCharged(turn, true);
    }

    @Test
    void aSpellBetweenTheWalkAndTheAttackEndsTheCharge() {
        SpellcastingSpec casting = new SpellcastingSpec(
                Ability.WIS, List.of(new SpellcastingSpec.Slot(1, 4)), List.of(), List.of(SpellCatalog.HEALING_WORD), false);
        Combatant boar = new Combatant(
                Skirmish.spec("boar", Side.ENEMY, 100, at(5, 5)).speedFt(SPEED).attacks(List.of(GORE)).spellcasting(casting).build());
        boar.setHp(50);
        TurnApi turn = skirmish(boar, hero).turnOf(boar, SPEED);
        turn.move(along(5, 9));
        assertThat(turn.castSpell(SpellCatalog.HEALING_WORD, boar)).isPresent();
        assertCharged(turn, false);
    }

    @Test
    void whatEndsAChargeLeavesTheCreatureHavingMoved() {
        TurnResources turn = new TurnResources(SPEED, 0);
        turn.step(at(5, 5), at(6, 5), 5);
        turn.step(at(6, 5), at(7, 5), 5);
        assertThat(turn.chargedFt(at(7, 5), HEROS_CELL, Grid.open(30, 12))).isEqualTo(10);
        turn.strikes();
        assertThat(turn.chargedFt(at(7, 5), HEROS_CELL, Grid.open(30, 12))).isZero();
        assertThat(turn.moved()).as("it has moved for all that").isTrue();
    }

    @Test
    void aChargeIsAsLongAsItIsOrLonger() {
        assertThat(TWENTY_FEET.holds(new AttackSituation(false, false, 1, 15))).isFalse();
        assertThat(TWENTY_FEET.holds(new AttackSituation(false, false, 1, 20))).isTrue();
        assertThat(TWENTY_FEET.holds(hero, hero, new AttackSituation(false, false, 1, 25), Advantage.NORMAL)).isTrue();
        assertThatThrownBy(() -> new AfterCharge(0)).isInstanceOf(IllegalArgumentException.class);
    }
}
