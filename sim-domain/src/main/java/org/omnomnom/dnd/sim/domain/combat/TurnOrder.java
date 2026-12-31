package org.omnomnom.dnd.sim.domain.combat;

import java.util.List;

/** Whose turn comes when: the initiative order of a fight and whose turn is in progress. */
final class TurnOrder {

    private static final int NEVER = Integer.MAX_VALUE;

    private List<String> ids = List.of();
    private String current;

    /** Initiative has been rolled. */
    void is(List<Combatant> order) {
        ids = order.stream().map(Combatant::id).toList();
    }

    /** The turn of {@code c} starts. */
    void turnOf(Combatant c) {
        current = c.id();
    }

    /** Whether the next turn of {@code first} starts before that of {@code second}. */
    boolean isNextBefore(Combatant first, Combatant second) {
        return turnsUntil(first.id()) < turnsUntil(second.id());
    }

    /** How many turns from now the next turn of that creature starts; a whole round for the creature whose turn this is. */
    private int turnsUntil(String id) {
        int at = ids.indexOf(id);
        int now = ids.indexOf(current);
        if (at < 0 || now < 0) {
            return NEVER;
        }
        return at > now ? at - now : at - now + ids.size();
    }
}
