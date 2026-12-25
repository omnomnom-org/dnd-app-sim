package org.omnomnom.dnd.sim.domain.combat;

import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent.ConditionChange;

/**
 * What damage does to a creature, whatever dealt it. All damage of a fight lands here ({@link #land}): what the creature's
 * defenses leave of each component of it, and the Hit Points it costs. Then what follows ({@link #settle}): the Down and
 * Death events, the death saves a creature at 0 Hit Points fails by it, the killer's on-kill features, and what the damage
 * does to the effects on the target, to its concentration and to whoever was concentrating on something that held it.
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

    /**
     * Damage that has landed on a creature and is to be followed up.
     *
     * @param wasConscious the creature's state before the damage
     * @param dealt the damage after its defenses, whether Temporary Hit Points soaked it up or not
     */
    record Landed(boolean wasConscious, DamageOutcome outcome, int dealt) {}

    /** The damage lands and is followed up at once: that of a spell or of a save action. Returns the damage dealt. */
    int deal(Combatant source, Combatant target, Damage damage) {
        Landed landed = land(target, damage);
        if (landed.dealt() > 0) {
            settle(source, target, landed);
        }
        return landed.dealt();
    }

    /**
     * The damage lands: each component is reduced by the target's response to its type, its features hear of what is left,
     * and it loses that many Hit Points at once. Nothing is logged: a weapon attack logs its own event first, and then
     * has the damage followed up.
     */
    Landed land(Combatant target, Damage damage) {
        int dealt = 0;
        for (Damage.Component component : damage.components()) {
            int taken = DamageMitigation.applyResponse(component.amount(), target.damageResponseFor(component.type()));
            target.noteDamage(component.type(), taken);
            dealt += taken;
        }
        boolean wasConscious = target.isConscious();
        return new Landed(wasConscious, target.takeDamage(dealt, damage.critical()), dealt);
    }

    /**
     * Follow up damage that has landed: log Down, each death save failed because of it, and Death;
     * notify the source's features of a kill; end what damage ends on the target; and settle the target's
     * concentration. A creature that dropped or died stops concentrating at once and rolls nothing; one that still
     * stands makes its save.
     */
    void settle(Combatant source, Combatant target, Landed landed) {
        DamageOutcome outcome = landed.outcome();
        int dealt = landed.dealt();
        if (landed.wasConscious() && outcome.dropped()) {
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
