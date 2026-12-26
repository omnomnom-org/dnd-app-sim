package org.omnomnom.dnd.sim.domain.combat;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;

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
     * @param dealt what it did to them, all together
     * @param saved whoever succeeded, those among them that were in no state to fight
     */
    record Toll(List<Combatant> failed, Set<Combatant> hurt, Dealt dealt, List<Combatant> saved) {}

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
            ctx.log(new CombatEvent.AbilityUse(self.id(), action.name(), action.cost().code(), victims.size(),
                    toll.dealt().damage(), toll.dealt().taken()));
            riders.onFailedSave(toll.failed(), self, action);
            return toll;
        }
        riders.onFailedSave(toll.failed(), self, action);
        applier.concentration().afterADeedOf(self);
        if (action.needsConcentration()) {
            applier.concentration().on(self, action.name());
        }
        int targets = action.dealsDamage() ? toll.hurt().size() : toll.failed().size();
        ctx.log(action.spell().castBy(self, action.name(), action.cost(), targets, toll.dealt()));
        return toll;
    }

    /**
     * The saves and the damage of one use.
     *
     * @param fallen who lies in the area at 0 Hit Points or stands in it as stone; settled, like the victims, before anybody is
     *     hurt: a creature this use drops is not hit twice
     */
    private Toll strike(Combatant self, SaveAction action, List<Combatant> victims, List<Combatant> fallen) {
        Damage rolled = roll(self, action);
        // Every victim saves before anybody is hurt: an aura or a buff that is in place when the action is used helps
        // them all, whoever the same action drops or shakes out of concentration.
        List<Caught> standing = victims.stream().map(victim -> saves(self, action, victim, rolled)).toList();
        List<Caught> lying = fallen.stream().map(victim -> saves(self, action, victim, rolled)).toList();
        Dealt total = Dealt.NOTHING;
        Set<Combatant> hurt = new HashSet<>();
        for (Caught caught : standing) {
            Dealt dealt = hurt(self, action, caught);
            total = total.plus(dealt);
            if (dealt.damage() > 0) {
                hurt.add(caught.who());
            }
        }
        // What a creature at 0 Hit Points takes removes none: it is not part of the damage dealt. Nor are the fallen counted.
        for (Caught caught : lying) {
            boolean hasHitPoints = caught.who().isConscious();
            Dealt dealt = hurt(self, action, caught);
            total = hasHitPoints ? total.plus(dealt) : total;
        }
        List<Combatant> failed = standing.stream().filter(caught -> !caught.saved()).map(Caught::who).filter(Combatant::isConscious).toList();
        List<Combatant> succeeded = Stream.concat(standing.stream(), lying.stream()).filter(Caught::saved).map(Caught::who).toList();
        return new Toll(failed, hurt, total, succeeded);
    }

    private Damage roll(Combatant self, SaveAction action) {
        Damage rolled = action.rollDamage(ctx.rng().stream(self.id() + ":" + action.name() + ":dmg"));
        return action.dealsDamage() ? rolled.less(rolls.offDamage(self, action.name())) : rolled;
    }

    /**
     * A creature that a use has caught, once it has saved or failed to: what comes at it of the damage is settled with that.
     *
     * @param evades it takes nothing on a success and half on a failure (Evasion)
     */
    private record Caught(Combatant who, boolean saved, boolean evades, Damage takes) {}

    /**
     * One victim's saving throw, from a stream of its own. At stake is all that a failure brings: the effects, but only to a creature
     * that is in the fight, for one that is out of it gets nothing of the action but its damage; the damage; and what a spell does
     * later, of which nobody knows more yet than what is to be expected.
     */
    private Caught saves(Combatant self, SaveAction action, Combatant victim, Damage rolled) {
        String label = self.id() + ":" + action.name() + ":" + victim.id() + Rolls.SAVE_SUFFIX;
        boolean evades = action.halfOnSuccess() && victim.evades(action.save());
        Damage onFailure = rolled.afterSave(false, action.halfOnSuccess(), evades);
        SavingThrow asked = SavingThrow.against(action.save(), action.dc()).ofMagic(action.spell() != null)
                .withAtStake(victim.isInTheFight() ? action.onFail().stream().map(Rider::burden) : Stream.empty(), victim)
                .withDamageAtStake(DamageApplier.wouldDeal(victim, onFailure) + LaterDamage.expectedOn(victim, action.spell(), evades));
        boolean saved = rolls.save(label, victim, asked, action.name() + ":" + self.id()).success();
        return new Caught(victim, saved, evades, rolled.afterSave(saved, action.halfOnSuccess(), evades));
    }

    /** What the damage does to one that was caught. What a spell does later to one that failed is noted. */
    private Dealt hurt(Combatant self, SaveAction action, Caught caught) {
        if (!caught.saved() && action.spell() != null) {
            later.after(self, caught.who(), action.name(), action.spell(), caught.evades());
        }
        return applier.deal(self, caught.who(), caught.takes());
    }
}
