package org.omnomnom.dnd.sim.domain.combat;

import java.util.ArrayList;
import java.util.List;
import org.omnomnom.dnd.sim.domain.combat.spell.DamageScaling;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellKind;
import org.omnomnom.dnd.sim.domain.core.DamageType;

/**
 * The damage of a spell that a save is made against: what is rolled for a cast, what of it comes at a creature by its save, and what is
 * still to come at the end of the next turn of one that failed.
 */
final class SpellDamage {

    private final Rolls rolls;
    private final LaterDamage later;

    SpellDamage(Rolls rolls, LaterDamage later) {
        this.rolls = rolls;
        this.later = later;
    }

    /**
     * The damage roll of the cast: a part for each kind of damage the spell deals, all drawn from the cast's one stream, the first kind
     * first. What weakens the caster comes off the roll once.
     */
    Damage roll(Cast c, SpellKind.SaveDamage sd) {
        List<Damage.Component> parts = new ArrayList<>();
        parts.add(rollOf(c, sd.damage(), sd.damageType()));
        if (sd.also() != null) {
            parts.add(rollOf(c, sd.also().damage(), sd.also().type()));
        }
        return new Damage(parts, false).less(rolls.offDamage(c.self(), c.spell().id()));
    }

    private static Damage.Component rollOf(Cast c, DamageScaling dice, DamageType type) {
        return new Damage.Component(type, Math.max(0, dice.at(c.slotLevel(), c.self().level()).roll(c.damageStream())));
    }

    /** What comes at a creature of the rolled damage: all, half or none by its save. */
    static Damage afterSave(SpellKind.SaveDamage sd, Combatant victim, Damage rolled, boolean saved) {
        return rolled.afterSave(saved, sd.onSuccess() == SpellKind.OnSuccess.HALF, victim.evades(sd.save()));
    }

    /** Notes what the spell does at the end of the next turn of a creature that failed its save; nothing for one that is over at once. */
    void noteLater(Cast c, SpellKind.SaveDamage sd, Combatant victim) {
        SpellMark mark = markOf(c, sd);
        if (mark != null) {
            later.after(c.self(), victim, c.spell().name(), mark, evadesHalf(sd, victim));
        }
    }

    /** How much {@code victim} may expect to take later if it fails its save against the cast. */
    static int stillToCome(Cast c, SpellKind.SaveDamage sd, Combatant victim) {
        return LaterDamage.expectedOn(victim, markOf(c, sd), evadesHalf(sd, victim));
    }

    /** The mark of what the spell still does, or null for a spell that is over at once. */
    private static SpellMark markOf(Cast c, SpellKind.SaveDamage sd) {
        return sd.later() == null ? null : SpellMark.at(c.slotLevel()).hurtingLater(new ExtraDamage(sd.later().damage(), sd.later().type()));
    }

    private static boolean evadesHalf(SpellKind.SaveDamage sd, Combatant victim) {
        return sd.onSuccess() == SpellKind.OnSuccess.HALF && victim.evades(sd.save());
    }
}
