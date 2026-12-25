package org.omnomnom.dnd.sim.domain.combat;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Set;
import org.junit.jupiter.api.Test;
import org.omnomnom.dnd.sim.domain.combat.spell.BuffSpec;
import org.omnomnom.dnd.sim.domain.core.Condition;

/** Unit tests for {@link StatusEffects}, the condition / buff state extracted from {@link Combatant}. */
class StatusEffectsTest {

    private static EffectSpec effect(String source, String name, Condition... conditions) {
        return EffectSpec.of(source, name, Ending.OPEN, conditions);
    }

    private static BuffSpec buff(String id, String source, int rounds) {
        return new BuffSpec(id, source, rounds, null, null, 0, false, null, false);
    }

    @Test
    void aCreatureHasTheConditionsItsEffectsGrant() {
        StatusEffects e = new StatusEffects(Set.of());
        assertThat(e.apply(effect("worm", "Bite", Condition.RESTRAINED, Condition.GRAPPLED), 0))
                .containsExactly(Condition.GRAPPLED, Condition.RESTRAINED);
        assertThat(e.has(Condition.GRAPPLED)).isTrue();
        assertThat(e.baseConditions()).containsExactly(Condition.GRAPPLED, Condition.RESTRAINED);
        assertThat(e.sourcesOf(Condition.GRAPPLED)).containsExactly("worm");
        assertThat(e.sourcesOf(Condition.PRONE)).isEmpty();
    }

    @Test
    void aConditionStaysUntilTheLastEffectThatGrantsItIsGone() {
        StatusEffects e = new StatusEffects(Set.of());
        assertThat(e.apply(effect("wolf 1", "Bite", Condition.PRONE), 0)).containsExactly(Condition.PRONE);
        assertThat(e.apply(effect("wolf 2", "Bite", Condition.PRONE), 0)).isEmpty(); // it has it already

        assertThat(e.end(e.active().get(0))).isEmpty();
        assertThat(e.has(Condition.PRONE)).isTrue();
        assertThat(e.end(e.active().get(0))).containsExactly(Condition.PRONE);
        assertThat(e.has(Condition.PRONE)).isFalse();
    }

    @Test
    void theSameEffectComeAgainReplacesTheFirst() {
        StatusEffects e = new StatusEffects(Set.of());
        e.apply(EffectSpec.of("wyvern", "Sting", new Ending.Rounds(1), Condition.POISONED), 3);
        e.apply(EffectSpec.of("wyvern", "Sting", new Ending.Rounds(2), Condition.POISONED), 5);
        assertThat(e.active()).hasSize(1);
        assertThat(e.active().get(0).since()).isEqualTo(5);
        assertThat(e.active().get(0).runsOut()).isFalse(); // two rounds, not one
        assertThat(e.active().get(0).runsOut()).isTrue();
    }

    @Test
    void whatOneHitDoesInTwoSentencesIsTwoEffects() {
        StatusEffects e = new StatusEffects(Set.of());
        e.apply(effect("claws", "Swarm", Condition.PRONE), 0);
        e.apply(EffectSpec.of("claws", "Swarm", Ending.startOfTurnOf("claws"), Condition.POISONED), 0);
        assertThat(e.baseConditions()).containsExactly(Condition.POISONED, Condition.PRONE);
    }

    @Test
    void reapplyingABuffReplacesInPlace() {
        StatusEffects e = new StatusEffects(Set.of());
        e.applyBuff(buff("bless", "c1", 1));
        e.applyBuff(buff("haste", "c2", 3));
        e.applyBuff(buff("bless", "c1", 3));
        assertThat(e.buffSources()).containsExactly("c1", "c2");
        // "bless" kept its original slot: it ends after "haste", not first.
        assertThat(e.tickBuffs()).isEmpty();
        assertThat(e.tickBuffs()).isEmpty();
        assertThat(e.tickBuffs()).extracting(BuffSpec::id).containsExactly("bless", "haste");
    }

    @Test
    void tickBuffsReturnsEndedIdsInOrder() {
        StatusEffects e = new StatusEffects(Set.of());
        e.applyBuff(buff("a", "c1", 1));
        e.applyBuff(buff("b", "c2", 2));
        e.applyBuff(buff("c", "c3", 1));
        assertThat(e.tickBuffs()).extracting(BuffSpec::id).containsExactly("a", "c");
        assertThat(e.hasBuff("b")).isTrue();
        assertThat(e.tickBuffs()).extracting(BuffSpec::id).containsExactly("b");
    }

    @Test
    void endConcentrationBuffsRemovesOnlyTheOwners() {
        StatusEffects e = new StatusEffects(Set.of());
        e.applyBuff(new BuffSpec("a", "c1", 5, null, null, 0, false, "caster1", false));
        e.applyBuff(new BuffSpec("b", "c2", 5, null, null, 0, false, "caster2", false));
        e.applyBuff(new BuffSpec("c", "c3", 5, null, null, 0, false, "caster1", false));
        assertThat(e.endConcentrationBuffs("caster1")).extracting(BuffSpec::id).containsExactly("a", "c");
        assertThat(e.hasBuff("a")).isFalse();
        assertThat(e.hasBuff("c")).isFalse();
        assertThat(e.hasBuff("b")).isTrue();
        assertThat(e.buffSources()).containsExactly("c2");
    }
}
