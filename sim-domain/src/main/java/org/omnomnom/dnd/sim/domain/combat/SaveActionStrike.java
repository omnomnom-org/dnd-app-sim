package org.omnomnom.dnd.sim.domain.combat;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.rng.Rng;

/**
 * What one use of a {@link SaveAction} does to those it catches, whoever they are ({@link SaveActionResolver} says who): the damage
 * rolled once and shared, each victim's saving throw against the fixed DC, what a failed one does beyond damage, and the log. It
 * follows a hero's save-for-damage spell in {@link SpellResolver}, without a spell slot, except that every victim saves before any
 * of them is hurt: damage and what follows from it (dropping, death, concentration checks) are applied victim by victim
 * in roster order, after all the saves against the action itself. What a failed save does beyond damage comes last,
 * after the damage of them all and after the use is logged, to those that failed and are still up; the action's own
 * save has decided it, and nothing more is rolled.
 *
 * <p>One that is a spell ({@link SpellMark}) is resolved the same way. Its saves are saves against magic; when it needs
 * concentration, what its caster concentrated on before ends first; and it is logged as a cast, after everything it
 * caused.
 */
final class SaveActionStrike {

    private final FightContext ctx;
    private final Rolls rolls;
    private final DamageApplier applier;
    private final Riders riders;
    private final LaterDamage later;

    SaveActionStrike(FightContext ctx, Rolls rolls, DamageApplier applier, Riders riders, LaterDamage later) {
        this.ctx = ctx;
        this.rolls = rolls;
        this.applier = applier;
        this.riders = riders;
        this.later = later;
    }

    /**
     * What the saves and the damage of one use have come to.
     *
     * @param failed the victims that failed their save and are still up
     * @param hurt the victims that took damage
     * @param damage the damage they took, all together
     * @param saved whoever succeeded, those among them that were in no state to fight
     */
    record Toll(List<Combatant> failed, Set<Combatant> hurt, int damage, List<Combatant> saved) {}

    /**
     * What an attack bursts into: the saves, the damage and the effects. Whoever calls logs it as a part of what the attack was.
     *
     * @param fallen as for {@link #strike}
     */
    Toll burst(Combatant self, SaveAction burst, List<Combatant> victims, List<Combatant> fallen) {
        Toll toll = strike(self, burst, victims, fallen);
        riders.onFailedSave(toll.failed(), self, burst);
        return toll;
    }

    /** One use: the saves, the damage, the effects and the log. */
    Toll carryOut(Combatant self, SaveAction action, List<Combatant> victims, List<Combatant> fallen) {
        if (action.needsConcentration()) {
            applier.concentration().beforeAnother(self);
        }
        Toll toll = strike(self, action, victims, fallen);
        if (action.spell() == null) {
            ctx.log(new CombatEvent.AbilityUse(self.id(), action.name(), action.cost().code(), victims.size(), toll.damage()));
            riders.onFailedSave(toll.failed(), self, action);
            return toll;
        }
        riders.onFailedSave(toll.failed(), self, action);
        applier.concentration().afterADeedOf(self);
        if (action.needsConcentration()) {
            applier.concentration().on(self, action.name());
        }
        int targets = action.dealsDamage() ? toll.hurt().size() : toll.failed().size();
        ctx.log(action.spell().castBy(self, action.name(), action.cost(), targets, toll.damage()));
        return toll;
    }

    /**
     * The saves and the damage of one use.
     *
     * @param fallen who lies in the area at 0 Hit Points or stands in it as stone; settled, like the victims, before anybody is
     *     hurt: a creature this use drops is not hit twice
     */
    private Toll strike(Combatant self, SaveAction action, List<Combatant> victims, List<Combatant> fallen) {
        Damage rolled = rollDamage(self, action);
        // Every victim saves before anybody is hurt: an aura or a buff that is in place when the action is used helps
        // them all, whoever the same action drops or shakes out of concentration.
        boolean[] saved = new boolean[victims.size()];
        for (int i = 0; i < saved.length; i++) {
            saved[i] = saves(self, action, victims.get(i));
        }
        boolean[] fallenSaved = new boolean[fallen.size()];
        for (int i = 0; i < fallenSaved.length; i++) {
            fallenSaved[i] = saves(self, action, fallen.get(i));
        }
        int total = 0;
        Set<Combatant> hurt = new HashSet<>();
        for (int i = 0; i < saved.length; i++) {
            int dealt = hurt(self, action, victims.get(i), saved[i], rolled);
            total += dealt;
            if (dealt > 0) {
                hurt.add(victims.get(i));
            }
        }
        // What a creature at 0 Hit Points takes removes none: it is not part of the damage dealt. Nor are the fallen counted.
        for (int i = 0; i < fallenSaved.length; i++) {
            boolean hasHitPoints = fallen.get(i).isConscious();
            int dealt = hurt(self, action, fallen.get(i), fallenSaved[i], rolled);
            total += hasHitPoints ? dealt : 0;
        }
        List<Combatant> failed = IntStream.range(0, saved.length).filter(i -> !saved[i]).mapToObj(victims::get)
                .filter(Combatant::isConscious).toList();
        List<Combatant> succeeded = Stream.concat(
                IntStream.range(0, saved.length).filter(i -> saved[i]).mapToObj(victims::get),
                IntStream.range(0, fallenSaved.length).filter(i -> fallenSaved[i]).mapToObj(fallen::get)).toList();
        return new Toll(failed, hurt, total, succeeded);
    }

    /** Every component of the damage, rolled once and shared by all the victims (2024 rule); nothing for an action without any. */
    private Damage rollDamage(Combatant self, SaveAction action) {
        if (!action.dealsDamage()) {
            return new Damage(List.of(), false);
        }
        Rng stream = ctx.rng().stream(self.id() + ":" + action.name() + ":dmg");
        List<Damage.Component> rolled = new ArrayList<>();
        rolled.add(new Damage.Component(action.damageType(), action.damage().roll(stream)));
        for (ExtraDamage extra : action.extraDamage()) {
            rolled.add(new Damage.Component(extra.type(), extra.damage().roll(stream)));
        }
        return new Damage(rolled, false).less(rolls.offDamage(self, action.name()));
    }

    /** One victim's saving throw, from a stream of its own. */
    private boolean saves(Combatant self, SaveAction action, Combatant victim) {
        String label = self.id() + ":" + action.name() + ":" + victim.id() + Rolls.SAVE_SUFFIX;
        SavingThrow asked = SavingThrow.against(action.save(), action.dc()).ofMagic(action.spell() != null)
                .withConditionAtStake(action.onFail().stream().anyMatch(Rider::weighsMoreThanARoll));
        return rolls.save(label, victim, asked, action.name() + ":" + self.id()).success();
    }

    /**
     * What one victim takes: on a success each component is halved (rounded down) or dropped, and each is then reduced
     * by the victim's response to its type. What a spell does later to one that failed is noted. Returns the damage dealt.
     */
    private int hurt(Combatant self, SaveAction action, Combatant victim, boolean saved, Damage rolled) {
        if (!saved && action.spell() != null) {
            later.after(self, victim, action.name(), action.spell());
        }
        if (saved && !action.halfOnSuccess()) {
            return 0;
        }
        return applier.deal(self, victim, saved ? rolled.halved() : rolled);
    }
}
