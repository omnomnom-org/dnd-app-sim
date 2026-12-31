package org.omnomnom.dnd.sim.domain.combat;

import java.util.List;
import java.util.Optional;
import java.util.function.ToDoubleFunction;

/**
 * Decides what one creature does on its turn by calling the {@link TurnApi}, and what the options of its legendary actions are worth
 * to it at the end of somebody else's turn. {@link LegendaryActions} takes the option that is worth the most, and none that is worth
 * nothing.
 *
 * <p>A policy that does not say what it thinks of them expects of an option the average damage, as if every attack hit and every
 * save failed; what does something new to a creature without damage is worth less to it than any damage. To one of its own side that is
 * as much harm.
 */
@FunctionalInterface
public interface TurnPolicy {

    /** A policy that ends the turn immediately. */
    TurnPolicy IDLE = api -> {};

    /** Less than any damage, and more than nothing. */
    double LEAST = Double.MIN_VALUE;

    void act(TurnApi api);

    /**
     * What the creature does before it runs from what has frightened it out of its wits ({@link Limits.Compulsion#FLIGHT}): the
     * run is its action and its movement, and only what costs neither may come before it. It does not run when that rids it of
     * the fright. By default nothing.
     */
    default void beforeItRuns(TurnApi api) {}

    /** What the creature expects of this attack at {@code target}, once it is where it can make it. */
    default double worthOf(Outlook outlook, AttackProfile attack, Combatant target) {
        return attack.averageDamageTo(target);
    }

    /**
     * Whom it would make this attack at between the turns of others, in the order in which it would rather attack them. The
     * {@code opponents} come with the nearest first, and by default are kept in that order; somebody left out is not attacked.
     */
    default List<Combatant> inOrder(Outlook outlook, AttackProfile attack, List<Combatant> opponents) {
        return opponents;
    }

    /** Where it would aim this save action from where it stands, and what it expects of that; empty when no aim catches anybody. */
    default Optional<Aim> bestAim(Outlook outlook, SaveAction action) {
        ToDoubleFunction<Combatant> worth = victim -> {
            double damage = action.averageDamageTo(victim);
            boolean somethingNew = action.onFail().stream().anyMatch(rider -> !rider.isNothingNewTo(victim));
            return damage == 0 && somethingNew ? LEAST : damage;
        };
        return Aim.best(outlook, action, worth, worth);
    }

    /** What it expects of casting this spell on itself. */
    default double worthOf(Outlook outlook, SelfSpell spell) {
        return spell.effect().isNothingNewTo(outlook.self()) ? 0 : LEAST;
    }
}
