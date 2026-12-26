package org.omnomnom.dnd.sim.domain.combat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.omnomnom.dnd.sim.domain.combat.Skirmish.at;
import static org.omnomnom.dnd.sim.domain.combat.Skirmish.foe;
import static org.omnomnom.dnd.sim.domain.combat.Skirmish.melee;
import static org.omnomnom.dnd.sim.domain.combat.Skirmish.route;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.content.feature.CunningActionFeature;
import org.omnomnom.dnd.sim.domain.content.feature.MartialArtsFeature;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.grid.Grid;
import org.omnomnom.dnd.sim.domain.grid.Route;

/**
 * The Disengage action, and the Disengage and the Dash that a feature lets a creature take as a Bonus Action: what they cost,
 * what they do, and when they are refused. Who takes them and when is the policy's business.
 */
class DisengageTest {

    private static final Grid OPEN = Grid.open(20, 12);
    private static final int SPEED = 30;
    private static final String SPY = "spy";
    private static final AttackProfile SWORD = melee("Sword", 5, 5);
    /** Out of the reach of all three foes of {@link #surrounded}, step by step. */
    private static final Route OUT = route(at(5, 5), at(6, 5), at(7, 5), at(8, 5));

    private static CombatantSpec.Builder spySpec() {
        return Skirmish.spec(SPY, Side.PARTY, 200, at(5, 5)).attacks(List.of(SWORD));
    }

    private static Combatant spy(boolean dashes) {
        return new Combatant(spySpec().features(List.of(() -> new CunningActionFeature(dashes))).build());
    }

    private static Skirmish surrounded(Combatant spy) {
        return Skirmish.on(OPEN, spy, foe("one", at(4, 4), SWORD), foe("two", at(4, 5), SWORD), foe("three", at(4, 6), SWORD));
    }

    private static CombatEvent disengaged(String cost) {
        return CombatEvent.AbilityUse.harmless(SPY, "Disengage", cost);
    }

    @Test
    void withoutItAWalkOutOfThreeReachesIsStruckByAllThree() {
        Combatant spy = spy(true);
        Skirmish skirmish = surrounded(spy);
        TurnApi turn = skirmish.turnOf(spy, SPEED);
        assertThat(turn.threats()).hasSize(3);
        turn.move(OUT);
        assertThat(skirmish.of(CombatEvent.Opportunity.class)).hasSize(3);
    }

    @Test
    void afterItAWalkOutOfThreeReachesProvokesNobody() {
        Combatant spy = spy(false);
        Skirmish skirmish = surrounded(spy);
        TurnApi turn = skirmish.turnOf(spy, SPEED);

        assertThat(turn.disengageForBonusAction()).isTrue();

        assertThat(turn.threats()).isEmpty();
        assertThat(turn.move(OUT)).isEqualTo(MoveOutcome.ARRIVED);
        assertThat(skirmish.of(CombatEvent.Opportunity.class)).isEmpty();
        assertThat(turn.resources().bonus()).isFalse();
        assertThat(turn.resources().action()).isTrue();
        assertThat(skirmish.events()).first().isEqualTo(disengaged("bonus-action"));
    }

    @Test
    void theActionBuysItForAnybody() {
        Combatant spy = new Combatant(spySpec().extraAttacks(1).build());
        Skirmish skirmish = surrounded(spy);
        TurnApi turn = skirmish.turnOf(spy, SPEED);

        assertThat(turn.disengage()).isTrue();

        assertThat(turn.threats()).isEmpty();
        assertThat(turn.resources().action()).isFalse();
        assertThat(turn.resources().attacksRemaining()).isZero();
        assertThat(turn.resources().bonus()).isTrue();
        assertThat(skirmish.events()).containsExactly(disengaged("action"));
        assertThat(turn.disengage()).as("without an action").isFalse();
        assertThat(skirmish.events()).hasSize(1);
    }

    /** One that has Disengaged gains nothing by doing it again, so the second is refused and costs nothing. */
    @Test
    void aSecondOneOfTheSameTurnIsRefused() {
        Combatant spy = spy(true);
        Skirmish skirmish = surrounded(spy);
        TurnApi turn = skirmish.turnOf(spy, SPEED);
        assertThat(turn.disengageForBonusAction()).isTrue();
        assertThat(turn.disengage()).isFalse();
        assertThat(turn.resources().action()).isTrue();
        TurnApi another = skirmish.turnOf(spy, SPEED);
        assertThat(another.disengage()).isTrue();
        assertThat(another.disengageForBonusAction()).isFalse();
        assertThat(another.resources().bonus()).isTrue();
        assertThat(skirmish.events()).containsExactly(disengaged("bonus-action"), disengaged("action"));
    }

    @Test
    void itIsOverWithTheTurn() {
        Combatant spy = spy(true);
        Skirmish skirmish = surrounded(spy);
        assertThat(skirmish.turnOf(spy, SPEED).disengageForBonusAction()).isTrue();
        assertThat(MovementRules.threatsTo(skirmish.ctx(), spy)).isEmpty();
        skirmish.ctx().turnIsDone();
        assertThat(MovementRules.threatsTo(skirmish.ctx(), spy)).as("on nobody's turn").hasSize(3);
        assertThat(skirmish.turnOf(spy, SPEED).threats()).as("on its next turn").hasSize(3);
    }

