package org.omnomnom.dnd.sim.domain.combat;

import org.omnomnom.dnd.sim.domain.combat.Cast.Outcome;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellKind;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.dice.Dice;

/**
 * The words of power (Power Word Stun, Power Word Kill): no save and no attack roll. What one does hangs on the Hit Points the
 * creature has when it is spoken ({@link SpellKind.PowerWord#on}).
 */
final class PowerWords {

    private final DamageApplier applier;
    private final Riders riders;
    private final Rolls rolls;

    PowerWords(DamageApplier applier, Riders riders, Rolls rolls) {
        this.applier = applier;
        this.riders = riders;
        this.rolls = rolls;
    }

    Outcome speak(Cast c, SpellKind.PowerWord word) {
        return switch (word.on(c.target().hp())) {
            case SpellKind.Word.Kills() -> new Outcome(applier.kill(c.self(), c.target()), 0, 1);
            case SpellKind.Word.Stuns(Ability save) -> stun(c, save);
            case SpellKind.Word.Halts() -> halt(c);
            case SpellKind.Word.Wounds(Dice damage, DamageType type) -> wound(c, damage, type);
        };
    }

    /** Stunned until it makes the save at the end of one of its turns. A creature that cannot be Stunned has nothing of it. */
    private Outcome stun(Cast c, Ability save) {
        EffectSpec stunned = EffectSpec.of(c.self().id(), c.spell().name(), Ending.OPEN, Condition.STUNNED)
                .repeating(new RepeatSave(save, c.self().spellSaveDc(), true, true));
        int hit = c.target().effects().takes(stunned) ? 1 : 0;
        riders.impose(c.target(), stunned);
        return Outcome.on(hit);
    }

    private Outcome halt(Cast c) {
        riders.impose(c.target(), EffectSpec.of(c.self().id(), c.spell().name(), Ending.startOfTurnOf(c.self().id()))
                .limiting(Limits.NONE.withSpeed(Limits.Speed.ZERO)));
        return Outcome.on(1);
    }

    private Outcome wound(Cast c, Dice damage, DamageType type) {
        Damage rolled = Damage.of(type, damage.roll(c.damageStream())).less(rolls.offDamage(c.self(), c.spell().id()));
        Dealt dealt = applier.deal(c.self(), c.target(), rolled);
        return new Outcome(dealt, 0, dealt.damage() > 0 ? 1 : 0);
    }
}
