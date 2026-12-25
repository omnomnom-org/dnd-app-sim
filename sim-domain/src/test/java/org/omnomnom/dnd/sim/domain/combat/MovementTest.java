package org.omnomnom.dnd.sim.domain.combat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.omnomnom.dnd.sim.domain.combat.Skirmish.at;
import static org.omnomnom.dnd.sim.domain.combat.Skirmish.foe;
import static org.omnomnom.dnd.sim.domain.combat.Skirmish.hero;
import static org.omnomnom.dnd.sim.domain.combat.Skirmish.melee;
import static org.omnomnom.dnd.sim.domain.combat.Skirmish.ranged;
import static org.omnomnom.dnd.sim.domain.combat.Skirmish.route;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.spell.Spell;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellKind;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellcastingSpec;
import org.omnomnom.dnd.sim.domain.content.feature.DivineSmiteFeature;
import org.omnomnom.dnd.sim.domain.content.spell.SpellCatalog;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Area;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.grid.Grid;
import org.omnomnom.dnd.sim.domain.grid.Route;

/**
 * The walk: one cell at a time along a route, what it costs, when it is refused, the opportunity attacks it provokes
 * and how it is cut short. The creatures stand on an open field of 12 by 12 cells unless a test draws its own; the
 * mover is a hero of Armor Class 1, every opponent attacks at +20 for a fixed amount.
 */
class MovementTest {

    private static final Grid OPEN = Grid.open(12, 12);
    private static final int SPEED = 30;
    private static final AttackProfile CLAW = melee("Claw", 5, 4);

    private static CombatEvent.Move moved(Combatant mover, int costFt, Cell... path) {
        return new CombatEvent.Move(mover.id(), path[0], path[path.length - 1], costFt, List.of(path));
    }

    private static CombatEvent.Opportunity struck(Combatant attacker, Combatant target, int damage) {
        return struck(attacker, target, damage, damage);
    }

    /** A strike at a target that had fewer Hit Points left than the damage: it lost {@code taken}. */
    private static CombatEvent.Opportunity struck(Combatant attacker, Combatant target, int damage, int taken) {
        return new CombatEvent.Opportunity(attacker.id(), target.id(), true, damage, taken);
    }

    // ---- walking and what it costs --------------------------------------------------------------

    @Test
    void aWalkRoundAWallCostsWhatItsCellsCostWithDifficultGroundDoubled() {
        Grid grid = Grid.builder(8, 5).wall(at(2, 2)).difficult(at(2, 1)).build();
        Combatant mover = hero("mover", 20, at(1, 2));
        Skirmish skirmish = Skirmish.on(grid, mover);
        TurnApi turn = skirmish.turnOf(mover, SPEED);

        MoveOutcome outcome = turn.move(route(at(1, 2), at(2, 1), at(3, 2), at(4, 2)));

        assertThat(outcome).isEqualTo(MoveOutcome.ARRIVED);
        assertThat(mover.position()).isEqualTo(at(4, 2));
        assertThat(turn.resources().movementFt()).isEqualTo(SPEED - 20);
        assertThat(skirmish.events()).containsExactly(moved(mover, 20, at(1, 2), at(2, 1), at(3, 2), at(4, 2)));
    }

    @Test
    void aWalkMaySpendExactlyTheMovementLeftAndThenNoMore() {
        Combatant mover = hero("mover", 20, at(1, 1));
        Skirmish skirmish = Skirmish.on(OPEN, mover);
        TurnApi turn = skirmish.turnOf(mover, 10);

        assertThat(turn.move(route(at(1, 1), at(2, 1), at(3, 1)))).isEqualTo(MoveOutcome.ARRIVED);
        assertThat(turn.resources().movementFt()).isZero();
        assertThat(turn.move(route(at(3, 1), at(4, 1)))).isEqualTo(MoveOutcome.REFUSED);
        assertThat(mover.position()).isEqualTo(at(3, 1));
    }

    // ---- refusals: nothing moves, nothing is spent, nothing is logged, nobody reacts --------------

    /** A mover beside a guard whose reach the refused routes would leave, so that a refusal that provoked would show. */
    private static final class Refusal {
        final Combatant mover = hero("mover", 20, at(5, 5));
        final Combatant guard = foe("guard", at(4, 5), CLAW);
        final Combatant ally = hero("ally", 20, at(7, 5));
        final Combatant opponent = foe("opponent", at(7, 3));
        final Skirmish skirmish;
        final TurnApi turn;

        Refusal(Grid grid, int movementFt) {
            this.skirmish = Skirmish.on(grid, mover, guard, ally, opponent);
            this.turn = skirmish.turnOf(mover, movementFt);
        }

        void assertRefused(Route route) {
            int before = turn.resources().movementFt();
            assertThat(turn.move(route)).as("%s", route).isEqualTo(MoveOutcome.REFUSED);
            assertThat(mover.position()).isEqualTo(at(5, 5));
            assertThat(turn.resources().movementFt()).isEqualTo(before);
            assertThat(skirmish.events()).isEmpty();
            assertThat(skirmish.ctx().reactions().available(guard)).isTrue();
            assertThat(mover.hp()).isEqualTo(20);
        }
    }

    @Test
    void aRouteThatDoesNotStartWhereTheCreatureStandsIsRefused() {
        new Refusal(OPEN, SPEED).assertRefused(route(at(6, 5), at(7, 6)));
    }

    @Test
    void aCreatureWhoseSpeedIsZeroDoesNotWalk() {
        for (Condition held : List.of(Condition.RESTRAINED, Condition.GRAPPLED)) {
            Refusal refusal = new Refusal(OPEN, SPEED);
            refusal.mover.addCondition(held);
            refusal.assertRefused(route(at(5, 5), at(6, 5)));
        }
    }

    @Test
    void aRouteOverAWallOrOffTheGridIsRefused() {
        Grid walled = Grid.builder(12, 12).wall(at(6, 5)).build();
        new Refusal(walled, SPEED).assertRefused(route(at(5, 5), at(6, 5), at(6, 4)));
        new Refusal(walled, SPEED).assertRefused(route(at(5, 5), at(6, 5)));

        Grid low = Grid.open(12, 6);
        new Refusal(low, SPEED).assertRefused(route(at(5, 5), at(5, 6), at(6, 5)));
        new Refusal(low, SPEED).assertRefused(route(at(5, 5), at(6, 6)));
    }

