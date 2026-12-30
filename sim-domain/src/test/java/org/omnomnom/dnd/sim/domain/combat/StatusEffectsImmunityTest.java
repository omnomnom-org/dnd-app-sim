package org.omnomnom.dnd.sim.domain.combat;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.dice.Dice;

/** Condition immunities at the level of the status-effect store. */
class StatusEffectsImmunityTest {

    private static EffectSpec own(Condition c) {
        return EffectSpec.of("self", c.code(), Ending.OPEN, c);
    }

    @Test
    void conditionsTheCreatureIsImmuneToAreIgnored() {
        StatusEffects effects = new StatusEffects(Set.of(Condition.FRIGHTENED, Condition.PARALYZED));
        assertThat(effects.isImmuneTo(Condition.FRIGHTENED)).isTrue();
        assertThat(effects.isImmuneTo(Condition.PRONE)).isFalse();

        effects.apply(own(Condition.FRIGHTENED), 0);
        effects.apply(EffectSpec.of("src", "Hold Person", new Ending.Rounds(2), Condition.PARALYZED), 0);
        assertThat(effects.has(Condition.FRIGHTENED)).isFalse();
        assertThat(effects.has(Condition.PARALYZED)).isFalse();

        effects.apply(own(Condition.PRONE), 0);
        effects.apply(EffectSpec.of("src", "Effect", new Ending.Rounds(2), Condition.RESTRAINED), 0);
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

    @Test
    void anImmuneCreatureTakesTheRestOfAnEffect() {
        StatusEffects effects = new StatusEffects(Set.of(Condition.POISONED));

        assertThat(effects.apply(EffectSpec.of("src", "Bite", Ending.OPEN, Condition.POISONED, Condition.BLINDED), 0))
                .containsExactly(Condition.BLINDED);
        assertThat(effects.has(Condition.POISONED)).isFalse();
    }

    /** "While Poisoned, the target can't regain Hit Points": what else an effect does, it does to those that have its condition. */
    @Test
    void whatAConditionBringsWithItIsNothingToACreatureThatCannotHaveIt() {
        StatusEffects effects = new StatusEffects(Set.of(Condition.POISONED));
        effects.apply(EffectSpec.of("src", "Slime", Ending.OPEN, Condition.POISONED)
                .limiting(Limits.NONE.withSpeed(Limits.Speed.ZERO).withoutHealing()), 0);
        assertThat(effects.active()).isEmpty();
        assertThat(effects.slowed(30)).isEqualTo(30);

        effects.apply(EffectSpec.of("src", "Slime", Ending.OPEN, Condition.POISONED, Condition.BLINDED)
                .limiting(Limits.NONE.withSpeed(Limits.Speed.ZERO)), 0);
        assertThat(effects.slowed(30)).as("a condition of it is left").isZero();
        effects.apply(EffectSpec.of("src", "Web", Ending.OPEN).limiting(Limits.NONE.withoutHealing()), 0);
        assertThat(effects.keepsFromHealing()).as("it goes with no condition").isTrue();
    }

    /** "While Poisoned, the target has the Paralyzed condition": who cannot be Poisoned is not Paralyzed; the other way round it is Poisoned. */
    @Test
    void aConditionThatHangsOnAnotherDoesNotComeWithoutIt() {
        EffectSpec tentacles = EffectSpec.of("chuul", "Tentacles", Ending.OPEN, Condition.POISONED, Condition.PARALYZED)
                .limiting(Limits.NONE.hangingOn(Condition.POISONED));
        StatusEffects proofAgainstPoison = new StatusEffects(Set.of(Condition.POISONED));
        assertThat(proofAgainstPoison.apply(tentacles, 0)).isEmpty();
        assertThat(proofAgainstPoison.active()).isEmpty();
        StatusEffects neverParalyzed = new StatusEffects(Set.of(Condition.PARALYZED));
        assertThat(neverParalyzed.apply(tentacles, 0)).containsExactly(Condition.POISONED);
        assertThat(Limits.NONE.hangingOn(Condition.POISONED).doSomething()).as("by itself it is no limit").isFalse();
    }

    /** A wound is there whether or not it is felt: while its condition is kept off, no second one of its kind comes upon the creature. */
    @Test
    void aWoundThatHangsOnAConditionKeptOffIsStillThere() {
        AtomicBoolean shielded = new AtomicBoolean();
        StatusEffects effects = new StatusEffects(Set.of(), c -> shielded.get() && c == Condition.FRIGHTENED);
        Limits wounding = Limits.NONE.withOngoing(new Limits.Ongoing(Dice.of(0, 1, 7), null, "infernal wound"));
        effects.apply(EffectSpec.of("devil", "Glaive", Ending.OPEN, Condition.FRIGHTENED)
                .limiting(wounding.hangingOn(Condition.FRIGHTENED)), 0);
        shielded.set(true);
        EffectSpec second = EffectSpec.of("other devil", "Tail", Ending.OPEN).limiting(wounding);

        assertThat(effects.takes(second)).isFalse();
        effects.apply(second, 1);
        assertThat(effects.active()).extracting(a -> a.spec().source()).containsExactly("devil");
    }

    @Test
    void anEffectOfWhichNothingIsLeftIsNotApplied() {
        StatusEffects effects = new StatusEffects(Set.of(Condition.POISONED));
        effects.apply(EffectSpec.of("src", "Bite", Ending.OPEN, Condition.POISONED), 0);
        effects.apply(EffectSpec.of("src", "Dust", Ending.OPEN, Condition.POISONED).limiting(Limits.NONE.endingOnDamage()), 0);
        assertThat(effects.active()).isEmpty();
    }

    @Test
    void aCreatureThatCannotBeGrappledIsNotHeldNorRestrainedByTheGrapple() {
        StatusEffects effects = new StatusEffects(Set.of(Condition.GRAPPLED));
        effects.apply(EffectSpec.of("worm", "Bite", Ending.OPEN, Condition.GRAPPLED, Condition.RESTRAINED)
                .limiting(Limits.NONE.withHold(new Limits.Hold(19, false, 10, 1, null))), 0);
        assertThat(effects.active()).isEmpty();
        assertThat(effects.has(Condition.RESTRAINED)).isFalse();
    }
}
