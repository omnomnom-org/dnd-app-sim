package org.omnomnom.dnd.sim.domain.ai;

import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.Outlook;

/**
 * What it costs to catch somebody of one's own side in an area, on the measure of what the area is worth against an opponent. The
 * damage and the turns denied count as much as an opponent's. Those end at the Hit Points that a creature has left, by which a
 * friend with four of them would be cheap to burn: so one that the damage would drop loses its next turns as well. That, and what
 * a failed death save is worth, is a choice of the simulator and no rule.
 */
final class OwnSide {

    /** What no gain outweighs: an effect that would keep its own caster from acting. */
    static final double NEVER = Double.POSITIVE_INFINITY;

    /** Three failed death saves are a death. */
    private static final int DEATH_SAVES = 3;

    private OwnSide() {}

    /**
     * What an area does to somebody: the damage a failed save costs on average, what a successful one still does, and the chance of
     * failing. Damage of a type that it is immune to is none and, as for an opponent, any other is all of it, whatever Resistance or
     * Vulnerability it has to that.
     */
    record Blow(double failed, double saved, double fails) {}

    /**
     * The harm of an area to {@code friend}.
     *
     * @param worth what it would be worth to do this to an opponent like it
     */
    static double harm(Outlook outlook, Combatant friend, double worth, Blow blow) {
        if (blow.failed() <= 0) {
            return worth;
        }
        if (friend.isDying()) {
            return nextTurns(outlook, friend) / DEATH_SAVES;
        }
        double chance = chanceToDrop(friend.hp() + friend.tempHp(), blow);
        return chance > 0 && friend.isInTheFight() ? worth + chance * nextTurns(outlook, friend) : worth;
    }

    private static double chanceToDrop(int left, Blow blow) {
        if (blow.failed() < left) {
            return 0;
        }
        return blow.saved() >= left ? 1 : blow.fails();
    }

    private static double nextTurns(Outlook outlook, Combatant friend) {
        return TacticalPolicy.worthOfATurn(outlook, friend) * TacticalPolicy.ROUNDS_DENIED;
    }
}
