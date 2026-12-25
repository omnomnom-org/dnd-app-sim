package org.omnomnom.dnd.sim.domain.combat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.omnomnom.dnd.sim.domain.combat.Skirmish.at;
import static org.omnomnom.dnd.sim.domain.combat.Skirmish.foe;
import static org.omnomnom.dnd.sim.domain.combat.Skirmish.hero;
import static org.omnomnom.dnd.sim.domain.combat.Skirmish.route;

import java.util.List;
import java.util.Set;
import java.util.function.Consumer;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent.ConditionChange;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Area;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.grid.Grid;
import org.omnomnom.dnd.sim.domain.grid.GridMath;

/** Pushes and pulls: "pushed up to 60 feet straight away from the dragon", "pulls the target up to 25 feet straight toward itself". */
class ForcedMovementTest {

    private static final ForcedMove PUSH = new ForcedMove(ForcedMove.Way.AWAY, 15);
    private static final ForcedMove PULL = new ForcedMove(ForcedMove.Way.TOWARD, 25);

    private static AttackProfile striking(int reachFt, Rider... riders) {
        return AttackProfile.builder("Strike", AttackKind.MELEE, 20, Dice.of(0, 1, 1), DamageType.SLASHING).reachFt(reachFt).onHit(riders).build();
    }

    private static final AttackProfile HAMMER = striking(5, Rider.of(PUSH));
    private static final AttackProfile WHIP = striking(30, Rider.of(PULL));

    private static Skirmish skirmish(Grid.Builder ground, Combatant... all) {
        return Skirmish.on(ground.build(), all);
    }

    private static Grid.Builder ground() {
        return Grid.builder(12, 12);
    }

    private static void hit(Skirmish fight, Combatant attacker, Combatant target) {
        assertThat(fight.turnOf(attacker, 0).attack(target, attacker.attacks().getFirst())).hasValue(1);
    }

    // ---- the line ------------------------------------------------------------------------------

    /**
     * Whatever the direction: the line goes through both creatures, each of its cells is one step farther than the one before, a
     * line of 5 feet width aimed at the creature covers them all, and it is the same line turned or mirrored.
     */
    @Test
    void theLineIsStraightAndTheSameInEveryDirection() {
        Cell origin = at(20, 20);
        Area.Line band = new Area.Line(1000, 5);
        for (int x = -6; x <= 6; x++) {
            for (int y = -6; y <= 6; y++) {
                Cell through = at(20 + x, 20 + y);
                int length = GridMath.stepDistance(origin, through);
                for (int steps = 1; length > 0 && steps <= 15; steps++) {
                    Cell cell = ForcedMovement.onTheLine(origin, through, steps);
                    assertThat(GridMath.stepDistance(origin, cell)).isEqualTo(steps);
                    assertThat(band.covers(origin, through, cell, 5)).as("%s through %s", cell, through).isTrue();
                    assertThat(ForcedMovement.onTheLine(origin, at(20 - x, 20 + y), steps)).isEqualTo(at(40 - cell.x(), cell.y()));
                    assertThat(ForcedMovement.onTheLine(origin, at(20 + y, 20 + x), steps)).isEqualTo(at(cell.y(), cell.x()));
                }
                assertThat(length == 0 || ForcedMovement.onTheLine(origin, through, length).equals(through)).isTrue();
            }
        }
    }