    @Test
    void aRouteThroughAnOpponentThatCanActIsRefused() {
        new Refusal(OPEN, SPEED).assertRefused(route(at(5, 5), at(6, 4), at(7, 3), at(8, 2)));
    }

    @Test
    void aRouteThatEndsOnAnAllyADyingCreatureOrAnOpponentIsRefused() {
        new Refusal(OPEN, SPEED).assertRefused(route(at(5, 5), at(6, 5), at(7, 5)));
        new Refusal(OPEN, SPEED).assertRefused(route(at(5, 5), at(6, 4), at(7, 3)));

        Refusal dyingOpponent = new Refusal(OPEN, SPEED);
        dyingOpponent.opponent.takeDamage(100);
        dyingOpponent.assertRefused(route(at(5, 5), at(6, 4), at(7, 3)));

        Refusal stableAlly = new Refusal(OPEN, SPEED);
        stableAlly.ally.takeDamage(20);
        stableAlly.ally.stabilize();
        stableAlly.assertRefused(route(at(5, 5), at(6, 5), at(7, 5)));

        Refusal stunnedOpponent = new Refusal(OPEN, SPEED);
        stunnedOpponent.opponent.addCondition(Condition.STUNNED);
        stunnedOpponent.assertRefused(route(at(5, 5), at(6, 4), at(7, 3)));
    }

    @Test
    void aRouteThatCostsMoreThanTheMovementLeftIsRefused() {
        new Refusal(OPEN, 10).assertRefused(route(at(5, 5), at(6, 5), at(7, 4), at(8, 4)));

        // 5 ft on open ground and 10 ft through the Stunned opponent: one foot short
        Refusal throughTheStunned = new Refusal(OPEN, 19);
        throughTheStunned.opponent.addCondition(Condition.STUNNED);
        throughTheStunned.assertRefused(route(at(5, 5), at(6, 4), at(7, 3), at(8, 2)));
    }

    @Test
    void aCreatureThatIsDownOrDeadDoesNotWalk() {
        Refusal down = new Refusal(OPEN, SPEED);
        down.mover.setHp(0);
        assertThat(down.turn.move(route(at(5, 5), at(6, 5)))).isEqualTo(MoveOutcome.REFUSED);

        // A dead creature's Speed is not 0: it is refused for being dead.
        Refusal dead = new Refusal(OPEN, SPEED);
        dead.mover.setDead(true);
        assertThat(Conditions.effectiveSpeedFt(dead.mover)).isEqualTo(SPEED);
        assertThat(dead.turn.move(route(at(5, 5), at(6, 5)))).isEqualTo(MoveOutcome.REFUSED);
        assertThat(dead.mover.position()).isEqualTo(at(5, 5));
        assertThat(dead.skirmish.events()).isEmpty();
        assertThat(dead.skirmish.ctx().reactions().available(dead.guard)).isTrue();
    }

    // ---- passing other creatures ----------------------------------------------------------------

    @Test
    void anAllyIsWalkedThroughAtNoExtraCost() {
        Combatant mover = hero("mover", 20, at(1, 1));
        Skirmish skirmish = Skirmish.on(OPEN, mover, hero("ally", 20, at(2, 1)));
        TurnApi turn = skirmish.turnOf(mover, SPEED);

        assertThat(turn.move(route(at(1, 1), at(2, 1), at(3, 1)))).isEqualTo(MoveOutcome.ARRIVED);
        assertThat(turn.resources().movementFt()).isEqualTo(SPEED - 10);
        assertThat(skirmish.events()).containsExactly(moved(mover, 10, at(1, 1), at(2, 1), at(3, 1)));
    }

    @Test
    void aStunnedOpponentAndADyingOneArePassedAtDoubleCost() {
        Combatant mover = hero("mover", 20, at(1, 1));
        Combatant stunned = foe("stunned", at(2, 1), CLAW);
        stunned.addCondition(Condition.STUNNED);
        Combatant dying = foe("dying", at(4, 1), CLAW);
        dying.takeDamage(100);
        Skirmish skirmish = Skirmish.on(OPEN, mover, stunned, dying);
        TurnApi turn = skirmish.turnOf(mover, SPEED);

        Route route = route(at(1, 1), at(2, 1), at(3, 1), at(4, 1), at(5, 1));

        assertThat(turn.move(route)).isEqualTo(MoveOutcome.ARRIVED);
        assertThat(turn.resources().movementFt()).isEqualTo(SPEED - (10 + 5 + 10 + 5));
        assertThat(skirmish.events()).containsExactly(moved(mover, 30, at(1, 1), at(2, 1), at(3, 1), at(4, 1), at(5, 1)));
    }

    @Test
    void anIncapacitatedOpponentOnDifficultGroundCostsDoubleOnceNotTwice() {
        Grid grid = Grid.builder(8, 3).difficult(at(2, 1)).build();
        Combatant mover = hero("mover", 20, at(1, 1));
        Combatant stunned = foe("stunned", at(2, 1));
        stunned.addCondition(Condition.STUNNED);
        TurnApi turn = Skirmish.on(grid, mover, stunned).turnOf(mover, 15);

        assertThat(turn.move(route(at(1, 1), at(2, 1), at(3, 1)))).isEqualTo(MoveOutcome.ARRIVED);
        assertThat(turn.resources().movementFt()).isZero();
    }

    @Test
    void aDeadCreatureIsNoObstacleAndItsCellCanBeStoppedOn() {
        Combatant mover = hero("mover", 20, at(1, 1));
        Combatant dead = foe("dead", at(2, 1), CLAW);
        dead.setDead(true);
        Skirmish skirmish = Skirmish.on(OPEN, mover, dead);
        TurnApi turn = skirmish.turnOf(mover, SPEED);

        assertThat(turn.move(route(at(1, 1), at(2, 1)))).isEqualTo(MoveOutcome.ARRIVED);
        assertThat(mover.position()).isEqualTo(at(2, 1));
        assertThat(turn.resources().movementFt()).isEqualTo(SPEED - 5);
    }

    // ---- opportunity attacks --------------------------------------------------------------------

