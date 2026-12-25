package org.omnomnom.dnd.sim.domain.combat;

import java.util.List;
import org.omnomnom.dnd.sim.domain.combat.AttackResolver.SaveResult;
import org.omnomnom.dnd.sim.domain.combat.Cast.Outcome;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellKind;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.grid.GridMath;

/** The spells that force saving throws, for damage (Fireball) or for a condition (Hold Person): who saves, and what it saves from. */
final class SpellSaves {

    private final FightContext ctx;
    private final Rolls rolls;
    private final DamageApplier applier;
    private final Riders riders;

    SpellSaves(FightContext ctx, Rolls rolls, DamageApplier applier, Riders riders) {
        this.ctx = ctx;
        this.rolls = rolls;
        this.applier = applier;
        this.riders = riders;
    }

    /**
     * Save-or-condition: each target saves; on a failure the condition is applied for a duration. By the spell, the
     * creature repeats the save each turn to shake it off (Hold Person), or the effect ends when it takes damage and
     * holds its Speed at 0 meanwhile (Hypnotic Pattern). A target the effect cannot take hold of (the wrong creature type, or immune to the
     * condition) is left alone without a save; the cast is still spent, as the rules have it.
     */
    Outcome control(Cast c, SpellKind.Control ctl) {
        List<Combatant> victims = victims(c, ctl.aoeRadiusFt(), c.target().position()).stream()
                .filter(v -> Conditions.isSusceptibleTo(v, ctl))
                .toList();
        int dc = c.self().spellSaveDc();
        int affected = 0;
        for (Combatant v : victims) {
            if (!savesAgainst(c, v, ctl.save(), dc).success()) {
                riders.onFailedSpellSave(v, c.self(), c.spell(), ctl);
                affected++;
            }
        }
        return Outcome.on(affected);
    }

    /** Damage, rolled once for everybody in an area; each creature saves for itself. */
    Outcome saveDamage(Cast c, SpellKind.SaveDamage sd) {
        Cell origin = sd.selfOrigin() ? c.self().position() : c.target().position();
        List<Combatant> victims = victims(c, sd.aoeRadiusFt(), origin);
        // Who lies in the area is settled before anybody is hurt: a creature this spell drops is not hit twice.
        List<Combatant> fallen = fallenIn(c, sd.aoeRadiusFt(), origin);
        Dice damage = sd.damage().at(c.slotLevel(), c.self().level());
        int dc = c.self().spellSaveDc();
        // Area damage is rolled once and shared (2024 rule).
        int rolled = Math.max(0, damage.roll(c.damageStream()) - rolls.offDamage(c.self(), c.spell().id()));
        Dealt total = Dealt.NOTHING;
        int hit = 0;
        for (Combatant v : victims) {
            boolean saved = savesAgainst(c, v, sd.save(), dc).success();
            Dealt dealt = applier.deal(c.self(), v, damageAfterSave(sd, rolled, saved));
            total = total.plus(dealt);
            hit += dealt.damage() > 0 ? 1 : 0;
            if (sd.hindersNextAttack() && !saved && v.isConscious()) {
                riders.hinderNextAttack(v, c.self(), c.spell());
            }
        }
        for (Combatant v : fallen) {
            total = total.plus(hurtTheFallen(c, sd, v, rolled, dc));
        }
        return new Outcome(total, 0, hit);
    }

    /** What comes at a creature of the rolled damage: all, half or none by its save. */
    private static Damage damageAfterSave(SpellKind.SaveDamage sd, int rolled, boolean saved) {
        int amount = rolled;
        if (saved) {
            amount = sd.onSuccess() == SpellKind.OnSuccess.HALF ? rolled / 2 : 0;
        }
        return Damage.of(sd.damageType(), amount);
    }

    /**
     * An area also catches the opponents that are out of the fight: turned to stone, or at 0 Hit Points. One at 0 is Unconscious and saves like
     * one ({@link Rolls#save}): it fails a Strength or Dexterity save without rolling. The damage is a failed death
     * save, or death when it equals the creature's Hit Point maximum. It removes no Hit Points, so it is not part of
     * the cast's damage, and neither creature is one of its targets. Returns what it did to a creature that has Hit Points.
     */
    private Dealt hurtTheFallen(Cast c, SpellKind.SaveDamage sd, Combatant victim, int rolled, int dc) {
        boolean hasHitPoints = victim.isConscious();
        Dealt dealt = applier.deal(c.self(), victim, damageAfterSave(sd, rolled, savesAgainst(c, victim, sd.save(), dc).success()));
        return hasHitPoints ? dealt : Dealt.NOTHING;
    }

    /** The opponents at 0 Hit Points or of stone, not dead, within an area spell's radius of {@code origin}; none for a spell without an area. */
    private List<Combatant> fallenIn(Cast c, Integer aoeRadiusFt, Cell origin) {
        if (aoeRadiusFt == null) {
            return List.of();
        }
        return ctx.roster().fallenOpponents(c.self()).stream()
                .filter(v -> GridMath.distanceFt(origin, v.position(), ctx.grid().cellFt()) <= aoeRadiusFt)
                .toList();
    }

    /** The primary target alone, or for an area spell every enemy within the radius of {@code origin}. */
    private List<Combatant> victims(Cast c, Integer aoeRadiusFt, Cell origin) {
        return aoeRadiusFt != null ? ctx.roster().consciousOpponentsWithin(c.self(), origin, aoeRadiusFt) : List.of(c.target());
    }

    private SaveResult savesAgainst(Cast c, Combatant victim, Ability ability, int dc) {
        String label = c.self().id() + ":" + c.spell().id() + ":" + victim.id() + Rolls.SAVE_SUFFIX;
        SavingThrow asked = SavingThrow.against(ability, dc).ofMagic(true)
                .withConditionAtStake(c.spell().kind() instanceof SpellKind.Control);
        return rolls.save(label, victim, asked, c.spell().id() + ":" + c.self().id());
    }
}