    private static Stream<Arguments> moves() {
        return Stream.of(
                Arguments.of("a push along the row", at(3, 5), at(4, 5), HAMMER, at(7, 5)),
                Arguments.of("a push on the diagonal", at(6, 6), at(5, 5), HAMMER, at(2, 2)),
                Arguments.of("a push between the two", at(3, 5), at(5, 6), striking(10, Rider.of(PUSH)), at(8, 8)),
                Arguments.of("a push to the edge", at(8, 5), at(9, 5), HAMMER, at(11, 5)),
                Arguments.of("a pull along the row", at(2, 5), at(8, 5), WHIP, at(3, 5)),
                Arguments.of("a pull that ends beside the monster", at(5, 5), at(8, 5), WHIP, at(6, 5)),
                Arguments.of("a pull between the two", at(2, 2), at(6, 4), WHIP, at(3, 3)));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("moves")
    void aHitMovesItsTargetAsFarAsTheTextSays(String what, Cell from, Cell to, AttackProfile attack, Cell ends) {
        Combatant monster = foe("monster", from, attack);
        Combatant hero = hero("hero", 100, to);
        Skirmish fight = skirmish(ground(), monster, hero);
        hit(fight, monster, hero);
        assertThat(hero.position()).as(what).isEqualTo(ends);
        assertThat(fight.of(CombatEvent.Move.class)).singleElement().satisfies(move -> {
            assertThat(move.id()).isEqualTo("hero");
            assertThat(move.costFt()).isZero();
            assertThat(move.path()).startsWith(to).endsWith(ends).hasSize(1 + GridMath.stepDistance(to, ends));
        });
        assertThat(hero.effects().active()).as("a push is over at once").isEmpty();
    }

    // ---- what is in the way --------------------------------------------------------------------

    private static Combatant at6(Side side, Consumer<Combatant> state) {
        Combatant other = new Combatant(Skirmish.spec("other", side, 10, at(6, 5)).build());
        state.accept(other);
        return other;
    }

    private static Stream<Arguments> obstacles() {
        return Stream.of(
                Arguments.of("nobody", hero("other", 10, at(0, 0)), at(7, 5)),
                Arguments.of("a friend", at6(Side.PARTY, c -> { }), at(5, 5)),
                Arguments.of("a friend at 0 Hit Points", at6(Side.PARTY, c -> c.takeDamage(10)), at(5, 5)),
                Arguments.of("an enemy", at6(Side.ENEMY, c -> { }), at(5, 5)),
                Arguments.of("an enemy that cannot act", at6(Side.ENEMY, c -> c.addCondition(Condition.INCAPACITATED)), at(5, 5)),
                Arguments.of("somebody dead", at6(Side.ENEMY, c -> c.takeDamage(1000)), at(7, 5)));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("obstacles")
    void aPushStopsBeforeACellThatSomebodyOccupies(String who, Combatant other, Cell ends) {
        Combatant monster = foe("monster", at(3, 5), HAMMER);
        Combatant hero = hero("hero", 100, at(4, 5));
        hit(skirmish(ground(), monster, hero, other), monster, hero);
        assertThat(hero.position()).as(who).isEqualTo(ends);
    }

    @Test
    void aWallStopsAPushAndACreatureWithItsBackToItStaysWhereItIs() {
        Combatant monster = foe("monster", at(3, 5), HAMMER);
        Combatant hero = hero("hero", 100, at(4, 5));
        hit(skirmish(ground().wall(at(6, 5)), monster, hero), monster, hero);
        assertThat(hero.position()).isEqualTo(at(5, 5));

        hero.setPosition(at(4, 5));
        Skirmish cornered = skirmish(ground().wall(at(5, 5)), monster, hero);
        hit(cornered, monster, hero);
        assertThat(hero.position()).isEqualTo(at(4, 5));
        assertThat(cornered.of(CombatEvent.Move.class)).isEmpty();
    }

    @Test
    void whoStandsBesideTheMonsterIsNotPulled() {
        Combatant monster = foe("monster", at(3, 5), WHIP);
        Combatant hero = hero("hero", 100, at(4, 6));
        Skirmish fight = skirmish(ground(), monster, hero);
        hit(fight, monster, hero);
        assertThat(hero.position()).isEqualTo(at(4, 6));
        assertThat(fight.of(CombatEvent.Move.class)).isEmpty();
    }

    /** Two creatures on one cell make no line to move along. */
    @Test
    void whoSharesTheMonstersCellGoesNowhere() {
        Combatant monster = foe("monster", at(3, 5), HAMMER);
        Combatant hero = hero("hero", 100, at(4, 5));
        Skirmish fight = skirmish(ground(), monster, hero);
        hero.setPosition(monster.position());
        new ForcedMovement(fight.ctx(), fight.effects()).move(hero, monster, PUSH);
        assertThat(hero.position()).isEqualTo(at(3, 5));
        assertThat(fight.of(CombatEvent.Move.class)).isEmpty();
    }

    // ---- it is not a walk ----------------------------------------------------------------------

    /** It goes past the monster's friend, whose reach it leaves, though it can neither walk nor come nearer to what it fears. */
    @Test
    void nobodyStrikesAtACreatureThatIsPulledAndNothingHoldsItBack() {
        Combatant monster = foe("monster", at(1, 5), WHIP);
        Combatant friend = foe("friend", at(6, 6), Skirmish.melee("Club", 5, 1));
        Combatant hero = hero("hero", 100, at(7, 5));
        Skirmish fight = skirmish(ground(), monster, friend, hero);
        hero.applyEffect(EffectSpec.of("monster", "Gaze", Ending.OPEN, Condition.FRIGHTENED));
        hero.applyEffect(EffectSpec.of("friend", "Web", Ending.OPEN, Condition.RESTRAINED));
        hit(fight, monster, hero);
        assertThat(hero.position()).isEqualTo(at(2, 5));
        assertThat(fight.of(CombatEvent.Opportunity.class)).isEmpty();
        assertThat(fight.ctx().reactions().available(friend)).isTrue();
        assertThat(hero.hp()).isEqualTo(99);
    }

    @Test
    void whatHeldTheCreatureLetsGoWhenItIsTooFarAway() {
        Combatant monster = foe("monster", at(3, 5), HAMMER);
        Combatant holder = foe("holder", at(4, 4));
        Combatant hero = hero("hero", 100, at(4, 5));
        Skirmish fight = skirmish(ground(), monster, holder, hero);
        fight.effects().apply(hero, EffectSpec.of("holder", "Bite", Ending.OPEN, Condition.GRAPPLED)
                .limiting(Limits.NONE.withHold(new Limits.Hold(15, false, 5, 1, null))));
        hit(fight, monster, hero);
        assertThat(hero.hasCondition(Condition.GRAPPLED)).isFalse();
        List<CombatEvent> after = fight.events().stream().dropWhile(event -> !(event instanceof CombatEvent.Move)).toList();
        assertThat(after).hasSize(2).last().isEqualTo(ConditionChange.lost("hero", Condition.GRAPPLED, "holder", ConditionChange.LET_GO));
    }

    // ---- with the rest of what a hit or a failed save does -------------------------------------

    @Test
    void thePushComesBeforeTheConditionOfTheSameSentence() {
        Combatant monster = foe("monster", at(3, 5), striking(5, Rider.of(Condition.PRONE, Rider.Until.OPEN).moving(PUSH)));
        Combatant hero = hero("hero", 100, at(4, 5));
        Combatant steady = new Combatant(Skirmish.spec("steady", Side.PARTY, 100, at(2, 5)).conditionImmunities(Set.of(Condition.PRONE)).build());
        Skirmish fight = skirmish(ground(), monster, hero, steady);
        hit(fight, monster, hero);
        assertThat(fight.events().stream().map(Object::getClass).map(Class::getSimpleName)).containsExactly("Attack", "Move", "ConditionChange");
        assertThat(hero.hasCondition(Condition.PRONE)).isTrue();

        // Who cannot be knocked down is pushed all the same.
        hit(fight, monster, steady);
        assertThat(steady.position()).isEqualTo(at(0, 5));
        assertThat(steady.hasCondition(Condition.PRONE)).isFalse();
    }

    /** "is pushed up to 15 feet straight away from the giant and has Disadvantage on the next attack roll it makes". */
    @Test
    void aPushMayComeWithWhatWaitsForAnAttackRoll() {
        Rider hammer = new Rider(Set.of(), Rider.Until.END_OF_TARGET_TURN, null, Limits.NONE.withNextAttack(Limits.NextAttack.OWN_WITH_DISADVANTAGE),
                null, false).moving(PUSH);
        Combatant monster = foe("monster", at(3, 5), striking(5, hammer));
        Combatant hero = hero("hero", 100, at(4, 5));
        hit(skirmish(ground(), monster, hero), monster, hero);
        assertThat(hero.position()).isEqualTo(at(7, 5));
        assertThat(hero.effects().active()).singleElement()
                .satisfies(effect -> assertThat(effect.spec().limits().nextAttack()).isEqualTo(Limits.NextAttack.OWN_WITH_DISADVANTAGE));
    }

    @Test
    void aHitAsksForItsSaveBeforeItPushes() {
        assertThat(whereAHitPushes(new Rider.Save(Ability.STR, 1000))).as("a save nobody makes").isEqualTo(at(7, 5));
        assertThat(whereAHitPushes(new Rider.Save(Ability.STR, -1000))).as("one everybody makes").isEqualTo(at(4, 5));
    }

    /** Where a hero that stands at (4, 5) is after a hit of a monster at (3, 5) that pushes on this save. */
    private static Cell whereAHitPushes(Rider.Save save) {
        Combatant monster = foe("monster", at(3, 5), striking(5, Rider.of(PUSH).after(save)));
        Combatant hero = hero("hero", 100, at(4, 5));
        hit(skirmish(ground(), monster, hero), monster, hero);
        return hero.position();
    }

    @Test
    void whoDropsFromTheHitLiesWhereItStood() {
        Combatant monster = foe("monster", at(3, 5), HAMMER);
        Combatant hero = hero("hero", 1, at(4, 5));
        hit(skirmish(ground(), monster, hero), monster, hero);
        assertThat(hero.isDying()).isTrue();
        assertThat(hero.position()).isEqualTo(at(4, 5));
    }

    /** All go at once: whichever the roster has first, the one in front is not in the way of the one behind it. */
    @Test
    void anAreaPushesThoseFarthestAwayFirst() {
        SaveAction repulsion = new SaveAction("Repulsion Breath", SaveAction.Cost.ACTION, new Area.Line(30, 5), Ability.STR, 1000, null, null,
                List.of(), false, false, new SaveAction.Usage.AtWill(), List.of(Rider.of(Condition.PRONE, Rider.Until.OPEN).moving(PUSH)), null, null);
        for (boolean nearestFirst : new boolean[] {true, false}) {
            Combatant dragon = new Combatant(Skirmish.spec("dragon", Side.ENEMY, 100, at(3, 5)).saveActions(List.of(repulsion)).build());
            Combatant near = hero("near", 100, at(4, 5));
            Combatant far = hero("far", 100, at(5, 5));
            Skirmish fight = nearestFirst ? skirmish(ground(), dragon, near, far) : skirmish(ground(), dragon, far, near);
            assertThat(fight.turnOf(dragon, 0).useSaveAction(repulsion, at(4, 5))).hasValue(0);
            assertThat(far.position()).isEqualTo(at(8, 5));
            assertThat(near.position()).isEqualTo(at(7, 5));
            assertThat(List.of(near, far)).extracting(hero -> hero.hasCondition(Condition.PRONE)).containsExactly(true, true);
        }
    }

    // ---- in the middle of a walk ---------------------------------------------------------------

    /** The hero walks past two monsters that would both strike; the first one's blow takes it off its way. */
    @Test
    void aStrikeThatPushesTheWalkerEndsTheWalk() {
        Combatant monster = foe("monster", at(3, 4), HAMMER);
        Combatant second = foe("second", at(3, 5), Skirmish.melee("Club", 5, 1));
        Combatant hero = hero("hero", 100, at(3, 3));
        Skirmish fight = skirmish(ground(), monster, second, hero);
        hero.setPosition(at(4, 4));
        TurnApi turn = fight.turnOf(hero, 30);
        assertThat(turn.move(route(at(4, 4), at(4, 5), at(5, 6), at(6, 7)))).isEqualTo(MoveOutcome.STOPPED);
        // It stood on (4, 5) when it left the monster's reach, and flew from there on the line from (3, 4).
        assertThat(hero.position()).isEqualTo(at(7, 8));
        assertThat(fight.of(CombatEvent.Opportunity.class)).hasSize(1);
        assertThat(fight.ctx().reactions().available(second)).as("it left the second one's reach on no walk").isTrue();
        assertThat(turn.resources().movementFt()).isEqualTo(25);
        // It may walk on from there.
        assertThat(turn.move(route(at(7, 8), at(8, 8)))).isEqualTo(MoveOutcome.ARRIVED);
    }

    @Test
    void aStrikeThatCannotPushTheWalkerDoesNotEndTheWalk() {
        Combatant monster = foe("monster", at(3, 4), HAMMER);
        Combatant hero = hero("hero", 100, at(4, 4));
        Skirmish fight = skirmish(ground().wall(at(5, 4)), monster, hero);
        assertThat(fight.turnOf(hero, 30).move(route(at(4, 4), at(5, 5), at(6, 5)))).isEqualTo(MoveOutcome.ARRIVED);
        assertThat(fight.of(CombatEvent.Opportunity.class)).hasSize(1);
        assertThat(hero.position()).isEqualTo(at(6, 5));
    }

    /** Struck on the cell of a friend it is passing, it is pushed to a cell of its own and is not put back. */
    @Test
    void aWalkerPushedOffAFriendsCellIsNotPutBack() {
        Combatant monster = foe("monster", at(3, 4), HAMMER);
        Combatant friend = hero("friend", 100, at(4, 4));
        Combatant hero = hero("hero", 100, at(4, 3));
        Skirmish fight = skirmish(ground(), monster, friend, hero);
        assertThat(fight.turnOf(hero, 30).move(route(at(4, 3), at(4, 4), at(5, 5)))).isEqualTo(MoveOutcome.STOPPED);
        assertThat(hero.position()).isEqualTo(at(7, 4));
        assertThat(fight.of(CombatEvent.Move.class)).extracting(CombatEvent.Move::to).containsExactly(at(4, 4), at(7, 4));
    }

    // ---- what makes no sense -------------------------------------------------------------------

    @Test
    void aMoveNeedsAWayAndSomeFeet() {
        assertThatThrownBy(() -> new ForcedMove(ForcedMove.Way.AWAY, 0)).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("feet");
        assertThatThrownBy(() -> new ForcedMove(null, 5)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new Rider(Set.of(), Rider.Until.OPEN, null, Limits.NONE, null, false)).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("does nothing");
    }
}