    /** Nor does it go for anybody else: the turn is the spy's, and its ally's walk provokes as ever. */
    @Test
    void itIsForWhoeverTookItOnly() {
        Combatant spy = spy(true);
        Combatant ally = new Combatant(Skirmish.spec("ally", Side.PARTY, 50, at(5, 4)).build());
        Skirmish skirmish = Skirmish.on(OPEN, spy, ally, foe("one", at(4, 5), SWORD));
        assertThat(skirmish.turnOf(spy, SPEED).disengageForBonusAction()).isTrue();
        assertThat(MovementRules.threatsTo(skirmish.ctx(), ally)).hasSize(1);
    }

    @Test
    void aDashForABonusActionAddsTheSpeedAndLeavesTheAction() {
        Combatant spy = spy(true);
        Skirmish skirmish = surrounded(spy);
        TurnApi turn = skirmish.turnOf(spy, SPEED);

        assertThat(turn.dashForBonusAction()).isTrue();

        assertThat(turn.resources().movementFt()).isEqualTo(2 * SPEED);
        assertThat(turn.resources().action()).isTrue();
        assertThat(turn.resources().bonus()).isFalse();
        assertThat(skirmish.events()).containsExactly(new CombatEvent.Dash(SPY, "bonus-action"));
        assertThat(turn.dashForBonusAction()).as("a second time").isFalse();
        assertThat(turn.disengageForBonusAction()).as("nor anything else for it").isFalse();
        assertThat(turn.dash()).as("and once more with the action").isTrue();
        assertThat(turn.resources().movementFt()).isEqualTo(3 * SPEED);
    }

    /** "takes the Disengage or Hide action": a goblin does not Dash for a Bonus Action, and who has no such feature does neither. */
    @Test
    void eachIsRefusedWithoutTheFeatureForIt() {
        Combatant goblin = spy(false);
        TurnApi turn = surrounded(goblin).turnOf(goblin, SPEED);
        assertThat(turn.dashForBonusAction()).isFalse();
        assertThat(turn.resources().bonus()).isTrue();
        assertThat(turn.resources().movementFt()).isEqualTo(SPEED);

        Combatant nobody = new Combatant(spySpec().build());
        Skirmish skirmish = surrounded(nobody);
        TurnApi its = skirmish.turnOf(nobody, SPEED);
        assertThat(its.dashForBonusAction()).isFalse();
        assertThat(its.disengageForBonusAction()).isFalse();
        assertThat(its.resources().bonus()).isTrue();
        assertThat(its.threats()).hasSize(3);
        assertThat(skirmish.events()).isEmpty();
    }

    @Test
    void whoCannotActDoesNeither() {
        Combatant spy = spy(true);
        Skirmish skirmish = surrounded(spy);
        TurnApi turn = skirmish.turnOf(spy, SPEED);
        spy.addCondition(Condition.STUNNED);
        assertThat(turn.disengage()).isFalse();
        assertThat(turn.disengageForBonusAction()).isFalse();
        assertThat(turn.dashForBonusAction()).isFalse();
        assertThat(turn.resources().bonus()).isTrue();
        assertThat(skirmish.events()).isEmpty();
    }

    @Test
    void whoIsHeldGainsNothingByADashAndKeepsItsBonusAction() {
        Combatant spy = spy(true);
        Skirmish skirmish = surrounded(spy);
        TurnApi turn = skirmish.turnOf(spy, SPEED);
        spy.addCondition(Condition.GRAPPLED);
        assertThat(turn.dashForBonusAction()).isFalse();
        assertThat(turn.resources().bonus()).isTrue();
    }

    /** A creature with its action or a Bonus Action, not both, loses the one with the other. */
    @Test
    void whoHasOneOfTheTwoPaysWithBoth() {
        for (boolean dash : new boolean[] {false, true}) {
            Combatant spy = spy(true);
            Skirmish skirmish = surrounded(spy);
            TurnApi turn = TurnActions.begin(spy, new TurnResources(SPEED, 0, true), skirmish.resolvers());
            assertThat(dash ? turn.dashForBonusAction() : turn.disengageForBonusAction()).isTrue();
            assertThat(turn.resources().action()).isFalse();
        }
    }

    /** The strikes of Martial Arts are the monk's Bonus Action: it makes them or it slips away, and never both. */
    @Test
    void aMonkHasItsStrikesOrItsStepAndNotBoth() {
        Combatant monk = new Combatant(spySpec().features(List.of(() -> new MartialArtsFeature(2), () -> new CunningActionFeature(true))).build());
        Skirmish skirmish = surrounded(monk);
        Combatant one = skirmish.ctx().roster().find("one").orElseThrow();
        AttackProfile strike = melee("Unarmed Strike", 5, 1);

        TurnResources stepping = new TurnResources(SPEED, 0);
        stepping.bonusStrikes = 2;
        TurnApi steps = TurnActions.begin(monk, stepping, skirmish.resolvers());
        assertThat(steps.attack(one, strike)).isPresent();
        assertThat(steps.disengageForBonusAction()).isTrue();
        assertThat(steps.attack(one, strike)).as("a strike after the Bonus Action has gone").isEmpty();

        TurnResources striking = new TurnResources(SPEED, 0);
        striking.bonusStrikes = 2;
        TurnApi strikes = TurnActions.begin(monk, striking, skirmish.resolvers());
        assertThat(strikes.attack(one, strike)).isPresent();
        assertThat(strikes.resources().bonus()).as("the action pays for the first").isTrue();
        assertThat(strikes.attack(one, strike)).isPresent();
        assertThat(strikes.resources().bonus()).isFalse();
        assertThat(strikes.disengageForBonusAction()).isFalse();
        assertThat(strikes.dashForBonusAction()).isFalse();
        assertThat(strikes.attack(one, strike)).as("the second strike of the two").isPresent();
        assertThat(strikes.attack(one, strike)).isEmpty();
    }
}
