package org.omnomnom.dnd.sim.domain.combat;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;
import org.omnomnom.dnd.sim.domain.combat.AttackResolver.SaveResult;
import org.omnomnom.dnd.sim.domain.combat.Cast.Outcome;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.spell.DamageScaling;
import org.omnomnom.dnd.sim.domain.combat.spell.Spell;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellKind;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.grid.Area;
import org.omnomnom.dnd.sim.domain.grid.Cell;

/** The spells that force saving throws, for damage (Fireball) or for a condition (Hold Person): who saves, and what it saves from. */
final class SpellSaves {

    private final FightContext ctx;
    private final Areas areas;
    private final Rolls rolls;
    private final DamageApplier applier;
    private final Riders riders;
    private final LaterDamage later;

    SpellSaves(FightContext ctx, Rolls rolls, DamageApplier applier, Riders riders, LaterDamage later) {
        this.ctx = ctx;
        this.areas = new Areas(ctx);
        this.rolls = rolls;
        this.applier = applier;
        this.riders = riders;
        this.later = later;
    }

    /**
     * Save-or-condition: each target saves; on a failure the condition is applied for a duration. By the spell, the
     * creature repeats the save each turn to shake it off (Hold Person), or the effect ends when it takes damage and
     * holds its Speed at 0 meanwhile (Hypnotic Pattern). A target the effect cannot take hold of (the wrong creature type, or immune to the
     * condition) is left alone without a save; the cast is still spent, as the rules have it. A friend in the area saves as an
     * opponent does, after them.
     */
    Outcome control(Cast c, SpellKind.Control ctl) {
        Caught caught = caughtBy(c, null);
        SavingThrow asked = SavingThrow.askedBy(ctl, c.self().spellSaveDc());
        // Everybody saves before the spell takes hold of anybody: a paladin whom it overcomes still helps those in her aura.
        List<Combatant> failed = failing(c, asked, caught.victims());
        List<Combatant> own = failing(c, asked, caught.friends());
        Stream.concat(failed.stream(), own.stream()).forEach(v -> riders.onFailedSpellSave(v, c.self(), c.spell(), ctl));
        if (!caught.friends().isEmpty()) {
            logFriends(c, caught.friends().size(), Dealt.NOTHING);
        }
        return Outcome.on(failed.size());
    }

    private List<Combatant> failing(Cast c, SavingThrow asked, List<Combatant> caught) {
        return caught.stream().filter(v -> !savesAgainst(c, v, asked).success()).toList();
    }

    /** Damage, rolled once for everybody the spell catches; each creature saves for itself. */
    Outcome saveDamage(Cast c, SpellKind.SaveDamage sd) {
        // Who is in the area, and in what state, is settled before anybody is hurt: a creature this spell drops is not hit twice.
        Caught caught = caughtBy(c, sd.targets());
        // The damage is rolled once and shared (2024 rule).
        Damage rolled = roll(c, sd);
        // Everybody saves before anybody is hurt, as against a monster: an aura or a concentration that is there when the spell
        // is cast helps them all, whoever the spell drops.
        List<Struck> standing = saves(c, sd, caught.victims(), rolled);
        List<Struck> lying = saves(c, sd, caught.fallen(), rolled);
        List<Struck> own = saves(c, sd, caught.friends(), rolled);
        Dealt total = Dealt.NOTHING;
        int hit = 0;
        for (Struck struck : standing) {
            Dealt dealt = applier.deal(c.self(), struck.who(), struck.takes());
            total = total.plus(dealt);
            hit += dealt.damage() > 0 ? 1 : 0;
            if (sd.hindersNextAttack() && !struck.saved() && struck.who().isConscious()) {
                riders.hinderNextAttack(struck.who(), c.self(), c.spell());
            }
        }
        // What the spell still does is noted for everybody who failed, whether or not it has dropped by now.
        Stream.of(standing, lying, own).flatMap(List::stream).filter(struck -> !struck.saved()).forEach(struck -> noteLater(c, sd, struck.who()));
        total = total.plus(hurtAll(c, lying));
        if (!own.isEmpty()) {
            logFriends(c, own.size(), hurtAll(c, own));
        }
        return new Outcome(total, 0, hit);
    }