    @Test
    void anOpportunityAttackHitsAndDealsItsWeaponsDamage() {
        Combatant mover = hero("mover", 20, at(6, 5));
        Combatant guard = foe("guard", at(5, 5), CLAW);
        Skirmish skirmish = Skirmish.on(OPEN, mover, guard);

        MoveOutcome outcome = skirmish.turnOf(mover, SPEED).move(route(at(6, 5), at(7, 5), at(8, 5)));

        assertThat(outcome).isEqualTo(MoveOutcome.ARRIVED);
        assertThat(mover.hp()).isEqualTo(20 - 4);
        assertThat(skirmish.events())
                .containsExactly(struck(guard, mover, 4), moved(mover, 10, at(6, 5), at(7, 5), at(8, 5)));
        assertThat(skirmish.ctx().reactions().available(guard)).isFalse();
    }

    /** Notes where the creature it hits stands at the moment of the hit. */
    private static final class Witness implements Feature {
        final List<Cell> targetStoodOn = new ArrayList<>();
        final List<Boolean> asAReaction = new ArrayList<>();

        @Override
        public String id() {
            return "witness";
        }

        @Override
        public List<ExtraDamage> onHit(OnHitContext ctx) {
            targetStoodOn.add(ctx.target().position());
            asAReaction.add(ctx.reaction());
            return List.of();
        }
    }

    @Test
    void theAttackIsMadeWhileTheMoverStillStandsOnTheCellItLeaves() {
        // A reach of 10 ft: a mover that starts next to the guard is still in reach one step on, at 10 ft, and
        // leaves it on the step from 10 ft to 15 ft. It is struck there, on the cell 10 ft away, not at the start
        // and not once it is out of reach.
        Witness witness = new Witness();
        Combatant mover = hero("mover", 20, at(6, 5));
        Combatant guard = new Combatant(Skirmish.spec("guard", Side.ENEMY, 100, at(5, 5))
                .attacks(List.of(melee("Glaive", 10, 6)))
                .features(List.of(() -> witness))
                .build());
        Skirmish skirmish = Skirmish.on(OPEN, mover, guard);
        TurnApi turn = skirmish.turnOf(mover, SPEED);

        MoveOutcome outcome = turn.move(route(at(6, 5), at(7, 5), at(8, 5), at(9, 5)));

        assertThat(outcome).isEqualTo(MoveOutcome.ARRIVED);
        assertThat(witness.targetStoodOn).containsExactly(at(7, 5));
        assertThat(witness.asAReaction).containsExactly(true);
        assertThat(skirmish.events()).containsExactly(
                moved(mover, 5, at(6, 5), at(7, 5)),
                struck(guard, mover, 6),
                moved(mover, 10, at(7, 5), at(8, 5), at(9, 5)));
        assertThat(turn.resources().movementFt()).isEqualTo(SPEED - 15);
    }

    @Test
    void itIsMadeWithTheStrongestMeleeAttackAndItsReachIsTheReachThatCounts() {
        Combatant mover = hero("mover", 50, at(6, 5));
        Combatant guard = foe("guard", at(5, 5), melee("Dagger", 5, 2), ranged("Longbow", 30), melee("Halberd", 10, 9));
        Skirmish skirmish = Skirmish.on(OPEN, mover, guard);

        // one step keeps the mover within the halberd's 10 ft though it leaves the dagger's 5 ft: nothing happens
        skirmish.turnOf(mover, SPEED).move(route(at(6, 5), at(7, 5)));
        assertThat(skirmish.of(CombatEvent.Opportunity.class)).isEmpty();

        skirmish.turnOf(mover, SPEED).move(route(at(7, 5), at(8, 5)));
        assertThat(skirmish.of(CombatEvent.Opportunity.class)).containsExactly(struck(guard, mover, 9));
    }

    @Test
    void aCreatureWithNoMeleeAttackMakesNone() {
        Combatant mover = hero("mover", 20, at(6, 5));
        Combatant archer = foe("archer", at(5, 5), ranged("Longbow", 30));
        Skirmish skirmish = Skirmish.on(OPEN, mover, archer);

        skirmish.turnOf(mover, SPEED).move(route(at(6, 5), at(7, 5), at(8, 5)));

        assertThat(skirmish.of(CombatEvent.Opportunity.class)).isEmpty();
        assertThat(mover.hp()).isEqualTo(20);
        assertThat(skirmish.ctx().reactions().available(archer)).isTrue();
    }

    @Test
    void aWalkThatStaysInAReachOrComesIntoOneProvokesNothing() {
        Combatant mover = hero("mover", 20, at(6, 4));
        Combatant guard = foe("guard", at(5, 5), CLAW);
        Skirmish skirmish = Skirmish.on(OPEN, mover, guard);

        // round the guard, always next to it
        skirmish.turnOf(mover, SPEED).move(route(at(6, 4), at(6, 5), at(6, 6), at(5, 6), at(4, 6)));
        // and from outside its reach back into it
        Combatant comer = hero("comer", 20, at(8, 8));
        Skirmish second = Skirmish.on(OPEN, comer, foe("guard", at(5, 5), CLAW));
        second.turnOf(comer, SPEED).move(route(at(8, 8), at(7, 7), at(6, 6)));

        assertThat(skirmish.of(CombatEvent.Opportunity.class)).isEmpty();
        assertThat(second.of(CombatEvent.Opportunity.class)).isEmpty();
    }

    @Test
    void anAllyWalkingOutOfReachIsNotStruck() {
        Combatant mover = foe("mover", at(6, 5));
        Combatant packMate = foe("pack-mate", at(5, 5), CLAW);
        Skirmish skirmish = Skirmish.on(OPEN, mover, packMate);

        skirmish.turnOf(mover, SPEED).move(route(at(6, 5), at(7, 5), at(8, 5)));

        assertThat(skirmish.of(CombatEvent.Opportunity.class)).isEmpty();
    }

    @Test
    void aReachDoesNotCrossAWallSoLeavingItBehindOneProvokesNothing() {
        // The guard's 10 ft would cover the mover's cell by distance, but a wall the length of the grid stands
        // between them: the mover was never in its reach.
        Grid.Builder walled = Grid.builder(12, 5);
        for (int x = 0; x < 12; x++) {
            walled.wall(at(x, 2));
        }
        Combatant mover = hero("mover", 20, at(5, 3));
        Combatant guard = foe("guard", at(5, 1), melee("Glaive", 10, 6));
        Skirmish skirmish = Skirmish.on(walled.build(), mover, guard);

        skirmish.turnOf(mover, SPEED).move(route(at(5, 3), at(5, 4), at(6, 4)));

        assertThat(skirmish.of(CombatEvent.Opportunity.class)).isEmpty();
        assertThat(mover.hp()).isEqualTo(20);
    }

