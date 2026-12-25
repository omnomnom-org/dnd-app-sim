package org.omnomnom.dnd.sim.domain.combat;

import java.util.ArrayList;
import java.util.List;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;

/**
 * Damage that a spell has still to do to a creature: "and 2d4 Acid damage at the end of its next turn". It comes once, whether or
 * not the creature could act on that turn, also when it lies at 0 Hit Points by then and whatever has become of the caster. That
 * of two casts is dealt twice.
 */
final class LaterDamage {

    /** @param since the moment of the cast: the end of a turn that was going on then is not the end of the next */
    private record Due(Combatant source, Combatant target, String spell, ExtraDamage damage, int since) {}

    private final FightContext ctx;
    private final DamageApplier applier;
    private final List<Due> due = new ArrayList<>();

    LaterDamage(FightContext ctx, DamageApplier applier) {
        this.ctx = ctx;
        this.applier = applier;
    }

    /** {@code target} was hit by, or failed its save against, a spell with this mark. Nothing happens if it does nothing later. */
    void after(Combatant source, Combatant target, String spell, SpellMark mark) {
        if (mark.later() != null) {
            due.add(new Due(source, target, spell, mark.later(), ctx.moment()));
        }
    }

    /** The same for an attack that hit, which does nothing later unless it is a spell. */
    void afterAHit(Combatant source, Combatant target, AttackProfile attack) {
        if (attack.isASpell()) {
            after(source, target, attack.name(), attack.casting().mark());
        }
    }

    /**
     * The turn of {@code c} comes to its end. The damage is logged as what an effect costs a creature at the start of its turn is
     * ({@link StartOfTurn}): after all it caused, with a creature at 0 Hit Points, for which it is a failed death save, in neither figure.
     */
    void comesTo(Combatant c) {
        for (Due now : due.stream().filter(d -> d.target() == c && d.since() != ctx.moment()).toList()) {
            due.remove(now);
            if (!c.dead()) {
                boolean up = c.isConscious();
                int amount = now.damage().damage().roll(ctx.rng().stream(now.source().id() + ":" + now.spell() + ":later:" + c.id()));
                Dealt dealt = applier.deal(now.source(), c, Damage.of(now.damage().type(), amount));
                Dealt felt = up ? dealt : Dealt.NOTHING;
                ctx.log(new CombatEvent.AbilityUse(
                        now.source().id(), now.spell(), CombatEvent.AbilityUse.NO_COST, up ? 1 : 0, felt.damage(), felt.taken()));
            }
        }
    }
}
