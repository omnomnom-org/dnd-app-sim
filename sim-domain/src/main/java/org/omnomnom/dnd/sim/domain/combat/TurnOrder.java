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

    /**
     * Whether what lasts until {@code ending} is certain to be over by the time {@code bearer}, whose turn this is not, can next
     * act: what ends with the start of its own turn is. Rounds are counted at the end of the bearer's turns, so they never are.
     *
     * @param sinceThisTurn it came during the turn in progress, and so does not end with it when it lasts to the end of a "next turn"
     */
    boolean isOverBeforeTheTurnOf(Combatant bearer, Ending ending, boolean sinceThisTurn) {
        return switch (ending) {
            case Ending.EndOfThisTurn now -> true;
            case Ending.TurnOf(String anchor, Ending.Edge edge) when edge == Ending.Edge.START ->
                    anchor.equals(bearer.id()) || turnsUntil(anchor) < turnsUntil(bearer.id());
            case Ending.TurnOf(String anchor, Ending.Edge edge) ->
                    anchor.equals(current) && !sinceThisTurn || turnsUntil(anchor) < turnsUntil(bearer.id());
            case Ending.Rounds rounds -> false;
            case Ending.Open open -> false;
        };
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