    // ---- one reaction a round -------------------------------------------------------------------

    @Test
    void aMoverThatLeavesTheSameReachTwiceInARoundIsStruckOnce() {
        Combatant mover = hero("mover", 20, at(6, 5));
        Combatant guard = foe("guard", at(5, 5), CLAW);
        Skirmish skirmish = Skirmish.on(OPEN, mover, guard);

        MoveOutcome outcome = skirmish.turnOf(mover, SPEED).move(route(at(6, 5), at(7, 5), at(6, 5), at(7, 5), at(8, 5)));

        assertThat(outcome).isEqualTo(MoveOutcome.ARRIVED);
        assertThat(skirmish.events()).containsExactly(
                struck(guard, mover, 4), moved(mover, 20, at(6, 5), at(7, 5), at(6, 5), at(7, 5), at(8, 5)));
        assertThat(mover.hp()).isEqualTo(20 - 4);
    }

    @Test
    void aSecondMoverInTheSameRoundWalksPastTheCreatureThatHasReacted() {
        Combatant first = hero("first", 20, at(6, 5));
        Combatant second = hero("second", 20, at(6, 6));
        Combatant guard = foe("guard", at(5, 5), CLAW);
        Skirmish skirmish = Skirmish.on(OPEN, first, second, guard);

        skirmish.turnOf(first, SPEED).move(route(at(6, 5), at(7, 5), at(8, 5)));
        assertThat(skirmish.turnOf(second, SPEED).threats()).isEmpty();
        skirmish.turnOf(second, SPEED).move(route(at(6, 6), at(7, 7), at(8, 8)));

        assertThat(skirmish.of(CombatEvent.Opportunity.class)).containsExactly(struck(guard, first, 4));
        assertThat(second.hp()).isEqualTo(20);
    }

    @Test
    void theReactionIsBackOnceTheReactorsOwnTurnHasStarted() {
        Combatant mover = hero("mover", 20, at(6, 5));
        Combatant guard = foe("guard", at(5, 5), CLAW);
        Skirmish skirmish = Skirmish.on(OPEN, mover, guard);

        skirmish.turnOf(mover, SPEED).move(route(at(6, 5), at(7, 5), at(6, 5)));
        skirmish.ctx().reactions().startTurnOf(mover);
        skirmish.turnOf(mover, SPEED).move(route(at(6, 5), at(7, 5), at(6, 5)));
        assertThat(skirmish.of(CombatEvent.Opportunity.class)).as("the mover's own turn gives the guard nothing back").hasSize(1);

        skirmish.ctx().reactions().startTurnOf(guard);
        skirmish.turnOf(mover, SPEED).move(route(at(6, 5), at(7, 5), at(6, 5)));
        assertThat(skirmish.of(CombatEvent.Opportunity.class)).hasSize(2);
    }

    @Test
    void anIncapacitatedCreatureDoesNotStrikeAndKeepsItsReaction() {
        Combatant mover = hero("mover", 20, at(6, 5));
        Combatant guard = foe("guard", at(5, 5), CLAW);
        guard.addCondition(Condition.STUNNED);
        Skirmish skirmish = Skirmish.on(OPEN, mover, guard);

        skirmish.turnOf(mover, SPEED).move(route(at(6, 5), at(7, 5), at(8, 5)));

        assertThat(skirmish.of(CombatEvent.Opportunity.class)).isEmpty();
        assertThat(skirmish.ctx().reactions().available(guard)).isTrue();
    }

    // ---- several threats, and a walk cut short --------------------------------------------------

    @Test
    void twoCreaturesWhoseReachOneStepLeavesStrikeInRosterOrder() {
        Combatant mover = hero("mover", 50, at(6, 5));
        Combatant listedSecond = foe("a-listed-second", at(5, 4), melee("Claw", 5, 3));
        Combatant listedFirst = foe("z-listed-first", at(5, 6), melee("Bite", 5, 5));
        Skirmish skirmish = Skirmish.on(OPEN, listedFirst, mover, listedSecond);

        skirmish.turnOf(mover, SPEED).move(route(at(6, 5), at(7, 5)));

        assertThat(skirmish.events()).containsExactly(
                struck(listedFirst, mover, 5), struck(listedSecond, mover, 3), moved(mover, 5, at(6, 5), at(7, 5)));
    }

    @Test
    void whenTheFirstDropsTheMoverTheSecondDoesNotStrikeAndStillHasItsReaction() {
        Combatant mover = hero("mover", 20, at(6, 5));
        Combatant first = foe("first", at(5, 4), melee("Maul", 5, 25));
        Combatant second = foe("second", at(5, 6), CLAW);
        Skirmish skirmish = Skirmish.on(OPEN, mover, first, second);
        TurnApi turn = skirmish.turnOf(mover, SPEED);

        MoveOutcome outcome = turn.move(route(at(6, 5), at(7, 5), at(8, 5)));

        assertThat(outcome).isEqualTo(MoveOutcome.STOPPED);
        assertThat(mover.isDying()).isTrue();
        assertThat(mover.position()).isEqualTo(at(6, 5));
        assertThat(turn.resources().movementFt()).isEqualTo(SPEED);
        assertThat(skirmish.events()).containsExactly(new CombatEvent.Down("mover"), struck(first, mover, 25, 20));
        assertThat(skirmish.ctx().reactions().available(first)).isFalse();
        assertThat(skirmish.ctx().reactions().available(second)).isTrue();
    }

    @Test
    void aMoverDroppedOnTheWayLiesWhereItWasStruck() {
        Combatant mover = hero("mover", 20, at(3, 5));
        Combatant guard = foe("guard", at(5, 5), melee("Maul", 5, 25));
        Skirmish skirmish = Skirmish.on(OPEN, mover, guard);
        TurnApi turn = skirmish.turnOf(mover, SPEED);

        // up to the guard, past it, and away: the reach is left on the third step
        MoveOutcome outcome = turn.move(route(at(3, 5), at(4, 4), at(5, 4), at(6, 3), at(7, 3)));

        assertThat(outcome).isEqualTo(MoveOutcome.STOPPED);
        assertThat(mover.position()).isEqualTo(at(5, 4));
        assertThat(mover.isDying()).isTrue();
        assertThat(turn.resources().movementFt()).isEqualTo(SPEED - 10);
        assertThat(skirmish.events()).containsExactly(
                moved(mover, 10, at(3, 5), at(4, 4), at(5, 4)), new CombatEvent.Down("mover"), struck(guard, mover, 25, 20));
    }

