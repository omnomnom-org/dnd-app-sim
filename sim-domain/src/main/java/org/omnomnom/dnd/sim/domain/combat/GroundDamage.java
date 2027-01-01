package org.omnomnom.dnd.sim.domain.combat;

import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.rng.Rng;

/**
 * What the ground does to whoever travels on it. Each {@link Ground} that hurts takes its damage for every 5 feet a creature
 * moves into or within its area: on a walk, or pushed or pulled there, but not by teleporting. It is ordinary damage of whoever
 * laid the ground, logged under the name of what laid it after the move that brought the creature there.
 */
final class GroundDamage {

    private final FightContext ctx;
    private final DamageApplier applier;

    GroundDamage(FightContext ctx, DamageApplier applier) {
        this.ctx = ctx;
        this.applier = applier;
    }

    /** Whether going onto {@code cell} costs anything. */
    boolean waitsOn(Cell cell) {
        return ctx.grounds().harm().containsKey(cell);
    }

    /** {@code mover} has just come onto the cell it now stands on. */
    void comesOnto(Combatant mover) {
        for (Ground ground : ctx.grounds().hurting(mover.position())) {
            applier.answers().after(() -> hurt(mover, ground));
        }
    }

    private void hurt(Combatant mover, Ground ground) {
        Combatant owner = ctx.roster().find(ground.owner()).orElseThrow();
        Ground.Harm harm = ground.damagePer5Ft();
        boolean up = mover.isConscious();
        Rng dice = ctx.rng().stream(owner.id() + ":" + ground.name() + ":ground");
        int amount = 0;
        for (int roll = 0; roll < Ground.rollsFor(ctx.grid().cellFt()); roll++) {
            amount += harm.dice().roll(dice);
        }
        Damage damage = Damage.of(harm.type(), amount);
        ctx.logTurnCost(owner, mover, ground.name(), up, () -> applier.deal(owner, mover, damage));
    }
}
