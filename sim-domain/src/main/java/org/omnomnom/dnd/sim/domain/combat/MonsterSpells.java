package org.omnomnom.dnd.sim.domain.combat;

import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;

/**
 * The spells of monsters that are attacks ({@link AttackProfile.Casting}): each roll is an attack like any other
 * ({@link WeaponAttackResolver}), and all of them together are one cast. Those that force saving throws are save actions
 * ({@link SaveActionResolver}). And those that a monster casts on itself ({@link SelfSpell}). A hero's spells are
 * {@link SpellResolver}'s.
 */
final class MonsterSpells {

    private final FightContext ctx;
    private final WeaponAttackResolver attacks;
    private final SaveActionResolver saveActions;
    private final Riders riders;
    private final Concentration concentration;

    MonsterSpells(
            FightContext ctx, WeaponAttackResolver attacks, SaveActionResolver saveActions, Riders riders, Concentration concentration) {
        this.ctx = ctx;
        this.attacks = attacks;
        this.saveActions = saveActions;
        this.riders = riders;
        this.concentration = concentration;
    }

    /** Cast a spell on itself, which ends what another it concentrated on did, and what lasts only until its next spell. */
    void castOnItself(Combatant self, SelfSpell spell, SaveAction.Cost cost) {
        boolean held = spell.mark().concentration();
        if (held) {
            concentration.beforeAnother(self);
        }
        concentration.afterADeedOf(self);
        riders.impose(self, spell.effect().effect(self, spell.name(), self).ofSpell(held ? self.id() : null));
        if (held) {
            concentration.on(self, spell.name());
        }
        ctx.log(spell.mark().castBy(self, spell.name(), cost, 1, Dealt.NOTHING));
    }

    /**
     * Cast {@code spell} at {@code target}. Its rolls go at the target until it drops, and the rest at whoever is named for
     * them, as those of a hero's spell do ({@link SpellAttacks#make}). What it bursts into comes after its rolls, around the first
     * target. One event tells of the cast, after everything it caused.
     * Damage dealt, or empty, with nothing rolled, spent or logged, when the target cannot be attacked with it.
     *
     * @param thenAt whom the rest of the rolls go at when the target has dropped, the first first
     * @param turn the caster's own turn; null outside it
     */
    OptionalInt cast(
            Combatant self, Combatant target, AttackProfile spell, List<Combatant> thenAt, SaveAction.Cost cost, TurnResources turn) {
        if (!canBeAttacked(self, target, spell)) {
            return OptionalInt.empty();
        }
        Dealt total = Dealt.NOTHING;
        Set<Combatant> hurt = new HashSet<>();
        Optional<Combatant> at = Optional.of(target);
        // A caster that something it set off has struck down casts no more of it.
        for (int roll = 0; roll < spell.casting().rolls() && at.isPresent() && Conditions.canAct(self); roll++) {
            Dealt dealt = attacks.blow(self, at.get(), spell, WeaponAttackResolver.Source.SPELL, turn)
                    .map(WeaponAttackResolver.Blow::dealt).orElse(Dealt.NOTHING);
            total = total.plus(dealt);
            if (dealt.damage() > 0) {
                hurt.add(at.get());
            }
            at = at.filter(Combatant::isInTheFight).or(() -> thenAt.stream().filter(next -> canBeAttacked(self, next, spell)).findFirst());
        }
        if (spell.casting().burst() != null) {
            SaveActionStrike.Toll burst = ctx.under(self.id(), spell.name(), false,
                    () -> saveActions.burst(self, spell.casting().burst(), target.position()));
            total = total.plus(burst.dealt());
            hurt.addAll(burst.hurt());
        }
        ctx.log(spell.casting().mark().castBy(self, spell.name(), cost, hurt.size(), total));
        return OptionalInt.of(total.damage());
    }

    /** Nobody throws a spell at the fallen, at a friend or at whoever has charmed it. */
    private boolean canBeAttacked(Combatant self, Combatant target, AttackProfile spell) {
        return self.mayMake(spell) && target.isInTheFight() && target.side() != self.side() && !self.isCharmedBy(target)
                && !target.isSparedFrom(self, spell)
                && ctx.distanceFt(self, target) <= spell.rangeFt();
    }
}