    /** What the cast does to those of the caster's own side is an event of its own, before that of the cast. */
    private void logFriends(Cast c, int friends, Dealt dealt) {
        ctx.log(new CombatEvent.CaughtFriends(c.self().id(), c.spell().name(), friends, dealt.damage(), dealt.taken()));
    }

    /**
     * The damage roll of the cast: a part for each kind of damage the spell deals, all drawn from the cast's one stream, the first kind
     * first. What weakens the caster comes off the roll once.
     */
    private Damage roll(Cast c, SpellKind.SaveDamage sd) {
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
    private static Damage damageAfterSave(SpellKind.SaveDamage sd, Combatant victim, Damage rolled, boolean saved) {
        return rolled.afterSave(saved, sd.onSuccess() == SpellKind.OnSuccess.HALF, victim.evades(sd.save()));
    }

    /** What the spell does at the end of the next turn of a creature that failed its save; nothing for one that is over at once. */
    private void noteLater(Cast c, SpellKind.SaveDamage sd, Combatant victim) {
        SpellMark mark = markOf(c, sd);
        if (mark != null) {
            later.after(c.self(), victim, c.spell().name(), mark, evadesHalf(sd, victim));
        }
    }

    /** The mark of what the spell still does, or null for a spell that is over at once. */
    private static SpellMark markOf(Cast c, SpellKind.SaveDamage sd) {
        return sd.later() == null ? null : SpellMark.at(c.slotLevel()).hurtingLater(new ExtraDamage(sd.later().damage(), sd.later().type()));
    }

    private static boolean evadesHalf(SpellKind.SaveDamage sd, Combatant victim) {
        return sd.onSuccess() == SpellKind.OnSuccess.HALF && victim.evades(sd.save());
    }

    /**
     * What the damage does to all of these, whom nobody aims at: opponents that are out of the fight, turned to stone or at 0 Hit Points,
     * and the caster's own side. One at 0 is Unconscious and saves like one ({@link Rolls#save}): it fails a Strength or Dexterity
     * save without rolling. The damage is a failed death save, or death when it equals the creature's Hit Point maximum. It
     * removes no Hit Points, so it is not part of what is returned.
     */
    private Dealt hurtAll(Cast c, List<Struck> all) {
        Dealt total = Dealt.NOTHING;
        for (Struck struck : all) {
            boolean hasHitPoints = struck.who().isConscious();
            Dealt dealt = applier.deal(c.self(), struck.who(), struck.takes());
            total = hasHitPoints ? total.plus(dealt) : total;
        }
        return total;
    }

    /** A creature that the spell has caught, once it has saved or failed to: what comes at it of the damage is settled with that. */
    private record Struck(Combatant who, boolean saved, Damage takes) {}

    private List<Struck> saves(Cast c, SpellKind.SaveDamage sd, List<Combatant> caught, Damage rolled) {
        return caught.stream().map(victim -> {
            boolean saved = savesFrom(c, sd, victim, rolled);
            return new Struck(victim, saved, damageAfterSave(sd, victim, rolled, saved));
        }).toList();
    }

    /** @param further the further creatures the spell goes to from its target; null for none */
    private Caught caughtBy(Cast c, SpellKind.FurtherTargets further) {
        if (c.spell().area() != null) {
            return caught(c.self(), c.spell(), c.at().cell());
        }
        return Caught.only(open(c.spell(), further == null ? List.of(c.target()) : targetsOf(c, further)));
    }

    /**
     * The target of a spell that goes on from there, and as many further opponents as the slot gives it: the first of those the caster
     * named ({@link Cast.At#thenAt}) that are in the fight and near enough to the target. None of them needs to be within the spell's
     * range of the caster.
     */
    private List<Combatant> targetsOf(Cast c, SpellKind.FurtherTargets further) {
        Combatant first = c.target();
        Stream<Combatant> then = c.at().thenAt().stream()
                .distinct()
                .filter(next -> next != first && next.side() != c.self().side() && next.isInTheFight() && !c.self().isCharmedBy(next))
                .filter(next -> ctx.distanceFt(first, next) <= further.withinFt())
                .limit(further.at(c.slotLevel()));
        return Stream.concat(Stream.of(first), then).toList();
    }

    /**
     * Whom {@code caster} catches with an area spell that it aims at {@code aim}. A sphere is about that cell, whether or not the caster
     * is near enough to aim it there; a cone goes from where it stands. A friend that a feature of the caster takes out of the spell
     * ({@link Feature#spares}) is not caught.
     */
    Caught caught(Combatant caster, Spell spell, Cell aim) {
        Cell from = spell.area() instanceof Area.Sphere ? aim : caster.position();
        Caught caught = areas.caught(caster, spell.area(), from, aim, c -> isOpenTo(spell, c));
        return caught.friends().isEmpty() ? caught : caught.without(spared(caster, spell, caught.friends()));
    }

    /** Whether {@code caster} may aim the area of the spell at {@code aim} from where it stands ({@link Areas#mayBeAimed}). */
    boolean mayBeAimed(Combatant caster, Spell spell, Cell aim) {
        return areas.mayBeAimed(caster, spell.area(), aim);
    }

    /**
     * Whom {@code caster} could catch with an area spell, wherever they stand: everybody that is open to it, without the friends that it
     * would take out of the spell if all of them stood in it.
     */
    Caught openTo(Combatant caster, Spell spell) {
        Caught everybody = areas.everybody(caster, c -> isOpenTo(spell, c));
        return everybody.without(spared(caster, spell, everybody.friends()));
    }

    /** The others that the caster takes out of the spell: as many as it may, those with the fewest Hit Points first. It has to see them. */
    private static List<Combatant> spared(Combatant caster, Spell spell, List<Combatant> friends) {
        int howMany = caster.features().stream().mapToInt(f -> f.spares(caster, spell)).max().orElse(0);
        if (howMany == 0 || caster.hasCondition(Condition.BLINDED)) {
            return List.of();
        }
        return friends.stream().filter(c -> c != caster).sorted(Comparator.comparingInt(Combatant::hp)).limit(howMany).toList();
    }

    private static List<Combatant> open(Spell spell, List<Combatant> all) {
        return all.stream().filter(c -> isOpenTo(spell, c)).toList();
    }

    /**
     * Whether the spell does anything to a creature that it catches. Damage does. An effect that cannot take hold of it (the wrong
     * creature type, or immune to the condition) leaves it alone without a save, as one does a creature that is out of the fight.
     */
    private static boolean isOpenTo(Spell spell, Combatant c) {
        return !(spell.kind() instanceof SpellKind.Control ctl) || c.isInTheFight() && Conditions.isSusceptibleTo(c, ctl);
    }

    private boolean savesFrom(Cast c, SpellKind.SaveDamage sd, Combatant victim, Damage rolled) {
        if (sd.isFailedByEvery(victim.creatureType())) {
            return false;
        }
        SavingThrow asked = SavingThrow.askedBy(sd, c.self().spellSaveDc())
                .withDamageAtStake(DamageApplier.wouldDeal(victim, damageAfterSave(sd, victim, rolled, false))
                        + LaterDamage.expectedOn(victim, markOf(c, sd), evadesHalf(sd, victim)));
        return savesAgainst(c, victim, asked).success();
    }

    private SaveResult savesAgainst(Cast c, Combatant victim, SavingThrow asked) {
        String label = c.self().id() + ":" + c.spell().id() + ":" + victim.id() + Rolls.SAVE_SUFFIX;
        return rolls.save(label, victim, asked, c.spell().id() + ":" + c.self().id());
    }
}
