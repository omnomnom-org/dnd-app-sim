package org.omnomnom.dnd.sim.domain.combat;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Set;
import org.junit.jupiter.api.Test;
import org.omnomnom.dnd.sim.domain.core.Condition;

/** Condition immunities at the level of the status-effect store. */
class StatusEffectsImmunityTest {

    @Test
    void conditionsTheCreatureIsImmuneToAreIgnored() {
        StatusEffects effects = new StatusEffects(Set.of(Condition.FRIGHTENED, Condition.PARALYZED));
        assertThat(effects.isImmuneTo(Condition.FRIGHTENED)).isTrue();
        assertThat(effects.isImmuneTo(Condition.PRONE)).isFalse();

        effects.add(Condition.FRIGHTENED);
        effects.applyTimedCondition(new TimedConditionSpec(Condition.PARALYZED, "src", 2, null, null));
        assertThat(effects.has(Condition.FRIGHTENED)).isFalse();
        assertThat(effects.has(Condition.PARALYZED)).isFalse();

        effects.add(Condition.PRONE);
        effects.applyTimedCondition(new TimedConditionSpec(Condition.RESTRAINED, "src", 2, null, null));
        assertThat(effects.has(Condition.PRONE)).isTrue();
        assertThat(effects.has(Condition.RESTRAINED)).isTrue();
    }

    @Test
    void aCreatureWithNoImmunitiesTakesEveryCondition() {
        StatusEffects effects = new StatusEffects(Set.of());
        for (Condition c : Condition.values()) {
            assertThat(effects.isImmuneTo(c)).isFalse();
        }
    }
}
