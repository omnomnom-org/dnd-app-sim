package org.omnomnom.dnd.sim.domain.combat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.omnomnom.dnd.sim.domain.combat.Skirmish.at;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.content.feature.AdrenalineRushFeature;
import org.omnomnom.dnd.sim.domain.content.feature.CunningActionFeature;
import org.omnomnom.dnd.sim.domain.content.feature.RageFeature;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.grid.Grid;

/** The Bonus Actions of a species: an orc's Adrenaline Rush, a goliath's Cloud's Jaunt and a high elf's Misty Step. */
class SpeciesBonusActionsTest {

    private static final int SPEED = 30;
    private static final int RUSHES = 3;
    private static final SpecialMove.Teleport JAUNT = new SpecialMove.Teleport("Cloud's Jaunt", SaveAction.Cost.BONUS_ACTION, 30,
            new SaveAction.Usage.Pool(ResourceIds.GIANT_ANCESTRY));
    private static final SpecialMove.Teleport MISTY_STEP = new SpecialMove.Teleport("Misty Step", SaveAction.Cost.BONUS_ACTION, 30,
            new SaveAction.Usage.Pool(ResourceIds.MISTY_STEP), 2, true);
    private static final ResourceSpec RUSH_POOL =
            new ResourceSpec(ResourceIds.ADRENALINE_RUSH, RUSHES, Recharge.FULL, Recharge.FULL);

    private static Skirmish withAnOgre(Combatant hero) {
        Combatant ogre = new Combatant(Skirmish.spec("ogre", Side.ENEMY, 500, at(20, 5)).build());
        return Skirmish.on(Grid.open(30, 12), hero, ogre);
    }

    private static CombatantSpec.Builder hero() {
        return Skirmish.spec("hero", Side.PARTY, 100, at(5, 5));
    }

    private static Combatant orc(FeatureFactory... more) {
        List<FeatureFactory> features = new ArrayList<>(List.of(FeatureFactory.shared(new AdrenalineRushFeature(3))));
        features.addAll(List.of(more));
        return new Combatant(hero().features(features).resources(List.of(RUSH_POOL)).build());
    }

    private static int rushes(Combatant hero) {
        return hero.resourceCount(ResourceIds.ADRENALINE_RUSH);
    }

    @Test
    void aRushIsADashForTheBonusActionThatGivesTemporaryHitPoints() {
        Combatant orc = orc();
        Skirmish skirmish = withAnOgre(orc);
        TurnApi turn = skirmish.turnOf(orc, SPEED);

        assertThat(turn.dashForBonusAction()).isTrue();
        assertThat(turn.resources().movementFt()).isEqualTo(2 * SPEED);
        assertThat(turn.resources().bonus()).isFalse();
        assertThat(orc.tempHp()).isEqualTo(3);
        assertThat(rushes(orc)).isEqualTo(RUSHES - 1);
        assertThat(skirmish.events()).containsExactly(
                new CombatEvent.Dash("hero", "bonus-action"),
                CombatEvent.AbilityUse.harmless("hero", "Adrenaline Rush", CombatEvent.AbilityUse.NO_COST));
    }

    @Test
    void theRushesComeBackAfterAShortRest() {
        Combatant orc = orc();
        Skirmish skirmish = withAnOgre(orc);
        for (int rush = 0; rush < RUSHES; rush++) {
            assertThat(skirmish.turnOf(orc, SPEED).dashForBonusAction()).isTrue();
        }

        assertThat(skirmish.turnOf(orc, SPEED).dashForBonusAction()).isFalse();
        orc.shortRest();
        assertThat(rushes(orc)).isEqualTo(RUSHES);
    }

    /** A rogue's Dash costs nothing of its own, and the orc's rushes are used while there are any. */
    @Test
    void anotherDashForABonusActionIsARushWhileOneIsLeftAndAPlainDashAfter() {
        Combatant orc = orc(() -> new CunningActionFeature(true));
        Skirmish skirmish = withAnOgre(orc);
        orc.spendResource(ResourceIds.ADRENALINE_RUSH, RUSHES - 1);

        assertThat(skirmish.turnOf(orc, SPEED).dashForBonusAction()).isTrue();
        assertThat(orc.tempHp()).isEqualTo(3);
        orc.shortRest();
        orc.spendResource(ResourceIds.ADRENALINE_RUSH, RUSHES);
        assertThat(skirmish.turnOf(orc, SPEED).dashForBonusAction()).isTrue();
    }

