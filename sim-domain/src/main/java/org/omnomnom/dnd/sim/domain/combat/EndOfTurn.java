package org.omnomnom.dnd.sim.domain.combat;

import java.util.List;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.grid.Area;
import org.omnomnom.dnd.sim.domain.grid.Cell;

/**
 * What comes to a creature at the end of each of its turns, whether it could act on that turn or not, and what it does to those
 * around it then: first the damage that a spell has still to do to it ({@link LaterDamage}), then its {@link DamageAura}s. It comes
 * after the saves the creature repeats then, and before what lasts until the end of the turn is over.
 */
final class EndOfTurn {

    private final FightContext ctx;
    private final DamageApplier applier;
    private final LaterDamage later;

    EndOfTurn(FightContext ctx, DamageApplier applier, LaterDamage later) {
        this.ctx = ctx;
        this.applier = applier;
        this.later = later;
    }

    /** The turn of {@code c} comes to its end. Nothing burns around one that is down, or out of the fight as stone. */
    void of(Combatant c) {
        later.comesTo(c);
        if (c.isInTheFight()) {
            for (Feature f : c.features()) {
                f.damageAura(c).ifPresent(aura -> burns(c, aura));
            }
        }
    }

    /**
     * Every opponent in the aura takes the damage, which is rolled once for them all, each by its own response to it. So do those
     * that lie in it at 0 Hit Points: like every area it is a failed death save for them, which is in neither figure of the event.
     * The event follows what the damage caused, as with a save action.
     */
    private void burns(Combatant owner, DamageAura aura) {
        List<Combatant> standing = within(owner, aura, ctx.roster().consciousOpponents(owner));
        List<Combatant> fallen = within(owner, aura, ctx.roster().fallenOpponents(owner));
        if (standing.isEmpty() && fallen.isEmpty()) {
            return;
        }
        Damage rolled = Damage.of(aura.type(), aura.damage().roll(ctx.rng().stream(owner.id() + ":" + aura.name() + ":dmg")));
        Dealt total = Dealt.NOTHING;
        for (Combatant c : standing) {
            total = total.plus(applier.deal(owner, c, rolled));
        }
        for (Combatant c : fallen) {
            boolean hasHitPoints = c.isConscious(); // it is of stone
            Dealt dealt = applier.deal(owner, c, rolled);
            total = hasHitPoints ? total.plus(dealt) : total;
        }
        ctx.log(new CombatEvent.AbilityUse(
                owner.id(), aura.name(), CombatEvent.AbilityUse.NO_COST, standing.size(), total.damage(), total.taken()));
    }

    private List<Combatant> within(Combatant owner, DamageAura aura, List<Combatant> opponents) {
        Area area = new Area.Emanation(aura.radiusFt());
        Cell origin = owner.position();
        return opponents.stream().filter(c -> area.covers(origin, origin, c.position(), ctx.grid().cellFt())).toList();
    }
}
