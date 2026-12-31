package org.omnomnom.dnd.sim.domain.combat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.omnomnom.dnd.sim.domain.combat.TestCombatants.plain;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.dice.Advantage;
import org.omnomnom.dnd.sim.domain.dice.Circumstances;

/** Port of {@code sim/src/combat/conditions.spec.ts}. */
class ConditionsTest {

    private static Combatant with(Condition c) {
        Combatant x = plain();
        x.addCondition(c);
        return x;
    }

    @Test
    void expandsImpliedConditions() {
        var eff = Conditions.effectiveConditions(with(Condition.UNCONSCIOUS));
        assertThat(eff).contains(Condition.UNCONSCIOUS, Condition.INCAPACITATED, Condition.PRONE);
    }

    @Test
    void paralyzedImpliesIncapacitated() {
        assertThat(Conditions.effectiveConditions(with(Condition.PARALYZED))).contains(Condition.INCAPACITATED);
    }

    @Test
    void incapacitatingConditionsStopActionsAndReactions() {
        Combatant c = plain();
        assertThat(Conditions.canAct(c)).isTrue();
        c.addCondition(Condition.STUNNED);
        assertThat(Conditions.isIncapacitated(c)).isTrue();
        assertThat(Conditions.canAct(c)).isFalse();
        assertThat(Conditions.canReact(c)).isFalse();
    }

    /**
     * {@link Conditions#isIncapacitated} asks for each condition that implies Incapacitated in turn, to build no set.
     * Its answer is that of the set of effective conditions, for every condition a creature can have and for the
     * Unconscious condition a creature at 0 Hit Points has without being given it.
     */
    @Test
    void incapacitatedIsWhatTheEffectiveConditionsSayForEveryCondition() {
        List<Combatant> creatures = new ArrayList<>();
        creatures.add(plain());
        for (Condition condition : Condition.values()) {
            creatures.add(with(condition));
        }
        Combatant dying = plain();
        dying.takeDamage(30);
        creatures.add(dying);
        Combatant stable = plain();
        stable.takeDamage(30);
        stable.stabilize();
        creatures.add(stable);
        Combatant exhausted = plain();
        exhausted.gainExhaustion(2);
        creatures.add(exhausted);

        assertThat(creatures).hasSize(Condition.values().length + 4).allSatisfy(c -> assertThat(Conditions.isIncapacitated(c))
                .as("%s", c.conditionList())
                .isEqualTo(Conditions.effectiveConditions(c).contains(Condition.INCAPACITATED)));
        assertThat(creatures).filteredOn(Conditions::isIncapacitated)
                .extracting(c -> c.conditionList().get(0))
                .containsExactly(
                        Condition.INCAPACITATED, Condition.PARALYZED, Condition.PETRIFIED, Condition.STUNNED, Condition.UNCONSCIOUS,
                        Condition.UNCONSCIOUS, Condition.UNCONSCIOUS);
    }

    @Test
    void aDyingCreatureCannotAct() {
        Combatant c = plain();
        c.takeDamage(30);
        assertThat(Conditions.canAct(c)).isFalse();
    }

    @Test
    void attackAdvantageIsNormalBetweenTwoHealthyCreatures() {
        assertThat(Conditions.attackAdvantage(plain(), plain(), true, id -> true).net()).isEqualTo(Advantage.NORMAL);
    }

    @Test
    void proneDefenderAdvantageInMeleeDisadvantageAtRange() {
        Combatant def = with(Condition.PRONE);
        assertThat(Conditions.attackAdvantage(plain(), def, true, id -> true).net()).isEqualTo(Advantage.ADVANTAGE);
        assertThat(Conditions.attackAdvantage(plain(), def, false, id -> true).net()).isEqualTo(Advantage.DISADVANTAGE);
    }

    @Test
    void restrainedDefenderGrantsAdvantage() {
        assertThat(Conditions.attackAdvantage(plain(), with(Condition.RESTRAINED), true, id -> true).net()).isEqualTo(Advantage.ADVANTAGE);
    }

    @Test
    void blindedAttackerHasDisadvantage() {
        assertThat(Conditions.attackAdvantage(with(Condition.BLINDED), plain(), true, id -> true).net()).isEqualTo(Advantage.DISADVANTAGE);
    }

