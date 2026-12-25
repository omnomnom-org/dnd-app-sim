package org.omnomnom.dnd.sim.domain.combat;

import java.util.List;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;

/**
 * What comes to a creature at the start of its turn by somebody else's doing. It comes after what ends then
 * ({@link Effects#turnStarts}) and before everything else of the turn: a death save, Regeneration, whatever the creature does.
 * First comes what the effects on it cost it, then the auras it stands in.
 */
final class StartOfTurn {

    private final FightContext ctx;
    private final DamageApplier applier;
    private final SaveActionResolver saveActions;

    StartOfTurn(FightContext ctx, DamageApplier applier, SaveActionResolver saveActions) {
        this.ctx = ctx;
        this.applier = applier;
        this.saveActions = saveActions;
    }

    /** The turn of {@code c}, which is not dead, has begun. */
    void comesTo(Combatant c) {
        for (EffectSpec effect : List.copyOf(c.effects().ongoing())) {
            if (!c.dead()) {
                costs(c, effect);
            }
        }
        if (!c.dead()) {
            saveActions.aurasAtTheStartOfTheTurnOf(c);
        }
    }

    /**
     * What an effect costs {@code bearer} at the start of each of its turns. It is logged, like the damage of a save action, after
     * all it caused, as a use of the attack or action it came with. Damage is a failed death save for a creature at 0 Hit
     * Points, which is in neither figure of the event; one that would lose Hit Points has none to lose.
     */
    private void costs(Combatant bearer, EffectSpec effect) {
        Limits.Ongoing ongoing = effect.limits().ongoing();
        boolean up = bearer.isConscious();
        if (!up && ongoing.type() == null) {
            return;
        }
        Combatant source = ctx.roster().find(effect.source()).orElse(bearer);
        int amount = ongoing.dice().roll(ctx.rng().stream(source.id() + ":" + effect.name() + ":ongoing:" + bearer.id()));
        Dealt dealt = ongoing.type() == null
                ? applier.drain(source, bearer, amount)
                : applier.deal(source, bearer, Damage.of(ongoing.type(), amount));
        Dealt felt = up ? dealt : Dealt.NOTHING;
        ctx.log(new CombatEvent.AbilityUse(
                source.id(), effect.name(), CombatEvent.AbilityUse.NO_COST, up ? 1 : 0, felt.damage(), felt.taken()));
    }
}