    /** Speed 0 gains no movement by it; the rush is still worth its Temporary Hit Points, and a plain Dash is not made. */
    @Test
    void onlyARushIsMadeByACreatureThatGoesNowhere() {
        Combatant orc = orc();
        Skirmish skirmish = withAnOgre(orc);
        orc.addCondition(Condition.GRAPPLED);
        Combatant monk = new Combatant(hero().features(List.of(() -> new CunningActionFeature(true))).build());
        monk.addCondition(Condition.GRAPPLED);

        assertThat(skirmish.turnOf(orc, SPEED).dashForBonusAction()).isTrue();
        assertThat(orc.tempHp()).isEqualTo(3);
        assertThat(withAnOgre(monk).turnOf(monk, SPEED).dashForBonusAction()).isFalse();
    }

    @Test
    void anOrcInTheFormOfABeastHasNoRushAndHasItAgainAfterwards() {
        Combatant orc = orc();
        Skirmish skirmish = withAnOgre(orc);
        orc.enterForm(Skirmish.spec("lion", Side.PARTY, 30, at(5, 5)).build());

        assertThat(skirmish.turnOf(orc, SPEED).dashForBonusAction()).isFalse();
        assertThat(rushes(orc)).isEqualTo(RUSHES);
        orc.clearForm();
        assertThat(skirmish.turnOf(orc, SPEED).dashForBonusAction()).isTrue();
    }

    private static Combatant stepper(SpecialMove.Teleport step, FeatureFactory... features) {
        return new Combatant(hero()
                .specialMoves(List.of(step))
                .features(List.of(features))
                .resources(List.of(ResourceSpec.longRest(ResourceIds.MISTY_STEP, 1),
                        ResourceSpec.longRest(ResourceIds.GIANT_ANCESTRY, 2),
                        ResourceSpec.longRest(ResourceIds.RAGE, 1)))
                .build());
    }

    @Test
    void mistyStepIsLoggedAsACastWithoutACostOfItsOwnAndOnlyOnceADay() {
        Combatant elf = stepper(MISTY_STEP);
        Skirmish skirmish = withAnOgre(elf);

        assertThat(skirmish.turnOf(elf, SPEED).teleport(MISTY_STEP, at(11, 5))).isTrue();
        assertThat(elf.position()).isEqualTo(at(11, 5));
        assertThat(skirmish.events()).filteredOn(CombatEvent.SpellCast.class::isInstance)
                .containsExactly(new CombatEvent.SpellCast("hero", "Misty Step", 2, 0, 0, 0, 0));
        assertThat(skirmish.events()).filteredOn(CombatEvent.AbilityUse.class::isInstance).isEmpty();
        assertThat(skirmish.turnOf(elf, SPEED).availableMoves()).isEmpty();
    }

    @Test
    void cloudsJauntIsAnAbilityThatIsPaidFromTheGiantsGifts() {
        Combatant goliath = stepper(JAUNT);
        Skirmish skirmish = withAnOgre(goliath);
        TurnApi turn = skirmish.turnOf(goliath, SPEED);

        assertThat(turn.teleport(JAUNT, at(11, 5))).isTrue();
        assertThat(turn.resources().bonus()).isFalse();
        assertThat(goliath.resourceCount(ResourceIds.GIANT_ANCESTRY)).isEqualTo(1);
        assertThat(skirmish.events())
                .contains(CombatEvent.AbilityUse.harmless("hero", "Cloud's Jaunt", "bonus-action"));
    }

    @Test
    void aRageKeepsFromTheSpellAndNotFromTheGift() {
        Combatant elf = stepper(MISTY_STEP, () -> new RageFeature(2, false));
        Combatant goliath = stepper(JAUNT, () -> new RageFeature(2, false));
        Skirmish first = withAnOgre(elf);
        Skirmish second = withAnOgre(goliath);
        elf.features().forEach(f -> f.startAsBonusAction(elf));
        goliath.features().forEach(f -> f.startAsBonusAction(goliath));

        assertThat(first.turnOf(elf, SPEED).availableMoves()).isEmpty();
        assertThat(second.turnOf(goliath, SPEED).availableMoves()).containsExactly(JAUNT);
    }
}