    @Test
    void bothSidesAreHandedBackAndOnlyTheCallerNetsThem() {
        // Prone defender in melee (advantage) + poisoned attacker (disadvantage): both are there, and a plain roll.
        assertThat(Conditions.attackAdvantage(with(Condition.POISONED), with(Condition.PRONE), true, id -> true))
                .isEqualTo(new Circumstances(true, true));
        assertThat(Conditions.attackAdvantage(with(Condition.POISONED), with(Condition.PRONE), true, id -> true).net())
                .isEqualTo(Advantage.NORMAL);
    }

    @Test
    void invisibleAttackerHasAdvantageAndInvisibleDefenderImposesDisadvantage() {
        assertThat(Conditions.attackAdvantage(with(Condition.INVISIBLE), plain(), true, id -> true).net()).isEqualTo(Advantage.ADVANTAGE);
        assertThat(Conditions.attackAdvantage(plain(), with(Condition.INVISIBLE), true, id -> true).net()).isEqualTo(Advantage.DISADVANTAGE);
    }

    @Test
    void paralyzedWithinFiveFeetIsAnAutoCrit() {
        Combatant def = with(Condition.PARALYZED);
        assertThat(Conditions.isAutoCritTarget(def, true)).isTrue();
        assertThat(Conditions.isAutoCritTarget(def, false)).isFalse();
    }

    @Test
    void unconsciousWithinFiveFeetIsAnAutoCrit() {
        Combatant def = plain();
        def.takeDamage(30);
        assertThat(Conditions.isAutoCritTarget(def, true)).isTrue();
    }

    @Test
    void stunnedAndPetrifiedAreNotAutoCrits() {
        assertThat(Conditions.isAutoCritTarget(with(Condition.STUNNED), true)).isFalse();
        assertThat(Conditions.isAutoCritTarget(with(Condition.PETRIFIED), true)).isFalse();
    }

    @Test
    void inertConditionsAutoFailStrAndDexSavesOnly() {
        Combatant c = with(Condition.PARALYZED);
        assertThat(Conditions.autoFailsSave(c, Ability.STR)).isTrue();
        assertThat(Conditions.autoFailsSave(c, Ability.DEX)).isTrue();
        assertThat(Conditions.autoFailsSave(c, Ability.CON)).isFalse();
        assertThat(Conditions.autoFailsSave(c, Ability.WIS)).isFalse();
    }

    @Test
    void restrainedGivesDisadvantageOnDexSavesOnly() {
        Combatant c = with(Condition.RESTRAINED);
        assertThat(Conditions.saveAdvantage(c, Ability.DEX).net()).isEqualTo(Advantage.DISADVANTAGE);
        assertThat(Conditions.saveAdvantage(c, Ability.CON).net()).isEqualTo(Advantage.NORMAL);
    }

    @Test
    void exhaustionPenalizesD20TestsAndSpeed() {
        Combatant c = plain();
        c.gainExhaustion(3);
        assertThat(Conditions.exhaustionD20Penalty(c)).isEqualTo(-6);
        assertThat(Conditions.effectiveSpeedFt(c)).isEqualTo(30 - 15);
        assertThat(c.hasCondition(Condition.EXHAUSTION)).isTrue();
        assertThat(c.conditionList()).contains(Condition.EXHAUSTION);
    }

    @Test
    void diesAtExhaustionLevelSix() {
        Combatant c = plain();
        c.gainExhaustion(6);
        assertThat(c.dead()).isTrue();
    }

    @Test
    void speedIsZeroWhileMovementIsLocked() {
        List<Condition> locking = List.of(
                Condition.GRAPPLED, Condition.RESTRAINED, Condition.PARALYZED, Condition.PETRIFIED, Condition.UNCONSCIOUS);
        for (Condition cond : Condition.values()) {
            assertThat(Conditions.effectiveSpeedFt(with(cond))).as(cond.name()).isEqualTo(locking.contains(cond) ? 0 : 30);
        }
    }

    /** Unlike the others that make a creature Incapacitated: the seed's Stunned says nothing of the Speed. */
    @Test
    void stunnedDoesNotZeroSpeed() {
        assertThat(Conditions.effectiveSpeedFt(with(Condition.STUNNED))).isEqualTo(30);
    }

    @Test
    void proneDoesNotZeroSpeed() {
        assertThat(Conditions.effectiveSpeedFt(with(Condition.PRONE))).isEqualTo(30);
    }
}
