package org.omnomnom.dnd.sim.domain.combat;

import java.util.stream.Stream;
import org.omnomnom.dnd.sim.domain.combat.spell.Spell;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.dice.Circumstances;

/**
 * What a feature of the attacker does on a hit: the target saves, and on a failure has the condition, on a success what is left
 * of the effect (Stunning Strike). A target immune to the condition makes no save. What casts a spell with the hit (Ensnaring
 * Strike) leaves what {@link HitEffect#onFailure} says, on a failure only, and its caster concentrates on it. An effect that is
 * {@link HitEffect#sure} is there without a save.
 */
record FeatureHits(FightContext ctx, Riders riders, Rolls rolls, Concentration concentration) {

    void onHit(Combatant attacker, Combatant target, Feature feature, HitEffect effect) {
        Condition condition = effect.condition();
        if (condition != null && target.isImmuneTo(condition)) {
            return;
        }
        if (effect.sure() != null) {
            surely(attacker, target, effect, feature.id());
            return;
        }
        String label = attacker.id() + ":" + feature.id() + ":" + target.id() + Rolls.SAVE_SUFFIX;
        if (effect.onFailure() != null) {
            castOnAHit(attacker, target, effect, label, feature.id());
            return;
        }
        SavingThrow asked = SavingThrow.against(effect.save(), effect.dc()).withConditionAtStake(true).withConditions(condition, null);
        Ending ending = Ending.startOfTurnOf(attacker.id());
        if (!rolls.save(label, target, asked, feature.id()).success()) {
            riders.impose(target, EffectSpec.of(attacker.id(), feature.id(), ending, condition));
            return;
        }
        for (Limits left : effect.onSuccess()) {
            riders.impose(target, EffectSpec.of(attacker.id(), feature.id(), ending).limiting(left));
        }
    }

    private void surely(Combatant attacker, Combatant target, HitEffect effect, String name) {
        HitEffect.Sure sure = effect.sure();
        Condition[] conditions = effect.condition() == null ? new Condition[0] : new Condition[] {effect.condition()};
        riders.impose(target, EffectSpec.of(attacker.id(), name, sure.ending(), conditions).limiting(sure.limits()));
    }

    /** The save against a spell that is cast with a hit; the caster concentrates on it if it takes hold. */
    private void castOnAHit(Combatant attacker, Combatant target, HitEffect effect, String label, String buffTag) {
        HitEffect.OnFailure cast = effect.onFailure();
        Spell spell = cast.spell();
        ctx.used(attacker.id(), spell.name(), true);
        EffectSpec held = EffectSpec.of(attacker.id(), spell.name(), cast.ending(), effect.condition())
                .limiting(cast.limits())
                .heldBy(spell.concentration() ? attacker.id() : null);
        SavingThrow asked = SavingThrow.against(effect.save(), effect.dc()).ofMagic(true).withAtStake(Stream.of(held.burden()), target);
        Circumstances bigEnough = Circumstances.advantageIf(target.size().compareTo(cast.advantageFrom()) >= 0);
        if (!rolls.save(label, target, asked, buffTag, bigEnough).success()) {
            riders.impose(target, held);
            concentration.on(attacker, spell.id());
        }
    }
}
