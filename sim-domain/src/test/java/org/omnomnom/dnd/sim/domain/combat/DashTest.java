package org.omnomnom.dnd.sim.domain.combat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.omnomnom.dnd.sim.domain.combat.Skirmish.at;
import static org.omnomnom.dnd.sim.domain.combat.Skirmish.foe;
import static org.omnomnom.dnd.sim.domain.combat.Skirmish.melee;
import static org.omnomnom.dnd.sim.domain.combat.Skirmish.route;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.grid.Grid;

/**
 * The Dash action as the engine has it: it spends the action for extra movement equal to the creature's Speed, and is
 * refused when there is no action to spend or no Speed to add. Who takes it and when is the policy's business.
 */
class DashTest {

    private static final Grid OPEN = Grid.open(20, 12);
    private static final int SPEED = 30;
    private static final AttackProfile SWORD = melee("Sword", 5, 5);

    private static Combatant runner() {
        return new Combatant(Skirmish.spec("runner", Side.PARTY, 20, at(1, 5)).attacks(List.of(SWORD)).extraAttacks(1).build());
    }

    @Test
    void aDashSpendsTheActionAndAddsTheCreaturesSpeedToItsMovement() {
        Combatant runner = runner();
        Skirmish skirmish = Skirmish.on(OPEN, runner, foe("far", at(18, 5)));
        TurnApi turn = skirmish.turnOf(runner, SPEED);

        assertThat(turn.dash()).isTrue();

        assertThat(turn.resources().action()).isFalse();
        assertThat(turn.resources().bonus()).isTrue();
        assertThat(turn.resources().movementFt()).isEqualTo(2 * SPEED);
        assertThat(skirmish.events()).containsExactly(new CombatEvent.Dash("runner"));
    }

    @Test
    void theMovementOfADashCanBeWalked() {
        Combatant runner = runner();
        Skirmish skirmish = Skirmish.on(OPEN, runner, foe("far", at(18, 5)));
        TurnApi turn = skirmish.turnOf(runner, SPEED);
        turn.dash();

        MoveOutcome outcome = turn.move(route(
                at(1, 5), at(2, 5), at(3, 5), at(4, 5), at(5, 5), at(6, 5), at(7, 5), at(8, 5), at(9, 5), at(10, 5), at(11, 5),
                at(12, 5), at(13, 5)));

        assertThat(outcome).isEqualTo(MoveOutcome.ARRIVED);
        assertThat(runner.position()).isEqualTo(at(13, 5));
        assertThat(turn.resources().movementFt()).isZero();
    }

    @Test
    void movementAlreadySpentIsNotGivenBackAndADashAddsToWhatIsLeft() {
        Combatant runner = runner();
        TurnApi turn = Skirmish.on(OPEN, runner, foe("far", at(18, 5))).turnOf(runner, SPEED);
        turn.move(route(at(1, 5), at(2, 5), at(3, 5)));

        assertThat(turn.dash()).isTrue();

        assertThat(turn.resources().movementFt()).isEqualTo(SPEED - 10 + SPEED);
    }

    @Test
    void aDashIsRefusedWhenTheActionIsSpentAndChangesNothing() {
        Combatant runner = runner();
        Combatant near = foe("near", at(2, 5));
        Skirmish skirmish = Skirmish.on(OPEN, runner, near);
        TurnApi turn = skirmish.turnOf(runner, SPEED);
        assertThat(turn.attack(near, SWORD)).as("the attack is made, hit or miss").isPresent();
        int eventsSoFar = skirmish.events().size();

        assertThat(turn.dash()).isFalse();

        assertThat(turn.resources().movementFt()).isEqualTo(SPEED);
        assertThat(turn.resources().attacksRemaining()).as("the Extra Attack of the Attack action is still there").isEqualTo(1);
        assertThat(skirmish.events()).hasSize(eventsSoFar);
        assertThat(skirmish.of(CombatEvent.Dash.class)).isEmpty();

        assertThat(turn.dash()).as("nor a second time on a turn that did Dash").isFalse();
    }

    @Test
    void aSecondDashOnOneTurnIsRefused() {
        Combatant runner = runner();
        Skirmish skirmish = Skirmish.on(OPEN, runner, foe("far", at(18, 5)));
        TurnApi turn = skirmish.turnOf(runner, SPEED);

        assertThat(turn.dash()).isTrue();
        assertThat(turn.dash()).isFalse();

        assertThat(turn.resources().movementFt()).isEqualTo(2 * SPEED);
        assertThat(skirmish.of(CombatEvent.Dash.class)).hasSize(1);
    }

    @Test
    void aCreatureWhoseSpeedIsZeroCannotDashAndKeepsItsAction() {
        for (Condition held : List.of(Condition.GRAPPLED, Condition.RESTRAINED)) {
            Combatant runner = runner();
            runner.addCondition(held);
            Combatant near = foe("near", at(2, 5));
            Skirmish skirmish = Skirmish.on(OPEN, runner, near);
            TurnApi turn = skirmish.turnOf(runner, 0);

            assertThat(turn.dash()).as("%s", held).isFalse();

            assertThat(turn.resources().action()).as("%s", held).isTrue();
            assertThat(turn.resources().movementFt()).as("%s", held).isZero();
            assertThat(skirmish.events()).as("%s", held).isEmpty();
            assertThat(turn.attack(near, SWORD)).as("%s: it can still attack", held).isPresent();
        }
    }

    @Test
    void exhaustionShortensADashAsItShortensAMove() {
        Combatant runner = runner();
        runner.gainExhaustion(2);
        TurnApi turn = Skirmish.on(OPEN, runner, foe("far", at(18, 5))).turnOf(runner, SPEED - 10);

        assertThat(turn.dash()).isTrue();

        assertThat(turn.resources().movementFt()).isEqualTo(2 * (SPEED - 10));
    }

    @Test
    void aCreatureThatCanNoLongerActCannotDash() {
        Combatant runner = runner();
        runner.addCondition(Condition.INCAPACITATED);
        Skirmish skirmish = Skirmish.on(OPEN, runner, foe("far", at(18, 5)));
        TurnApi turn = skirmish.turnOf(runner, SPEED);

        assertThat(turn.dash()).isFalse();

        assertThat(turn.resources().action()).isTrue();
        assertThat(turn.resources().movementFt()).isEqualTo(SPEED);
        assertThat(skirmish.events()).isEmpty();
    }

    @Test
    void afterADashTheAttackActionIsGoneAndNoExtraAttackFollows() {
        Combatant runner = runner();
        Combatant near = foe("near", at(2, 5));
        Skirmish skirmish = Skirmish.on(OPEN, runner, near);
        TurnApi turn = skirmish.turnOf(runner, SPEED);

        turn.dash();

        assertThat(turn.resources().attacksRemaining()).isZero();
        assertThat(turn.attack(near, SWORD)).isEmpty();
        assertThat(near.hp()).isEqualTo(100);
        assertThat(skirmish.of(CombatEvent.Attack.class)).isEmpty();
    }
}
