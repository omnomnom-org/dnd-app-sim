package org.omnomnom.dnd.sim.domain.combat;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;

/**
 * What one use of a {@link SaveAction} does to those it catches, whoever they are ({@link SaveActionResolver} says who): the damage
 * rolled once and shared, each victim's saving throw against the fixed DC, what a failed one does beyond damage, and the log. It
 * follows a hero's save-for-damage spell in {@link SpellResolver}, without a spell slot. As there, every victim saves before any
 * of them is hurt: damage and what follows from it (dropping, death, concentration checks) are applied victim by victim,
 * the opponents before those of the user's own side, after all the saves against the action itself. What a failed save does beyond damage comes last,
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
     * @param failed whoever failed the save and is still up, the opponents before those of the user's own side
     * @param hurt the opponents that took damage
     * @param dealt what it did to the opponents, all together
     * @param saved whoever succeeded, those among them that were in no state to fight
     */
    record Toll(List<Combatant> failed, Set<Combatant> hurt, Dealt dealt, List<Combatant> saved) {}

    /**
     * What an attack bursts into: the saves, the damage and the effects. Whoever calls logs it as a part of what the attack was.
     */
    Toll burst(Combatant self, SaveAction burst, Caught caught) {
        Toll toll = strike(self, burst, caught);
        riders.onFailedSave(toll.failed(), self, burst);
        return toll;
    }

    /** One use: the saves, the damage, the effects and the log. */
    Toll carryOut(Combatant self, SaveAction action, Caught caught) {
        return applier.answers()
                .after(() -> ctx.under(self.id(), action.name(), !action.isASpell(), () -> carried(self, action, caught)));
    }

    private Toll carried(Combatant self, SaveAction action, Caught caught) {
        if (action.needsConcentration()) {
            applier.concentration().beforeAnother(self);
        }
        // No event counts a use of an aura or a death burst, which cost nothing as later damage does, nor of one that caught
        // nobody of the other side, which is not logged.
        if (!action.isASpell() && (action.cost() == SaveAction.Cost.NOTHING || !caught.hasOpponents())) {
            ctx.used(self.id(), action.name(), true);
        }
        Toll toll = strike(self, action, caught);
        if (action.spell() == null) {
            if (caught.hasOpponents()) {
                ctx.log(new CombatEvent.AbilityUse(self.id(), action.name(), action.cost().code(), caught.victims().size(),
                        toll.dealt().damage(), toll.dealt().taken()));
            }
            riders.onFailedSave(toll.failed(), self, action);
            return toll;
        }
        riders.onFailedSave(toll.failed(), self, action);
        applier.concentration().afterADeedOf(self);
        if (action.needsConcentration()) {
            applier.concentration().on(self, action.name());
        }
        long targets = action.dealsDamage() ? toll.hurt().size() : toll.failed().stream().filter(who -> who.side() != self.side()).count();
        ctx.log(action.spell().castBy(self, action.name(), action.cost(), (int) targets, toll.dealt()));
        return toll;
    }

    /**
     * The saves and the damage of one use. Whoever is caught, and in what state each of them is, is settled before anybody is hurt: a
     * creature this use drops is not hit twice. Those of the user's own side go through all that the opponents do, after them, and what
     * they take is an event of its own.
     */
    private Toll strike(Combatant self, SaveAction action, Caught caught) {
        Damage rolled = roll(self, action);
        // Everybody saves before anybody is hurt: an aura or a buff that is in place when the action is used helps
        // them all, whoever the same action drops or shakes out of concentration.
        List<Struck> standing = saves(self, action, caught.victims(), rolled);
        List<Struck> lying = saves(self, action, caught.fallen(), rolled);
        List<Struck> own = saves(self, action, caught.friends(), rolled);
        Dealt total = Dealt.NOTHING;
        Set<Combatant> hurt = new HashSet<>();
        for (Struck struck : standing) {
            Dealt dealt = hurt(self, action, struck);
            total = total.plus(dealt);
            if (dealt.damage() > 0) {
                hurt.add(struck.who());
            }
        }
        // Nor are the fallen counted.
        total = total.plus(hurtAll(self, action, lying));
        if (!own.isEmpty()) {
            Dealt toItsOwn = hurtAll(self, action, own);
            ctx.log(new CombatEvent.CaughtFriends(self.id(), action.name(), own.size(), toItsOwn.damage(), toItsOwn.taken()));
        }
        List<Combatant> failed = Stream.concat(standing.stream(), own.stream())
                .filter(struck -> !struck.saved()).map(Struck::who).filter(Combatant::isInTheFight).toList();
        List<Combatant> succeeded = Stream.of(standing, lying, own).flatMap(List::stream).filter(Struck::saved).map(Struck::who).toList();
        return new Toll(failed, hurt, total, succeeded);
    }

    private List<Struck> saves(Combatant self, SaveAction action, List<Combatant> caught, Damage rolled) {
        return caught.stream().map(who -> saves(self, action, who, rolled)).toList();
    }

    /** What the damage came to on all of these together. What a creature at 0 Hit Points takes removes none: it is no part of that. */
    private Dealt hurtAll(Combatant self, SaveAction action, List<Struck> all) {
        Dealt total = Dealt.NOTHING;
        for (Struck struck : all) {
            boolean hasHitPoints = struck.who().isConscious();
            Dealt dealt = hurt(self, action, struck);
            total = hasHitPoints ? total.plus(dealt) : total;
        }
        return total;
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
    private record Struck(Combatant who, boolean saved, boolean evades, Damage takes) {}

    /**
     * One victim's saving throw, from a stream of its own. At stake is all that a failure brings: the effects, but only to a creature
     * that is in the fight, for one that is out of it gets nothing of the action but its damage; the damage; and what a spell does
     * later, of which nobody knows more yet than what is to be expected.
     */
    private Struck saves(Combatant self, SaveAction action, Combatant victim, Damage rolled) {
        String label = self.id() + ":" + action.name() + ":" + victim.id() + Rolls.SAVE_SUFFIX;
        boolean evades = action.halfOnSuccess() && victim.evades(action.save());
        Damage onFailure = rolled.afterSave(false, action.halfOnSuccess(), evades);
        SavingThrow asked = SavingThrow.askedBy(action, victim)
                .withDamageAtStake(DamageApplier.wouldDeal(victim, onFailure) + LaterDamage.expectedOn(victim, action.spell(), evades));
        boolean saved = rolls.save(label, victim, asked, action.name() + ":" + self.id()).success();
        return new Struck(victim, saved, evades, rolled.afterSave(saved, action.halfOnSuccess(), evades));
    }

    /** What the damage does to one that was caught. What a spell does later to one that failed is noted. */
    private Dealt hurt(Combatant self, SaveAction action, Struck struck) {
        if (!struck.saved() && action.spell() != null) {
            later.after(self, struck.who(), action.name(), action.spell(), struck.evades());
        }
        return applier.deal(self, struck.who(), struck.takes());
    }
}
