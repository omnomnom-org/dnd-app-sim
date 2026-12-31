package org.omnomnom.dnd.sim.domain.combat;

import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent.ConditionChange;

/**
 * What happens to a creature once damage lands, whatever dealt it: the Down and Death events, the death saves a
 * creature at 0 Hit Points fails by it, the killer's on-kill features, and what the damage does to the effects on the
 * target, to its concentration and to whoever was concentrating on something that held it.
 */
final class DamageApplier {

    private final FightContext ctx;
    private final Concentration concentration;
    private final Effects effects;

    DamageApplier(FightContext ctx, Concentration concentration, Effects effects) {
        this.ctx = ctx;
        this.concentration = concentration;
        this.effects = effects;
    }

    Concentration concentration() {
        return concentration;
    }

    /** Apply spell damage to a target and log any down/death. */
    int applySpellDamage(Combatant source, Combatant target, int dealt) {
        boolean wasConscious = target.isConscious();
        DamageOutcome outcome = target.takeDamage(dealt);
        settle(source, target, wasConscious, outcome, dealt);
        return dealt;
    }

    /**
     * Follow up damage the caller has already applied: log Down, each death save failed because of it, and Death;
     * notify the source's features of a kill; end what damage ends on the target; and settle the target's
     * concentration. A creature that dropped or died stops concentrating at once and rolls nothing; one that still
     * stands makes its save. {@code wasConscious} is the target's state before the damage.
     *
     * @param dealt the damage after resistances, whether Temporary Hit Points soaked it up or not
     */
    void settle(Combatant source, Combatant target, boolean wasConscious, DamageOutcome outcome, int dealt) {
        if (wasConscious && outcome.dropped()) {
            ctx.log(new CombatEvent.Down(target.id()));
            fireOnKill(source, target);
        }
        for (int failure = 0; failure < outcome.deathSaveFailures(); failure++) {
            ctx.log(CombatEvent.DeathSave.failedByDamage(target.id()));
        }
        if (outcome.died()) {
            ctx.log(new CombatEvent.Death(target.id()));
        }
        // Damage wakes a creature from whatever damage ends (Hypnotic Pattern), before its own concentration is asked.
        boolean freed = dealt > 0 && effects.end(target, effect -> effect.limits().endsOnDamage(), ConditionChange.DAMAGE);
        effects.breakHolds(); // a creature that dropped or died neither holds nor is held
        concentration.afterItCannotAct(target);
        concentration.saveAgainstDamage(target, dealt);
        if (freed || outcome.died()) {
            concentration.settle();
        }
    }

    /** Notify the killer's features that it dropped {@code victim} (Warlock Dark One's Blessing). */
    private void fireOnKill(Combatant killer, Combatant victim) {
        for (Feature f : killer.features()) {
            f.onKill(killer, victim);
        }
    }
}
