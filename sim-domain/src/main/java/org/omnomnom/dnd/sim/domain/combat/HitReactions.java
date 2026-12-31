package org.omnomnom.dnd.sim.domain.combat;

import java.util.EnumSet;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.stream.Stream;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.spell.Spell;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellKind;
import org.omnomnom.dnd.sim.domain.core.DamageType;

/**
 * What a creature does with its Reaction about damage that is on its way, above all about an attack roll that has hit it. Every attack roll of a fight comes by here,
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
        return wardsAtHand(target)
                .filter(spell -> spell.kind() instanceof SpellKind.Ward(int acBonus) && total < target.effectiveAc() + acBonus)
                .filter(spell -> ctx.ownTurnOf(target).map(TurnResources::sparesASlot).orElse(true))
                .findFirst();
    }

    /** Whether the creature can still put up a ward with a Reaction: it may cast and has one with a slot and a hand for it. */
    static boolean hasAWardAtHand(Combatant creature) {
        return creature.canCastSpells() && wardsAtHand(creature).findAny().isPresent();
    }

    private static Stream<Spell> wardsAtHand(Combatant target) {
        return target.spells().stream()
                .filter(spell -> spell.kind() instanceof SpellKind.Ward)
                .filter(spell -> !target.handsAreFullFor(spell) && slotFor(target, spell).isPresent());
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
     * How much of the damage of an attack that hit it {@code target} takes off with its Reaction, if it uses it; 0 otherwise.
     * The use is logged before the attack is. What is taken off comes off before Resistance and Vulnerability: the SRD applies
     * adjustments first and Resistance second.
     *
     * @param damage as it came at the target
     * @param hit the part of that which its defenses do not stop altogether
     * @param left what its defenses would leave of the whole: a Reaction is offered only when that is something
     */
    int blunted(Combatant target, Combatant attacker, Damage damage, int hit, int left) {
        if (left <= 0 || !canReact(target)) {
            return 0;
        }
        for (Feature f : target.features()) {
            Optional<Blunting> how = f.bluntsHit(target, attacker, typesOf(damage));
            if (how.isPresent()) {
                return takenOff(target, f, how.get(), hit);
            }
        }
        return lessened(target, attacker, damage, hit, left);
    }

    /**
     * The same for any damage at all, by what a creature has for that ({@link Feature#bluntsDamage}); of a hit it is asked
     * when nothing that is for hits alone has answered, which costs no use of a day.
     */
    int lessened(Combatant target, Combatant source, Damage damage, int hit, int left) {
        if (left <= 0 || !canReact(target)) {
            return 0;
        }
        for (Feature f : target.features()) {
            Optional<Blunting> how = f.bluntsDamage(target, source, typesOf(damage), left);
            if (how.isPresent()) {
                return takenOff(target, f, how.get(), hit);
            }
        }
        return 0;
    }

    private int takenOff(Combatant target, Feature f, Blunting how, int hit) {
        ctx.reactions().spend(target);
        ctx.log(CombatEvent.AbilityUse.harmless(target.id(), how.name(), CombatEvent.AbilityUse.REACTION));
        return hit - how.leaves(hit, dice -> dice.roll(ctx.rng().stream(target.id() + ":" + f.id())));
    }

    private static Set<DamageType> typesOf(Damage damage) {
        Set<DamageType> types = EnumSet.noneOf(DamageType.class);
        damage.components().forEach(component -> types.add(component.type()));
        return types;
    }
}