    @Test
    void aMoverKilledOutrightStaysWhereItFellEvenOnAnAllysCell() {
        Combatant mover = hero("mover", 20, at(3, 5));
        Combatant ally = hero("ally", 20, at(4, 5));
        Combatant guard = foe("guard", at(4, 6), melee("Maul", 5, 60));
        Skirmish skirmish = Skirmish.on(OPEN, mover, ally, guard);

        // through the ally and out of the guard's reach: struck on the ally's cell, and dead at once
        MoveOutcome outcome = skirmish.turnOf(mover, SPEED).move(route(at(3, 5), at(4, 5), at(5, 4), at(6, 4)));

        assertThat(outcome).isEqualTo(MoveOutcome.STOPPED);
        assertThat(mover.dead()).isTrue();
        assertThat(mover.position()).isEqualTo(at(4, 5));
        assertThat(skirmish.events()).containsExactly(
                moved(mover, 5, at(3, 5), at(4, 5)),
                new CombatEvent.Down("mover"),
                new CombatEvent.Death("mover"),
                struck(guard, mover, 60, 20));
    }

    /** Paralyzes whatever its owner hits, so that its Speed is 0, with a save nobody here can make. */
    private static final Feature NUMBING_BLOW = new Feature() {
        @Override
        public String id() {
            return "numbing-blow";
        }

        @Override
        public Optional<HitEffect> onHitEffect(OnHitContext ctx) {
            return Optional.of(new HitEffect(Ability.CON, 30, Condition.PARALYZED));
        }
    };

    private static Combatant numbing(Cell at) {
        return new Combatant(Skirmish.spec("stunner", Side.ENEMY, 100, at)
                .attacks(List.of(CLAW))
                .features(List.of(FeatureFactory.shared(NUMBING_BLOW)))
                .build());
    }

    private static CombatEvent numbed(Combatant striker, Combatant mover) {
        return CombatEvent.ConditionChange.gained(mover.id(), Condition.PARALYZED, striker.id(), "numbing-blow");
    }

    @Test
    void aMoverParalyzedByTheStrikeStopsThereAndCannotMoveAgainThatTurn() {
        Combatant mover = hero("mover", 20, at(6, 5));
        Combatant stunner = numbing(at(5, 5));
        Skirmish skirmish = Skirmish.on(OPEN, mover, stunner);
        TurnApi turn = skirmish.turnOf(mover, SPEED);

        MoveOutcome outcome = turn.move(route(at(6, 5), at(7, 5), at(8, 5)));

        assertThat(outcome).isEqualTo(MoveOutcome.STOPPED);
        assertThat(mover.hasCondition(Condition.PARALYZED)).isTrue();
        assertThat(mover.position()).isEqualTo(at(6, 5));
        assertThat(mover.hp()).isEqualTo(20 - 4);
        assertThat(turn.resources().movementFt()).isEqualTo(SPEED);
        assertThat(skirmish.of(CombatEvent.Move.class)).isEmpty();
        assertThat(skirmish.of(CombatEvent.Opportunity.class)).containsExactly(struck(stunner, mover, 4));

        assertThat(turn.move(route(at(6, 5), at(6, 4)))).isEqualTo(MoveOutcome.REFUSED);
        assertThat(mover.position()).isEqualTo(at(6, 5));
    }

    @Test
    void aMoverCutShortOnAnAllysCellIsPutBackOnTheLastFreeCellOfItsWalk() {
        Combatant mover = hero("mover", 20, at(2, 5));
        Combatant nearAlly = hero("near-ally", 20, at(4, 5));
        Combatant farAlly = hero("far-ally", 20, at(5, 5));
        Combatant stunner = numbing(at(4, 6));
        Skirmish skirmish = Skirmish.on(OPEN, mover, nearAlly, farAlly, stunner);
        TurnApi turn = skirmish.turnOf(mover, SPEED);

        // through both allies: the stunner's reach is left on the step off the second ally's cell
        MoveOutcome outcome = turn.move(route(at(2, 5), at(3, 5), at(4, 5), at(5, 5), at(6, 5), at(7, 5)));

        assertThat(outcome).isEqualTo(MoveOutcome.STOPPED);
        assertThat(mover.position()).isEqualTo(at(3, 5));
        assertThat(turn.resources().movementFt()).as("nothing is given back").isEqualTo(SPEED - 15);
        assertThat(skirmish.events()).containsExactly(
                moved(mover, 15, at(2, 5), at(3, 5), at(4, 5), at(5, 5)),
                numbed(stunner, mover),
                struck(stunner, mover, 4),
                moved(mover, 0, at(5, 5), at(4, 5), at(3, 5)));
    }

    @Test
    void aMoverDroppedOnAnAllysCellFallsBackTooAndProvokesNothingOnTheWayBack() {
        Combatant mover = hero("mover", 20, at(3, 5));
        Combatant ally = hero("ally", 20, at(4, 5));
        Combatant bruiser = foe("bruiser", at(3, 6), melee("Maul", 5, 25));
        // the way back takes the mover out of this one's reach, and it has its reaction: it must not strike
        Combatant watcher = foe("watcher", at(5, 4), CLAW);
        Skirmish skirmish = Skirmish.on(OPEN, mover, ally, bruiser, watcher);

        // the bruiser's reach is left on the step off the ally's cell
        MoveOutcome outcome = skirmish.turnOf(mover, SPEED).move(route(at(3, 5), at(4, 5), at(5, 5)));

        assertThat(outcome).isEqualTo(MoveOutcome.STOPPED);
        assertThat(mover.isDying()).isTrue();
        assertThat(mover.position()).isEqualTo(at(3, 5));
        assertThat(skirmish.events()).containsExactly(
                moved(mover, 5, at(3, 5), at(4, 5)),
                new CombatEvent.Down("mover"),
                struck(bruiser, mover, 25, 20),
                moved(mover, 0, at(4, 5), at(3, 5)));
        assertThat(skirmish.ctx().reactions().available(watcher)).isTrue();
    }

