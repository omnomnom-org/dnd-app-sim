package org.omnomnom.dnd.sim.domain.combat;

import java.util.EnumSet;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.spell.Spell;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellKind;
import org.omnomnom.dnd.sim.domain.core.DamageType;

/**
 * What a creature does with its Reaction about an attack roll that has hit it. Every attack roll of a fight comes by here,
 * whatever it is made with and on whoever's turn: a weapon's, an opportunity attack's, a legendary attack's, a spell's. The
 * creature is asked twice. Once the roll is known: whether it turns the hit into a miss (Parry, Shield). And once the damage is:
 * whether it takes less of it (Uncanny Dodge, Deflect Attacks).
 *
 * <p>It does so the first time in a round that it helps, and has no Reaction left then: neither for the next hit nor for an
 * opportunity attack, until its own turn starts. That is a choice of this simulator, which has nobody to ask.
 */
final class HitReactions {

    private final FightContext ctx;
    private final Effects effects;

    HitReactions(FightContext ctx, Effects effects) {
        this.ctx = ctx;
        this.effects = effects;
    }

    private boolean canReact(Combatant target) {
        return Conditions.canReact(target) && ctx.reactions().available(target);
    }

    // ---- the hit becomes a miss ----------------------------------------------------------------

    /**
     * The parry that would turn an attack that hits with this total into a miss, if the target has one and its Reaction to spend
     * on it. For a hit that the bonus would not turn it keeps the Reaction. Not to be asked about a d20 in the attacker's critical
     * range, which hits whatever the Armor Class.
     */
    Optional<Parry> parryAgainst(Combatant target, AttackKind kind, int total) {
        if (kind != AttackKind.MELEE || !canReact(target)) {
            return Optional.empty();
        }
        return target.features().stream().map(Feature::parry).flatMap(Optional::stream)
                .filter(p -> total < target.effectiveAc() + p.acBonus())
                .findFirst();
    }

    /**
     * The spell that would turn an attack that hits with this total into a miss, if the target knows one, can cast it now and has a
     * slot for it ({@link #slotFor}). Like a parry, not to be asked about a d20 in the critical range.
     */
    Optional<Spell> wardAgainst(Combatant target, int total) {
        if (!target.canCastSpells() || !canReact(target)) {
            return Optional.empty();
        }
        return target.spells().stream()
                .filter(spell -> spell.kind() instanceof SpellKind.Ward(int acBonus) && total < target.effectiveAc() + acBonus)
                .filter(spell -> !target.handsAreFullFor(spell) && slotFor(target, spell).isPresent())
                .filter(spell -> ctx.ownTurnOf(target).map(TurnResources::sparesASlot).orElse(true))
                .findFirst();
    }

    /**
     * The slot the target puts the ward up from; empty if it has none. A caster that picks its slots by need takes the lowest
     * one there is, as a ward may be cast from any. Another takes one of the spell's own level and keeps a higher one for a spell
     * that does more with it.
     */
    private static OptionalInt slotFor(Combatant target, Spell ward) {
        if (target.picksSlotsByNeed()) {
            return target.availableSlotLevels().stream().mapToInt(Integer::intValue).filter(slot -> slot >= ward.level()).findFirst();
        }
        return target.slotCount(ward.level()) > 0 ? OptionalInt.of(ward.level()) : OptionalInt.empty();
    }

    /** The target casts it. The cast is logged before the attack is. */
    void putUp(Combatant target, Spell ward) {
        int slot = slotFor(target, ward).orElseThrow();
        ctx.reactions().spend(target);
        target.spendSlot(slot);
        ctx.ownTurnOf(target).ifPresent(TurnResources::castLevelledSpellAsReaction);
        if (ward.kind() instanceof SpellKind.Ward(int acBonus)) {
            effects.apply(target, EffectSpec.of(target.id(), ward.name(), Ending.startOfTurnOf(target.id())).withAcBonus(acBonus));
        }
        ctx.log(new CombatEvent.SpellCast(target.id(), ward.name(), slot, 1, 0, 0, 0));
    }

    /** Whether an attack that is no Critical Hit hits with this total: it reaches the Armor Class, and nothing turns it aside. */
    boolean letsThrough(Combatant target, AttackKind kind, int total) {
        return total >= target.effectiveAc() && parryAgainst(target, kind, total).isEmpty() && wardAgainst(target, total).isEmpty();
    }

    // ---- less of the damage --------------------------------------------------------------------

    /**
     * What {@code target} takes of the damage of an attack that hit it, once it has used its Reaction on it if it does. The use is
     * logged before the attack is.
     *
     * <p>The Reaction comes after Resistance and Vulnerability here, and that is not the book's order. Not in the seed; the 2024 rules as
     * remembered: adjustments such as bonuses, penalties and multipliers are applied first, "Resistance is applied second; and
     * Vulnerability is applied third". No creature that has such a Reaction has either, so no fight can tell; the order has to be turned
     * before a Resistance reaches one.
     *
     * @param damage as it came at the target
     * @param dealt what the target's defenses left of that
     */
    int blunted(Combatant target, Combatant attacker, Damage damage, int dealt) {
        if (dealt <= 0 || !canReact(target)) {
            return dealt;
        }
        for (Feature f : target.features()) {
            Optional<Blunting> how = f.bluntsHit(target, attacker, typesOf(damage));
            if (how.isPresent()) {
                ctx.reactions().spend(target);
                ctx.log(CombatEvent.AbilityUse.harmless(target.id(), how.get().name(), CombatEvent.AbilityUse.REACTION));
                return how.get().leaves(dealt, dice -> dice.roll(ctx.rng().stream(target.id() + ":" + f.id())));
            }
        }
        return dealt;
    }

    private static Set<DamageType> typesOf(Damage damage) {
        Set<DamageType> types = EnumSet.noneOf(DamageType.class);
        damage.components().forEach(component -> types.add(component.type()));
        return types;
    }
}
