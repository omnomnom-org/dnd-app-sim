package org.omnomnom.dnd.sim.domain.combat;

import java.util.List;
import org.omnomnom.dnd.sim.domain.combat.AttackResolver.SaveResult;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent.ConditionChange;
import org.omnomnom.dnd.sim.domain.combat.spell.BuffSpec;
import org.omnomnom.dnd.sim.domain.core.Condition;

/**
 * Concentration over one fight: a creature concentrates on one effect at a time, and what it sustains ends with its
 * concentration.
 *
 * <p><b>When it ends</b> ({@link #end}, logged as {@code ConcentrationBroken}):
 *
 * <ul>
 *   <li>the caster fails the Constitution save against damage ({@link #saveAgainstDamage});
 *   <li>the caster starts another spell that needs concentration ({@link #beforeAnother}). Not in the seed, which
 *       has no general rules of spellcasting; the 2024 rules as remembered: "You lose Concentration on an effect the
 *       moment you start casting a spell that requires Concentration";
 *   <li>the caster drops to 0 Hit Points, dies, or gains a condition that makes it Incapacitated
 *       ({@link #afterItCannotAct}). The seed, Incapacitated: "No Concentration. Your Concentration is broken.";
 *       Unconscious: "You have the Incapacitated and Prone conditions".
 * </ul>
 *
 * <p><b>What "concentrating" means.</b> {@link Combatant#concentratingOn()} is non-null exactly while the creature
 * sustains something: an effect or a buff on a creature that is not dead, a mark, or {@link Ground} it has laid. Ground is
 * lifted when its concentration ends. When the last of those
 * ends by itself (a held creature saves, the rounds run out, the creature dies) the caster is no longer concentrating,
 * and nothing is logged: its concentration was not broken, the spell is over ({@link #settle}).
 */
final class Concentration {

    /** What the lethargy after a Haste is called in the log: the spell. */
    private static final String HASTE = "Haste";

    private final FightContext ctx;
    private final Rolls rolls;
    private final Effects effects;

    Concentration(FightContext ctx, Rolls rolls, Effects effects) {
        this.ctx = ctx;
        this.rolls = rolls;
        this.effects = effects;
    }

    /**
     * End {@code caster}'s concentration, which is logged, and with it whatever it sustains on anybody: the conditions
     * that creatures lose by it are logged after it.
     */
    void end(Combatant caster) {
        caster.setConcentratingOn(null);
        caster.setMarkedTarget(null); // a mark goes with the concentration that holds it
        ctx.log(new CombatEvent.ConcentrationBroken(caster.id()));
        ctx.grounds().liftAllOf(caster.id());
        ctx.roster().forEach(c -> {
            effects.end(c, effect -> caster.id().equals(effect.concentrationOwner()), ConditionChange.ENDED);
            afterBuffs(c, c.endConcentrationBuffs(caster.id()));
        });
    }

    /**
     * These buffs on {@code bearer} have ended: their rounds ran out, or the concentration that held them did. The seed,
     * Haste: "When the spell ends, the target is Incapacitated and has a Speed of 0 until the end of its next turn, as a wave
     * of lethargy washes over it." So it loses its next turn, and what it sustained itself. A Haste that another caster's
     * takes over has not ended for its bearer, and nothing is asked of a creature that is dead.
     */
    void afterBuffs(Combatant bearer, List<BuffSpec> ended) {
        for (BuffSpec buff : ended) {
            if (buff.endsInLethargy() && !bearer.dead()) {
                effects.apply(bearer, EffectSpec.of(buff.source(), HASTE, Ending.endOfTurnOf(bearer.id()), Condition.INCAPACITATED)
                        .limiting(Limits.NONE.withSpeed(Limits.Speed.ZERO)));
                afterItCannotAct(bearer);
            }
        }
    }

    /**
     * A conscious creature that takes damage while concentrating makes a Constitution save (DC 10 or half the damage,
     * whichever is higher). On a failure its concentration ends. A creature whose concentration on that spell damage cannot
     * break (Relentless Hunter) makes no save.
     */
    void saveAgainstDamage(Combatant target, int dealt) {
        String spellId = target.concentratingOn();
        if (dealt <= 0 || spellId == null || !target.isConscious()
                || target.features().stream().anyMatch(f -> f.keepsConcentration(target, spellId))) {
            return;
        }
        int dc = Math.max(10, dealt / 2);
        // The stream label uses the counter before it is incremented; the buff tag sees the incremented value,
        // matching the TypeScript argument evaluation order.
        int seq = ctx.nextConcentrationSeq();
        SaveResult save = rolls.saveToConcentrate(target.id() + ":conc:" + seq, target, dc, "conc:" + (seq + 1));
        if (!save.success()) {
            end(target);
        }
    }

    /** The caster is about to place another effect that needs concentration: what it sustained until now ends first. */
    void beforeAnother(Combatant caster) {
        if (caster.concentratingOn() != null) {
            end(caster);
        }
    }

    /**
     * {@code caster} concentrates on the spell it has just cast, if that has left anything behind: on nobody's failing the save
     * it is not concentrating.
     */
    void on(Combatant caster, String spell) {
        caster.setConcentratingOn(spell);
        settle();
    }

    /** {@code c} has made an attack roll, dealt damage or cast a spell: what lasted only until then ({@link Limits.EndedBy#OWN_DEED}) is over. */
    void afterADeedOf(Combatant c) {
        if (effects.end(c, effect -> effect.limits().endedBy().contains(Limits.EndedBy.OWN_DEED), ConditionChange.ENDED)) {
            settle();
        }
    }

    /**
     * The creature may have just dropped to 0 Hit Points, died or become Incapacitated: if it can no longer act, its
     * concentration ends, and so does whatever of its features ends with it (Rage, Wild Shape). Nothing is rolled.
     */
    void afterItCannotAct(Combatant creature) {
        if (Conditions.canAct(creature)) {
            return;
        }
        creature.features().forEach(feature -> feature.onIncapacitated(creature));
        if (creature.concentratingOn() != null) {
            end(creature);
        }
    }

    /**
     * Make "concentrating" mean "sustaining" again for everybody, after something may have ended by itself: a cast
     * that left nothing behind, an end-of-turn tick, a creature that was freed or died. No event.
     */
    void settle() {
        ctx.roster().forEach(caster -> {
            if (caster.concentratingOn() != null && !sustainsSomething(caster)) {
                caster.setConcentratingOn(null);
            }
        });
    }

    private boolean sustainsSomething(Combatant caster) {
        if (caster.markedTarget() != null || ctx.grounds().anyOf(caster.id())) {
            return true;
        }
        boolean[] sustains = {false};
        ctx.roster().forEach(c -> sustains[0] |= !c.dead() && c.effects().sustainedBy(caster.id()));
        return sustains[0];
    }
}