    @Test
    void aCellThatClosesOnTheWayEndsTheWalkBeforeIt() {
        // The mover's own concentration holds an opponent Paralyzed, so it may pass that cell. A strike on the way
        // breaks the concentration: the opponent is up again and may not be passed, so the walk ends before it.
        Combatant mover = hero("mover", 200, at(1, 5));
        Combatant held = foe("held", at(4, 5));
        Combatant striker = foe("striker", at(2, 6), melee("Maul", 5, 60));
        Skirmish skirmish = Skirmish.on(OPEN, mover, held, striker);
        mover.setConcentratingOn("hold");
        held.applyEffect(EffectSpec.of("mover", "Hold Person", new Ending.Rounds(10), Condition.PARALYZED).heldBy("mover"));
        TurnApi turn = skirmish.turnOf(mover, SPEED);
        assertThat(turn.passage().canEnter(at(4, 5))).isTrue();

        // The striker's reach is left on the step from (3, 5) onto the held one's cell. A hit for 60 calls for a
        // concentration save against 30, which no roll makes.
        MoveOutcome outcome = turn.move(route(at(1, 5), at(2, 5), at(3, 5), at(4, 5), at(5, 5)));

        assertThat(outcome).isEqualTo(MoveOutcome.STOPPED);
        assertThat(held.hasCondition(Condition.PARALYZED)).isFalse();
        assertThat(mover.position()).isEqualTo(at(3, 5));
        assertThat(turn.resources().movementFt()).isEqualTo(SPEED - 10);
        assertThat(skirmish.events()).containsExactly(
                moved(mover, 10, at(1, 5), at(2, 5), at(3, 5)),
                new CombatEvent.ConcentrationBroken("mover"),
                CombatEvent.ConditionChange.lost("held", Condition.PARALYZED, "mover", CombatEvent.ConditionChange.ENDED),
                struck(striker, mover, 60));
    }

    @Test
    void aCreatureFreedByAStrikeDoesNotStrikeOnThatStepAndMayOnALaterOne() {
        // Who strikes on a step is settled when the step begins. The mover holds one opponent Paralyzed by its own
        // concentration; that one and a striker both stand next to it, and its first step leaves both their reaches.
        // The striker is a threat at that moment and the held one is not. The strike breaks the concentration and
        // frees the held one at once: it can react, it has its reaction, and it does not strike on this step.
        Combatant mover = hero("mover", 200, at(5, 5));
        Combatant striker = foe("striker", at(4, 4), melee("Maul", 5, 60));
        Combatant held = foe("held", at(4, 6), CLAW);
        Skirmish skirmish = Skirmish.on(OPEN, mover, striker, held);
        mover.setConcentratingOn("hold");
        held.applyEffect(EffectSpec.of("mover", "Hold Person", new Ending.Rounds(10), Condition.PARALYZED).heldBy("mover"));
        TurnApi turn = skirmish.turnOf(mover, SPEED);
        assertThat(turn.threats()).extracting(threat -> threat.creature().id()).containsExactly("striker");

        // out of both reaches, back into the freed one's, and out of it again
        MoveOutcome outcome = turn.move(route(at(5, 5), at(6, 5), at(5, 6), at(6, 6)));

        assertThat(outcome).isEqualTo(MoveOutcome.ARRIVED);
        assertThat(held.hasCondition(Condition.PARALYZED)).isFalse();
        assertThat(skirmish.events()).containsExactly(
                new CombatEvent.ConcentrationBroken("mover"),
                CombatEvent.ConditionChange.lost("held", Condition.PARALYZED, "mover", CombatEvent.ConditionChange.ENDED),
                struck(striker, mover, 60),
                moved(mover, 10, at(5, 5), at(6, 5), at(5, 6)),
                struck(held, mover, 4),
                moved(mover, 5, at(5, 6), at(6, 6)));
        assertThat(mover.hp()).isEqualTo(200 - 60 - 4);
    }

    @Test
    void aCreatureFreedByAStrikeStillHasItsReactionWhenTheWalkEndsWithoutLeavingItsReachAgain() {
        Combatant mover = hero("mover", 200, at(5, 5));
        Combatant striker = foe("striker", at(4, 4), melee("Maul", 5, 60));
        Combatant held = foe("held", at(4, 6), CLAW);
        Skirmish skirmish = Skirmish.on(OPEN, mover, striker, held);
        mover.setConcentratingOn("hold");
        held.applyEffect(EffectSpec.of("mover", "Hold Person", new Ending.Rounds(10), Condition.PARALYZED).heldBy("mover"));

        MoveOutcome outcome = skirmish.turnOf(mover, SPEED).move(route(at(5, 5), at(6, 5), at(7, 5)));

        assertThat(outcome).isEqualTo(MoveOutcome.ARRIVED);
        assertThat(skirmish.of(CombatEvent.Opportunity.class)).containsExactly(struck(striker, mover, 60));
        assertThat(Conditions.canReact(held)).as("the held one is free by the time the step is taken").isTrue();
        assertThat(skirmish.ctx().reactions().available(held)).isTrue();
    }

    // ---- a turn that a strike has ended ---------------------------------------------------------

    @Test
    void aCreatureStruckDownOnItsOwnWalkDoesNothingMoreThatTurn() {
        Combatant mover = new Combatant(Skirmish.spec("mover", Side.PARTY, 20, at(6, 5))
                .attacks(List.of(melee("Sword", 5, 5)))
                .resources(List.of(ResourceSpec.longRest(ResourceIds.LAY_ON_HANDS, 10), ResourceSpec.longRest(ResourceIds.HUNTERS_MARK, 1)))
                .spellcasting(new SpellcastingSpec(Ability.WIS, List.of(), List.of(), List.of(SpellCatalog.HUNTERS_MARK), false))
                .build());
        Combatant ally = hero("ally", 20, at(6, 6));
        ally.takeDamage(5);
        Combatant guard = foe("guard", at(5, 5), melee("Maul", 5, 25));
        Skirmish skirmish = Skirmish.on(OPEN, mover, ally, guard);
        TurnApi turn = skirmish.turnOf(mover, SPEED);
        assertThat(turn.move(route(at(6, 5), at(7, 5), at(6, 5)))).isEqualTo(MoveOutcome.STOPPED);
        assertThat(mover.isDying()).isTrue();

        assertThat(turn.attack(guard, mover.attacks().get(0))).isEmpty();
        assertThat(turn.layOnHands(ally)).isEmpty();
        assertThat(turn.castSpell(SpellCatalog.HUNTERS_MARK, guard)).isEmpty();
        assertThat(turn.moveMark(guard)).isFalse();

        assertThat(guard.hp()).isEqualTo(100);
        assertThat(ally.hp()).isEqualTo(15);
        assertThat(mover.resourceCount(ResourceIds.LAY_ON_HANDS)).isEqualTo(10);
        assertThat(mover.markedTarget()).isNull();
        assertThat(turn.resources().action()).isTrue();
        assertThat(turn.resources().bonus()).isTrue();
    }

