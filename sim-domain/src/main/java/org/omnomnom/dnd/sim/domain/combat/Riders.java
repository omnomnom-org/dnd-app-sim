package org.omnomnom.dnd.sim.domain.combat;

import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.omnomnom.dnd.sim.domain.combat.spell.Spell;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellKind;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.dice.Circumstances;
import org.omnomnom.dnd.sim.domain.grid.GridMath;

/**
 * What a hit, a failed save or a spell does to a creature beyond damage: it is pushed or pulled, the effect lands on it, and
 * with it goes what such an effect takes from its bearer at once, its concentration.
 */
final class Riders {

    private final Rolls rolls;
    private final Effects effects;
    private final Concentration concentration;
    private final ForcedMovement forced;
    private final LaterDamage later;

    Riders(Rolls rolls, Effects effects, Concentration concentration, ForcedMovement forced, LaterDamage later) {
        this.rolls = rolls;
        this.effects = effects;
        this.concentration = concentration;
        this.forced = forced;
        this.later = later;
    }

    /**
     * Put an effect on {@code bearer}. One that makes it Incapacitated ends its concentration (the seed, Incapacitated:
     * "Your Concentration is broken"), its Rage and its Wild Shape.
     */
    void impose(Combatant bearer, EffectSpec effect) {
        effects.apply(bearer, effect);
        concentration.afterItCannotAct(bearer);
    }

    /**
     * What a control spell does to a creature that failed its save, for its rounds and as long as the caster concentrates. One that holds
     * through another condition (Hypnotic Pattern through Charmed) gives both, and all of it hangs on that other one: whoever is rid of
     * it, or has something keep it off, has none of the rest either.
     */
    void onFailedSpellSave(Combatant victim, Combatant caster, Spell spell, SpellKind.Control control) {
        Limits limits = control.speedZero() ? Limits.NONE.withSpeed(Limits.Speed.ZERO) : Limits.NONE;
        Condition[] conditions = {control.condition()};
        if (control.carrier() != null) {
            limits = limits.hangingOn(control.carrier());
            conditions = new Condition[] {control.carrier(), control.condition()};
        }
        if (control.holds()) {
            limits = limits.withHold(Limits.Hold.ofSpell(caster.spellSaveDc()));
        }
        impose(victim, EffectSpec.of(caster.id(), spell.name(), new Ending.Rounds(control.rounds()), conditions)
                .repeating(control.repeatSaveEndsEffect() ? new RepeatSave(control.save(), caster.spellSaveDc(), true, true) : null)
                .limiting(control.endsOnDamage() ? limits.endingOnDamage() : limits)
                .heldBy(spell.concentration() ? caster.id() : null));
    }

    /**
     * What a spell that hinders does to a creature that failed its save and is still up. The seed, Vicious Mockery:
     * "Disadvantage on the next attack roll it makes before the end of its next turn". The roll uses it up, whatever it is
     * made with.
     */
    void hinderNextAttack(Combatant victim, Combatant caster, Spell spell) {
        impose(victim, EffectSpec.of(caster.id(), spell.name(), Ending.endOfTurnOf(victim.id()))
                .limiting(Limits.NONE.withNextAttack(Limits.NextAttack.OWN_WITH_DISADVANTAGE)));
    }

    /**
     * What a hit does beyond damage by the monster's stat block, in the stat block's order: to a target that is still
     * up, and to the monster itself whatever became of the target. What asks for a saving throw is not done on a success;
     * all that a hit asks the same save for is decided by one roll. A push or a pull comes before the rest of what the same
     * sentence does. What a spell attack does, a spell has done ({@link #effect}), and what it still does later is noted, whatever
     * became of the target.
     */
    void onHit(Combatant attacker, Combatant target, AttackProfile attack, AttackSituation situation) {
        Map<Rider.Save, Boolean> saved = new HashMap<>();
        List<Rider> riders = attack.onHit().stream().filter(rider -> rider.charge() == null || rider.charge().holds(situation)).toList();
        SpellMark spell = attack.isASpell() ? attack.casting().mark() : null;
        for (Rider rider : riders) {
            Combatant bearer = rider.onAttacker() ? attacker : target;
            EffectSpec effect = effect(rider, attacker, attack.name(), bearer, spell);
            boolean staysWithIt = bearer.isConscious() && staysWith(attacker, bearer, rider, effect);
            if (bearer.isConscious() && (staysWithIt || rider.move() != null)
                    && !(rider.save() != null && saved.computeIfAbsent(rider.save(), save -> saves(attacker, target, attack, riders, save)))) {
                carryOut(attacker, bearer, rider, staysWithIt ? effect : null);
            }
        }
        later.afterAHit(attacker, target, attack);
    }

    /** @param effect what stays with {@code bearer}; null when nothing does */
    private void carryOut(Combatant source, Combatant bearer, Rider rider, EffectSpec effect) {
        if (rider.move() != null) {
            forced.move(bearer, source, rider.move());
        }
        if (effect != null) {
            impose(bearer, effect);
        }
    }

