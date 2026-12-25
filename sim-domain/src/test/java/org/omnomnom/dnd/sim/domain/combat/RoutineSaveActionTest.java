package org.omnomnom.dnd.sim.domain.combat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.omnomnom.dnd.sim.domain.combat.Skirmish.at;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.omnomnom.dnd.sim.domain.combat.SaveAction.Cost;
import org.omnomnom.dnd.sim.domain.combat.SaveAction.Usage;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Area;
import org.omnomnom.dnd.sim.domain.grid.Grid;

/** A save action as one part of an attack routine: "The behir makes one Bite attack and uses Constrict." */
class RoutineSaveActionTest {

    private static final int SPEED = 30;
    private static final int BITE_DAMAGE = 10;
    private static final int SAVE_DAMAGE = 20;
    private static final AttackProfile BITE = Skirmish.melee("Bite", 10, BITE_DAMAGE);

    private static final SaveAction CONSTRICT = action("Constrict", new Usage.AtWill());
    private static final SaveAction BREATH = action("Breath", new Usage.Recharge(5));
    /** Its own, but in no routine. */
    private static final SaveAction ROAR = action("Roar", new Usage.AtWill());

    private final Combatant hero = new Combatant(
            Skirmish.spec("hero", Side.PARTY, 500, at(6, 5)).saveBonuses(Map.of(Ability.STR, -50)).build());
    /** One Bite, then Constrict or Breath, then one Bite. */
    private final Combatant behir = new Combatant(behir().build());
    private final Skirmish skirmish = Skirmish.on(Grid.open(24, 12), behir, hero);
    private final TurnApi turn = skirmish.turnOf(behir, SPEED);

    private static SaveAction action(String name, Usage usage) {
        return new SaveAction(name, Cost.ACTION, new Area.Single(5), Ability.STR, 15, Dice.of(0, 1, SAVE_DAMAGE), DamageType.BLUDGEONING,
                List.of(), false, false, usage, List.of(), null, null);
    }

    private static CombatantSpec.Builder behir() {
        AttackRoutine routine = new AttackRoutine(List.of(
                new AttackRoutine.Slot(List.of(BITE)),
                new AttackRoutine.Slot(List.of(), List.of(CONSTRICT, BREATH)),
                new AttackRoutine.Slot(List.of(BITE))));
        return Skirmish.spec("behir", Side.ENEMY, 100, at(5, 5)).attacks(List.of(BITE)).extraAttacks(2)
                .routines(List.of(routine)).saveActions(List.of(CONSTRICT, BREATH, ROAR));
    }

    private boolean bites() {
        return turn.attack(hero, BITE).isPresent();
    }

    private boolean uses(SaveAction action) {
        return turn.useInRoutine(action, hero.position()).isPresent();
    }

    @Test
    void theRoutineGoesOnAfterIt() {
        assertThat(bites()).isTrue();
        assertThat(turn.useInRoutine(CONSTRICT, hero.position())).hasValue(SAVE_DAMAGE);
        assertThat(turn.resources().attacksRemaining()).isEqualTo(1);
        assertThat(bites()).isTrue();
        assertThat(bites()).as("three parts and no more").isFalse();
        assertThat(uses(CONSTRICT)).isFalse();
        assertThat(skirmish.of(CombatEvent.Attack.class)).hasSize(2);
        assertThat(skirmish.of(CombatEvent.AbilityUse.class))
                .containsExactly(new CombatEvent.AbilityUse("behir", "Constrict", "action", 1, SAVE_DAMAGE, SAVE_DAMAGE));
    }

    /** First in the routine it is the Attack action itself: it leaves the other two parts, and no action. */
    @Test
    void asTheFirstPartItIsTheAttackAction() {
        assertThat(uses(BREATH)).isTrue();
        assertThat(turn.resources().action()).isFalse();
        assertThat(turn.resources().attacksRemaining()).isEqualTo(2);
        assertThat(turn.useSaveAction(CONSTRICT, hero.position())).as("alone it would cost an action of its own").isEmpty();
        assertThat(bites()).isTrue();
        assertThat(bites()).isTrue();
        assertThat(bites()).isFalse();
    }

    /** Alone the same action is not the Attack action: nothing follows it. */
    @Test
    void usedAloneItEndsTheAction() {
        assertThat(turn.useSaveAction(CONSTRICT, hero.position())).isPresent();
        assertThat(bites()).isFalse();
        assertThat(uses(CONSTRICT)).isFalse();
        assertThat(uses(BREATH)).isFalse();
    }

    @Test
    void anActionThatIsInNoRoutineIsRefused() {
        assertThat(uses(ROAR)).isFalse();
        assertThat(turn.resources().action()).isTrue();
        assertThat(hero.hp()).isEqualTo(500);
        assertThat(skirmish.events()).isEmpty();
        assertThat(turn.useSaveAction(ROAR, hero.position())).isPresent();
    }

