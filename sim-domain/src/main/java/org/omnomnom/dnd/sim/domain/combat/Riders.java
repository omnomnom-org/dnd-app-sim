package org.omnomnom.dnd.sim.domain.combat;

import org.omnomnom.dnd.sim.domain.combat.spell.Spell;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellKind;
import org.omnomnom.dnd.sim.domain.core.Condition;

/**
 * What a hit, a failed save or a spell does to a creature beyond damage: the effect lands on it, and with it goes what
 * such an effect takes from its bearer at once, its concentration.
 */
final class Riders {

    private final Rolls rolls;
    private final Effects effects;
    private final Concentration concentration;

    Riders(Rolls rolls, Effects effects, Concentration concentration) {
        this.rolls = rolls;
        this.effects = effects;
        this.concentration = concentration;
    }

    /**
     * Put an effect on {@code bearer}. One that makes it Incapacitated ends its concentration (the seed, Incapacitated:
     * "Your Concentration is broken").
     */
    void impose(Combatant bearer, EffectSpec effect) {
        effects.apply(bearer, effect);
        concentration.afterItCannotAct(bearer);
    }

    /** What a control spell does to a creature that failed its save, for its rounds and as long as the caster concentrates. */
    void onFailedSave(Combatant victim, Combatant caster, Spell spell, SpellKind.Control control) {
        Limits limits = control.speedZero() ? Limits.NONE.withSpeed(Limits.Speed.ZERO) : Limits.NONE;
        impose(victim, EffectSpec.of(caster.id(), spell.name(), new Ending.Rounds(control.rounds()), control.condition())
                .repeating(control.repeatSaveEndsEffect() ? new RepeatSave(control.save(), caster.spellSaveDc(), true) : null)
                .limiting(control.endsOnDamage() ? limits.endingOnDamage() : limits)
                .heldBy(spell.concentration() ? caster.id() : null));
    }

    /**
     * What a feature of the attacker does on a hit (Stunning Strike): the target saves, and on a failure has the
     * condition. A target immune to the condition makes no save.
     */
    void onHit(Combatant attacker, Combatant target, Feature feature, HitEffect effect) {
        Condition condition = effect.condition();
        if (target.isImmuneTo(condition)) {
            return;
        }
        String label = attacker.id() + ":" + feature.id() + ":" + target.id() + Rolls.SAVE_SUFFIX;
        if (!rolls.save(label, target, effect.save(), feature.id(), effect.dc()).success()) {
            impose(target, EffectSpec.of(attacker.id(), feature.id(), Ending.startOfTurnOf(attacker.id()), condition));
        }
    }
}
