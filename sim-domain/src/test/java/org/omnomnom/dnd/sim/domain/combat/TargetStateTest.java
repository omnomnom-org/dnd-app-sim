package org.omnomnom.dnd.sim.domain.combat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.omnomnom.dnd.sim.domain.combat.Skirmish.at;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.omnomnom.dnd.sim.domain.combat.SaveAction.Cost;
import org.omnomnom.dnd.sim.domain.combat.SaveAction.TargetState;
import org.omnomnom.dnd.sim.domain.combat.SaveAction.Usage;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Area;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.grid.Grid;

/** Save actions that ask something of their targets: "one creature ... that has the Prone condition", "each creature Grappled by the otyugh". */
class TargetStateTest {

    private static final int SPEED = 30;
    private static final int DAMAGE = 20;
    private static final int HERO_HP = 100;
    private static final String OTYUGH = "otyugh";
    private static final String TENTACLE = "Tentacle";

    private static final SaveAction TRAMPLE = action("Trample", Cost.BONUS_ACTION, new Area.Single(5), TargetState.PRONE);
    private static final SaveAction SLAM = action("Tentacle Slam", Cost.ACTION, new Area.Emanation(10), TargetState.HELD_BY_SELF);

    private final Combatant otyugh = new Combatant(Skirmish.spec(OTYUGH, Side.ENEMY, 100, at(5, 5)).saveActions(List.of(TRAMPLE, SLAM)).build());
    private final Combatant ally = Skirmish.foe("ally", at(5, 9));
    private final Combatant near = hero("near", at(6, 5));
    private final Combatant far = hero("far", at(5, 7));
    private final Skirmish skirmish = Skirmish.on(Grid.open(24, 12), otyugh, ally, near, far);

    /** 20 Bludgeoning damage to whoever fails, which is every hero here. */
    private static SaveAction action(String name, Cost cost, Area area, TargetState needs) {
        return new SaveAction(name, cost, area, Ability.CON, 15, Dice.of(0, 1, DAMAGE), DamageType.BLUDGEONING, List.of(), true, false,
                new Usage.AtWill(), List.of(), needs, null);
    }

    private static Combatant hero(String id, Cell at) {
        return new Combatant(Skirmish.spec(id, Side.PARTY, HERO_HP, at).saveBonuses(Map.of(Ability.CON, -50)).build());
    }

    private void hold(Combatant target, Combatant holder) {
        skirmish.effects().apply(target, EffectSpec.of(holder.id(), TENTACLE, Ending.OPEN, Condition.GRAPPLED)
                .limiting(Limits.NONE.withHold(new Limits.Hold(13, false, 10, 1, null))));
    }

    @Test
    void anActionForAProneTargetPassesOverWhoeverStands() {
        TurnApi turn = skirmish.turnOf(otyugh, SPEED);
        assertThat(turn.saveActionVictims(TRAMPLE, near.position())).isEmpty();
        assertThat(turn.useSaveAction(TRAMPLE, near.position())).isEmpty();
        assertThat(turn.resources().bonus()).as("nothing was spent on nobody").isTrue();
        assertThat(skirmish.events()).isEmpty();

        near.addCondition(Condition.PRONE);
        assertThat(turn.saveActionVictims(TRAMPLE, near.position())).containsExactly(near);
        assertThat(turn.useSaveAction(TRAMPLE, near.position())).hasValue(DAMAGE);
        assertThat(turn.resources().bonus()).isFalse();
        assertThat(near.hp()).isEqualTo(HERO_HP - DAMAGE);
    }

    /** What else it does to a creature is no hold: whom it has only poisoned it does not slam. */
    @Test
    void anotherEffectOfACreatureIsNoHold() {
        skirmish.effects().apply(near, EffectSpec.of(otyugh.id(), TENTACLE, Ending.OPEN, Condition.POISONED).limiting(Limits.NONE.withoutHealing()));
        assertThat(near.isHeldBy(otyugh)).isFalse();
        assertThat(skirmish.turnOf(otyugh, SPEED).saveActionVictims(SLAM, near.position())).isEmpty();
        hold(near, otyugh);
        assertThat(near.isHeldBy(otyugh)).isTrue();
    }

    /** Of two creatures in the area, one held by it and one by somebody else, it slams the first; then both, once it holds both. */
    @Test
    void anActionForWhomItHoldsPassesOverWhomAnotherHolds() {
        hold(near, otyugh);
        hold(far, ally);
        assertThat(far.isHeldBy(ally)).isTrue();
        assertThat(skirmish.turnOf(otyugh, SPEED).saveActionVictims(SLAM, near.position())).containsExactly(near);
        assertThat(skirmish.turnOf(otyugh, SPEED).useSaveAction(SLAM, near.position())).hasValue(DAMAGE);

        hold(far, otyugh);
        assertThat(skirmish.turnOf(otyugh, SPEED).useSaveAction(SLAM, near.position())).hasValue(2 * DAMAGE);

        assertThat(near.hp()).isEqualTo(HERO_HP - 2 * DAMAGE);
        assertThat(far.hp()).isEqualTo(HERO_HP - DAMAGE);
        assertThat(skirmish.of(CombatEvent.AbilityUse.class)).extracting(CombatEvent.AbilityUse::targets).containsExactly(1, 2);
    }

    /** Whoever lies in the area at 0 Hit Points is hurt too, but only in the state the action asks for: a hold ends with a fall. */
    @Test
    void theFallenAreHurtOnlyInTheStateItAsksFor() {
        hold(near, otyugh);
        far.setHp(0);
        far.stabilize();
        skirmish.turnOf(otyugh, SPEED).useSaveAction(SLAM, near.position());
        assertThat(far.deathFailures()).isZero();
        assertThat(far.stable()).isTrue();
    }

    /** "Each creature that isn't currently affected by this breath": by this creature's use of it, for as long as the effect lasts. */
    @Test
    void aBreathPassesOverWhoIsUnderItAndTakesThemAgainOnceTheyAreFree() {
        SaveAction breath = action("Weakening Breath", Cost.ACTION, new Area.Emanation(10), TargetState.NOT_UNDER_IT);
        assertThat(skirmish.turnOf(otyugh, SPEED).saveActionVictims(breath, near.position())).containsExactly(near, far);
        weaken(near, otyugh, breath.name());
        weaken(far, ally, breath.name());
        weaken(far, otyugh, TENTACLE);
        assertThat(skirmish.turnOf(otyugh, SPEED).saveActionVictims(breath, near.position())).containsExactly(far);
        skirmish.effects().end(near, e -> true, CombatEvent.ConditionChange.SAVED);
        assertThat(breath.mayTarget(otyugh, near)).isTrue();
    }

    private void weaken(Combatant target, Combatant source, String name) {
        skirmish.effects().apply(target, EffectSpec.of(source.id(), name, Ending.OPEN)
                .limiting(Limits.NONE.withPenalties(new Limits.Penalties(0, null, false, true, Dice.of(1, 6)))));
    }

    @Test
    void anActionThatAsksForNothingTakesEverybody() {
        SaveAction roar = action("Roar", Cost.ACTION, new Area.Emanation(10), null);
        assertThat(roar.mayTarget(otyugh, near)).isTrue();
        assertThat(TRAMPLE.mayTarget(otyugh, near)).isFalse();
        assertThat(SLAM.mayTarget(otyugh, near)).isFalse();
    }
}