    @Test
    void aCreatureStruckDownOnItsOwnWalkCastsNoSpellAndUsesNoSaveAction() {
        Spell bolt = new Spell("bolt", "Bolt", 0, Spell.CastingTime.ACTION, 120, false,
                SpellKind.AttackDamage.of((slot, level) -> Dice.of(0, 1, 9), DamageType.FIRE));
        SaveAction burst = new SaveAction("Burst", SaveAction.Cost.ACTION, new Area.Emanation(10), Ability.DEX, 30,
                Dice.of(0, 1, 6), DamageType.FIRE, List.of(), false, false, new SaveAction.Usage.AtWill(), List.of(), null, null);
        Combatant mover = new Combatant(Skirmish.spec("mover", Side.PARTY, 20, at(6, 5))
                .spellcasting(new SpellcastingSpec(Ability.CHA, List.of(), List.of(bolt), List.of(), false))
                .saveActions(List.of(burst))
                .build());
        Combatant guard = foe("guard", at(5, 5), melee("Maul", 5, 25));
        Skirmish skirmish = Skirmish.on(OPEN, mover, guard);

        // while it stands, it can do either: a turn each, both of which reach the guard
        assertThat(skirmish.turnOf(mover, SPEED).castSpell(bolt, guard)).isPresent();
        assertThat(skirmish.turnOf(mover, SPEED).useSaveAction(burst, guard.position())).hasValue(6);
        int guardHp = guard.hp();
        int eventsSoFar = skirmish.events().size();

        TurnApi turn = skirmish.turnOf(mover, SPEED);
        assertThat(turn.move(route(at(6, 5), at(7, 5), at(6, 5)))).isEqualTo(MoveOutcome.STOPPED);
        assertThat(mover.isDying()).isTrue();
        int eventsAfterTheWalk = skirmish.events().size();
        assertThat(eventsAfterTheWalk).isGreaterThan(eventsSoFar);

        assertThat(turn.castSpell(bolt, guard)).isEmpty();
        assertThat(turn.useSaveAction(burst, guard.position())).isEmpty();

        assertThat(guard.hp()).isEqualTo(guardHp);
        assertThat(skirmish.events()).hasSize(eventsAfterTheWalk);
        assertThat(turn.resources().action()).isTrue();
    }

    @Test
    void aCreatureStunnedOnItsOwnWalkDoesNothingMoreThatTurn() {
        Combatant mover = new Combatant(Skirmish.spec("mover", Side.PARTY, 20, at(6, 5)).attacks(List.of(melee("Sword", 5, 5))).build());
        Combatant stunner = numbing(at(5, 5));
        Skirmish skirmish = Skirmish.on(OPEN, mover, stunner);
        TurnApi turn = skirmish.turnOf(mover, SPEED);
        assertThat(turn.attack(stunner, mover.attacks().get(0))).as("before the walk it can attack").hasValue(5);
        TurnApi next = skirmish.turnOf(mover, SPEED);

        assertThat(next.move(route(at(6, 5), at(7, 5), at(6, 5)))).isEqualTo(MoveOutcome.STOPPED);

        assertThat(next.attack(stunner, mover.attacks().get(0))).isEmpty();
        assertThat(stunner.hp()).isEqualTo(100 - 5);
        assertThat(next.resources().action()).isTrue();
    }

    // ---- Incapacitated is not held: actions go, the walk stays ------------------------------------

    /**
     * The seed's text of the condition (SRD 5.2.1): "Inactive. You can't take any action, Bonus Action, or Reaction."
     * It says nothing of Speed, so a creature that is Incapacitated and not held in place can still be walked.
     */
    @Test
    void aCreatureThatIsIncapacitatedAndHasSpeedLeftCanBeWalkedAndCanTakeNoAction() {
        Combatant mover = new Combatant(Skirmish.spec("mover", Side.PARTY, 20, at(6, 5)).attacks(List.of(melee("Sword", 5, 5))).build());
        Combatant guard = foe("guard", at(7, 6));
        mover.addCondition(Condition.INCAPACITATED);
        Skirmish skirmish = Skirmish.on(OPEN, mover, guard);
        TurnApi turn = skirmish.turnOf(mover, SPEED);
        assertThat(Conditions.isIncapacitated(mover)).isTrue();
        assertThat(Conditions.effectiveSpeedFt(mover)).isEqualTo(SPEED);

        assertThat(turn.move(route(at(6, 5), at(6, 6), at(6, 7)))).isEqualTo(MoveOutcome.ARRIVED);
        assertThat(mover.position()).isEqualTo(at(6, 7));
        assertThat(turn.resources().movementFt()).isEqualTo(SPEED - 10);

        assertThat(turn.attack(guard, mover.attacks().get(0))).isEmpty();
        assertThat(guard.hp()).isEqualTo(100);
        assertThat(turn.resources().action()).isTrue();
    }

    /** Leaves whatever its owner hits Incapacitated and no more than that, with a save nobody here can make. */
    private static final Feature DAZING_BLOW = new Feature() {
        @Override
        public String id() {
            return "dazing-blow";
        }

        @Override
        public Optional<HitEffect> onHitEffect(OnHitContext ctx) {
            return Optional.of(new HitEffect(Ability.CON, 30, Condition.INCAPACITATED));
        }
    };