    /** Its limit is the action's own: a breath used in the routine is spent for the routine and alone, and costs no attack when refused. */
    @Test
    void itSpendsItsOwnLimit() {
        assertThat(uses(BREATH)).isTrue();
        assertThat(turn.availableSaveActions()).containsExactly(CONSTRICT, ROAR);
        assertThat(uses(BREATH)).isFalse();
        assertThat(turn.resources().attacksRemaining()).isEqualTo(2);
        TurnApi next = skirmish.turnOf(behir, SPEED);
        assertThat(next.useSaveAction(BREATH, hero.position())).isEmpty();
        assertThat(next.useInRoutine(BREATH, hero.position())).isEmpty();
        assertThat(next.resources().action()).isTrue();
    }

    @Test
    void itIsRefusedWhenItCatchesNobodyOrTheCreatureCannotAct() {
        assertThat(turn.useInRoutine(CONSTRICT, at(5, 6))).isEmpty();
        assertThat(turn.resources().action()).isTrue();
        behir.addCondition(Condition.STUNNED);
        assertThat(uses(CONSTRICT)).isFalse();
        assertThat(skirmish.events()).isEmpty();
    }

    /** What Haste gives is "one attack only". */
    @Test
    void anExtraActionForOneAttackDoesNotPayForIt() {
        TurnApi hasted = TurnActions.begin(behir, new TurnResources(SPEED, 1), skirmish.resolvers());
        for (int part = 0; part < 3; part++) {
            assertThat(hasted.attack(hero, BITE)).isPresent();
        }
        assertThat(hasted.useInRoutine(CONSTRICT, hero.position())).isEmpty();
        assertThat(hasted.resources().extraAttackActions()).isEqualTo(1);
        assertThat(hasted.attack(hero, BITE)).isPresent();
    }

    /** Nor does a strike that a feature gives beside the action, though it pays for a bite. */
    @Test
    void aStrikeBesideTheActionDoesNotPayForItEither() {
        TurnResources left = new TurnResources(SPEED, 0);
        left.action = false;
        left.bonusStrikes = 1;
        TurnApi striking = TurnActions.begin(behir, left, skirmish.resolvers());
        assertThat(striking.useInRoutine(CONSTRICT, hero.position())).isEmpty();
        assertThat(striking.attack(hero, BITE)).isPresent();
        assertThat(striking.attack(hero, BITE)).isEmpty();
    }

    /** It dropped whoever held it: from then on it may walk, as after an attack. */
    @Test
    void aCreatureItFreesByItMayWalkOn() {
        hero.setHp(1);
        skirmish.effects().apply(behir, EffectSpec.of("hero", "Grab", Ending.OPEN, Condition.GRAPPLED)
                .limiting(Limits.NONE.withHold(new Limits.Hold(13, false, 5, 1, null))));
        TurnApi held = TurnActions.begin(behir, new TurnResources(0, 0), skirmish.resolvers());
        assertThat(held.useInRoutine(CONSTRICT, hero.position())).isPresent();
        assertThat(hero.isConscious()).isFalse();
        assertThat(held.resources().movementFt()).isEqualTo(SPEED);
    }

    @Test
    void aRoutineUsesOnlyTheCreaturesOwnActionsThatCostAnAction() {
        List<SaveAction> without = List.of(BREATH, ROAR);
        CombatantSpec.Builder strange = behir().saveActions(without);
        assertThatThrownBy(strange::build).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("own save actions");
        SaveAction bonus = CONSTRICT.at(Cost.BONUS_ACTION);
        CombatantSpec.Builder quick = behir().saveActions(List.of(bonus))
                .routines(List.of(new AttackRoutine(List.of(new AttackRoutine.Slot(List.of(BITE), List.of(bonus))))));
        assertThatThrownBy(quick::build).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("cost an action");
    }

    @Test
    void aPartOfARoutineIsAnAttackOrASaveAction() {
        List<AttackProfile> none = List.of();
        assertThatThrownBy(() -> new AttackRoutine.Slot(none)).isInstanceOf(IllegalArgumentException.class);
        AttackRoutine routine = new AttackRoutine(List.of(new AttackRoutine.Slot(List.of(BITE), List.of(BREATH))));
        assertThat(routine.mayUse(BREATH)).isTrue();
        assertThat(routine.mayUse(ROAR)).isFalse();
    }

    /** "The kraken uses Lightning Strike": the same action at another cost, and all else of it as it was. */
    @Test
    void theSameActionAtAnotherCost() {
        SaveAction legendary = BREATH.at(Cost.LEGENDARY);
        assertThat(legendary.cost()).isEqualTo(Cost.LEGENDARY);
        assertThat(legendary).isNotEqualTo(BREATH);
        assertThat(legendary.at(Cost.ACTION)).isEqualTo(BREATH);
    }
}
