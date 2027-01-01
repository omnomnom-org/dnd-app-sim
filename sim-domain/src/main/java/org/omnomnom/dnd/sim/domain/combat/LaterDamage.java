package org.omnomnom.dnd.sim.domain.combat;

import java.util.ArrayList;
import java.util.List;
import org.omnomnom.dnd.sim.domain.core.DamageType;

/**
 * Damage that a spell has still to do to a creature: "and 2d4 Acid damage at the end of its next turn". It comes once, whether or
 * not the creature could act on that turn, also when it lies at 0 Hit Points by then and whatever has become of the caster. That
 * of two casts is dealt twice.
 *
 * <p>Whoever evades an effect takes half of this too when it fails the save, as it does of what comes at once. The seed: "you
 * instead take no damage if you succeed on the saving throw and only half damage if you fail", of an effect with a Dexterity save
 * for half damage, and all of the spell's damage is that effect's.
 */
final class LaterDamage {

    /**
     * @param halved the target evades it
     * @param since the moment of the cast: the end of a turn that was going on then is not the end of the next
     */
    private record Due(Combatant source, Combatant target, String spell, ExtraDamage damage, boolean halved, int since) {

        Damage of(int amount) {
            return halfOf(damage.type(), amount, halved);
        }
    }

    private final FightContext ctx;
    private final DamageApplier applier;
    private final List<Due> due = new ArrayList<>();

    LaterDamage(FightContext ctx, DamageApplier applier) {
        this.ctx = ctx;
        this.applier = applier;
    }

    /**
     * {@code target} was hit by, or failed its save against, a spell with this mark. Nothing happens if it does nothing later.
     *
     * @param evades the target takes half of it
     */
    void after(Combatant source, Combatant target, String spell, SpellMark mark, boolean evades) {
        if (mark.later() != null) {
            due.add(new Due(source, target, spell, mark.later(), evades, ctx.moment()));
        }
    }

    /**
     * What it is expected to come to on a creature that fails its save, after its defenses: all that is known of it at the save.
     *
     * @param mark null for what is no spell
     */
    static int expectedOn(Combatant target, SpellMark mark, boolean evades) {
        if (mark == null || mark.later() == null) {
            return 0;
        }
        return DamageApplier.wouldDeal(target, halfOf(mark.later().type(), (int) mark.later().damage().mean(), evades));
    }

    private static Damage halfOf(DamageType type, int amount, boolean halved) {
        Damage all = Damage.of(type, amount);
        return halved ? all.halved() : all;
    }

    /** The same for an attack that hit, which does nothing later unless it is a spell. */
    void afterAHit(Combatant source, Combatant target, AttackProfile attack) {
        if (attack.isASpell()) {
            after(source, target, attack.name(), attack.casting().mark(), false);
        }
    }

    /**
     * {@code bearer} has failed a repeated save that costs it damage ({@link RepeatSave#onFailure}). It is logged as what is dealt
     * later is, after the save.
     */
    void failedRepeat(Combatant bearer, EffectSpec effect) {
        RepeatSave.Toll toll = effect.repeatSave().onFailure();
        Combatant source = ctx.roster().find(effect.source()).orElseThrow();
        boolean up = bearer.isConscious();
        int amount = toll.dice().roll(ctx.rng().stream(source.id() + ":" + effect.name() + ":repeat:" + bearer.id()));
        applier.answers().after(() -> ctx.logTurnCost(
                source, bearer, effect.name(), up, () -> applier.deal(source, bearer, Damage.of(toll.type(), amount))));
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
                applier.answers().after(() -> ctx.logTurnCost(
                        now.source(), c, now.spell(), up, () -> applier.deal(now.source(), c, now.of(amount))));
            }
        }
    }
}