    @Test
    void aMoverLeftIncapacitatedByAStrikeWalksOnAndCanTakeNoActionAfterwards() {
        Combatant mover = new Combatant(Skirmish.spec("mover", Side.PARTY, 20, at(6, 5)).attacks(List.of(melee("Sword", 5, 5))).build());
        // (named so that its attack roll under the tests' seed is not a natural 1: the hit is asserted below)
        Combatant dazer = new Combatant(Skirmish.spec("brawler", Side.ENEMY, 100, at(5, 5))
                .attacks(List.of(CLAW))
                .features(List.of(FeatureFactory.shared(DAZING_BLOW)))
                .build());
        Skirmish skirmish = Skirmish.on(OPEN, mover, dazer);
        TurnApi turn = skirmish.turnOf(mover, SPEED);

        MoveOutcome outcome = turn.move(route(at(6, 5), at(7, 5), at(8, 5)));

        assertThat(mover.hasCondition(Condition.INCAPACITATED)).isTrue();
        assertThat(outcome).as("the strike took its actions, not its Speed").isEqualTo(MoveOutcome.ARRIVED);
        assertThat(mover.position()).isEqualTo(at(8, 5));
        assertThat(skirmish.events()).containsExactly(
                CombatEvent.ConditionChange.gained("mover", Condition.INCAPACITATED, "brawler", "dazing-blow"),
                struck(dazer, mover, 4),
                moved(mover, 10, at(6, 5), at(7, 5), at(8, 5)));

        assertThat(turn.move(route(at(8, 5), at(7, 5), at(6, 5)))).as("and it may walk again").isEqualTo(MoveOutcome.ARRIVED);
        assertThat(turn.attack(dazer, mover.attacks().get(0))).as("but it may not act").isEmpty();
        assertThat(dazer.hp()).isEqualTo(100);
    }

    @Test
    void aCreatureHeldInPlaceButNotIncapacitatedCannotWalkAndCanStillAct() {
        Combatant mover = new Combatant(Skirmish.spec("mover", Side.PARTY, 20, at(6, 5)).attacks(List.of(melee("Sword", 5, 5))).build());
        Combatant guard = foe("guard", at(5, 5));
        mover.addCondition(Condition.GRAPPLED);
        Skirmish skirmish = Skirmish.on(OPEN, mover, guard);
        TurnApi turn = skirmish.turnOf(mover, SPEED);

        assertThat(turn.move(route(at(6, 5), at(7, 5)))).isEqualTo(MoveOutcome.REFUSED);
        assertThat(turn.attack(guard, mover.attacks().get(0))).hasValue(5);
        assertThat(guard.hp()).isEqualTo(100 - 5);
    }

    // ---- teleport -------------------------------------------------------------------------------

    @Test
    void aTeleportLogsItsTwoCellsAndProvokesNothing() {
        Combatant mover = hero("mover", 20, at(6, 5));
        Combatant guard = foe("guard", at(5, 5), CLAW);
        mover.addCondition(Condition.RESTRAINED);
        Skirmish skirmish = Skirmish.on(OPEN, mover, guard);

        boolean landed = skirmish.resolvers().movement().teleport(mover, at(10, 8), 20);

        assertThat(landed).as("a Speed of 0 does not hold a teleport back").isTrue();
        assertThat(mover.position()).isEqualTo(at(10, 8));
        assertThat(skirmish.events())
                .containsExactly(new CombatEvent.Move("mover", at(6, 5), at(10, 8), 20, List.of(at(6, 5), at(10, 8))));
        assertThat(skirmish.ctx().reactions().available(guard)).isTrue();
        assertThat(mover.hp()).isEqualTo(20);
    }

    @Test
    void aTeleportIsRefusedOntoATakenCellAWallOrBeyondItsRange() {
        Grid grid = Grid.builder(12, 12).wall(at(8, 8)).build();
        Combatant mover = hero("mover", 20, at(6, 5));
        Combatant ally = hero("ally", 20, at(7, 5));
        Combatant dying = foe("dying", at(7, 6));
        dying.takeDamage(100);
        Combatant dead = foe("dead", at(7, 4));
        dead.setDead(true);
        Skirmish skirmish = Skirmish.on(grid, mover, ally, dying, dead);
        MovementResolver movement = skirmish.resolvers().movement();

        assertThat(movement.teleport(mover, at(7, 5), 30)).as("an ally's cell").isFalse();
        assertThat(movement.teleport(mover, at(7, 6), 30)).as("a dying opponent's cell").isFalse();
        assertThat(movement.teleport(mover, at(8, 8), 30)).as("a wall").isFalse();
        assertThat(movement.teleport(mover, at(6, 12), 60)).as("off the grid").isFalse();
        assertThat(movement.teleport(mover, at(6, 5), 30)).as("its own cell").isFalse();
        assertThat(movement.teleport(mover, at(11, 5), 20)).as("25 ft away with a range of 20").isFalse();
        assertThat(mover.position()).isEqualTo(at(6, 5));
        assertThat(skirmish.events()).isEmpty();

        assertThat(movement.teleport(mover, at(10, 5), 20)).as("exactly at its range").isTrue();
        assertThat(movement.teleport(mover, at(7, 4), 30)).as("where a dead creature lies").isTrue();
    }

    // ---- Divine Smite and the reaction ----------------------------------------------------------

    @Test
    void divineSmiteSpendsNoSlotOnAnOpportunityAttackAndDealsNothingExtra() {
        SpellcastingSpec slots = new SpellcastingSpec(Ability.CHA, List.of(new SpellcastingSpec.Slot(1, 2)), List.of(), List.of(), false);
        Combatant paladin = new Combatant(Skirmish.spec("paladin", Side.ENEMY, 100, at(5, 5))
                .attacks(List.of(CLAW))
                .features(List.of(DivineSmiteFeature::new))
                .spellcasting(slots)
                .build());
        Combatant mover = hero("mover", 200, at(6, 5));
        Skirmish skirmish = Skirmish.on(OPEN, mover, paladin);

        skirmish.turnOf(mover, SPEED).move(route(at(6, 5), at(7, 5), at(6, 5)));

        assertThat(skirmish.of(CombatEvent.Opportunity.class)).containsExactly(struck(paladin, mover, 4));
        assertThat(paladin.slotCount(1)).isEqualTo(2);

        // the same paladin smites with the same weapon on its own turn, so the reaction is what held it back
        assertThat(skirmish.turnOf(paladin, SPEED).attack(mover, CLAW).orElseThrow()).isGreaterThan(4);
        assertThat(paladin.slotCount(1)).isEqualTo(1);
    }
}