    /** @param spell the mark of the spell that brings the effect; null when an attack or an action of the stat block does */
    private static EffectSpec effect(Rider rider, Combatant source, String name, Combatant bearer, SpellMark spell) {
        EffectSpec effect = rider.effect(source, name, bearer);
        if (spell == null) {
            return effect;
        }
        return effect.ofSpell(spell.concentration() ? source.id() : null);
    }

    private boolean saves(Combatant attacker, Combatant target, AttackProfile attack, List<Rider> riders, Rider.Save save) {
        String label = attacker.id() + ":" + attack.name() + ":rider:" + target.id() + Rolls.SAVE_SUFFIX;
        SavingThrow asked = SavingThrow.against(save.ability(), save.dc()).ofMagic(attack.isASpell())
                .withAtStake(riders.stream().filter(rider -> save.equals(rider.save())).map(Rider::burden), target);
        return rolls.save(label, target, asked, attack.name() + ":rider:" + attacker.id()).success();
    }

    /**
     * What a save action does beyond damage to the creatures that failed their save and are still up, one after the other in this
     * order. They are pushed at the same time, so that none is in the way of one that comes from behind it: with an action that
     * pushes, those farthest from its user come first.
     */
    void onFailedSave(List<Combatant> victims, Combatant user, SaveAction action) {
        boolean pushes = action.onFail().stream().map(Rider::move).anyMatch(move -> move != null && move.way() == ForcedMove.Way.AWAY);
        List<Combatant> inTurn = pushes
                ? victims.stream().sorted(Comparator.comparingInt(v -> -GridMath.stepDistance(user.position(), v.position()))).toList()
                : victims;
        for (Combatant victim : inTurn) {
            for (Rider rider : action.onFail()) {
                EffectSpec effect = effect(rider, user, action.name(), victim, action.spell());
                carryOut(user, victim, rider, staysWith(user, victim, rider, effect) ? effect : null);
            }
        }
    }

    /**
     * Whether the effect can come upon {@code bearer} at all: there is one, and something of it is left after the creature's immunities;
     * and, for a grip, the attack or action has a limb free. A hit with an attack all of whose limbs hold somebody deals
     * its damage and holds nobody. (Seizing with a free limb what it holds already is the same effect come again: it
     * changes nothing and takes no second limb.)
     */
    private boolean staysWith(Combatant source, Combatant bearer, Rider rider, EffectSpec effect) {
        if (!rider.leavesAnEffect() || !bearer.effects().takes(effect)) {
            return false;
        }
        Limits.Hold hold = effect.limits().hold();
        if (hold == null) {
            return true;
        }
        return effects.countHeldBy(source, effect.name()) < hold.limbs();
    }

    /**
     * What a feature of the attacker does on a hit (Stunning Strike): the target saves, and on a failure has the
     * condition, on a success what is left of the effect. A target immune to the condition makes no save. What casts a spell
     * with the hit (Ensnaring Strike) leaves what {@link HitEffect#onFailure} says, on a failure only.
     */
    void onHit(Combatant attacker, Combatant target, Feature feature, HitEffect effect) {
        Condition condition = effect.condition();
        if (target.isImmuneTo(condition)) {
            return;
        }
        String label = attacker.id() + ":" + feature.id() + ":" + target.id() + Rolls.SAVE_SUFFIX;
        if (effect.onFailure() != null) {
            castOnAHit(attacker, target, effect, label, feature.id());
            return;
        }
        SavingThrow asked = SavingThrow.against(effect.save(), effect.dc()).withConditionAtStake(true);
        Ending ending = Ending.startOfTurnOf(attacker.id());
        if (!rolls.save(label, target, asked, feature.id()).success()) {
            impose(target, EffectSpec.of(attacker.id(), feature.id(), ending, condition));
            return;
        }
        for (Limits left : effect.onSuccess()) {
            impose(target, EffectSpec.of(attacker.id(), feature.id(), ending).limiting(left));
        }
    }

    /** The save against a spell that is cast with a hit; the caster concentrates on it if it takes hold. */
    private void castOnAHit(Combatant attacker, Combatant target, HitEffect effect, String label, String buffTag) {
        HitEffect.OnFailure cast = effect.onFailure();
        Spell spell = cast.spell();
        EffectSpec held = EffectSpec.of(attacker.id(), spell.name(), cast.ending(), effect.condition())
                .limiting(cast.limits())
                .heldBy(spell.concentration() ? attacker.id() : null);
        SavingThrow asked = SavingThrow.against(effect.save(), effect.dc()).ofMagic(true).withAtStake(Stream.of(held.burden()), target);
        Circumstances bigEnough = Circumstances.advantageIf(target.size().compareTo(cast.advantageFrom()) >= 0);
        if (!rolls.save(label, target, asked, buffTag, bigEnough).success()) {
            impose(target, held);
            concentration.on(attacker, spell.id());
        }
    }
}
