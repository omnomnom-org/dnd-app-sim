package org.omnomnom.dnd.sim.domain.combat;

/**
 * When an effect on a creature ends if nothing else ends it before: a save it repeats, an escape, standing up, damage,
 * the end of a caster's concentration.
 */
public sealed interface Ending {

    /** It lasts until something ends it. Also the ending of an effect whose text gives it ten minutes or more. */
    Ending OPEN = new Open();

    /** At the end of the turn in progress, whoever's it is ("before the end of this turn"). */
    Ending END_OF_THIS_TURN = new EndOfThisTurn();

    /** The start or the end of a creature's turn. */
    enum Edge {
        START,
        END
    }

    /**
     * After a number of the bearer's own turns, counted at the end of each. A minute is ten.
     *
     * @param count how many turns of the bearer end before it does
     */
    record Rounds(int count) implements Ending {}

    /**
     * When the turn of one creature next starts, or next ends ("until the start of the wyvern's next turn", "until the
     * end of its next turn"). That moment comes whether or not the creature can act on the turn, and also when it is
     * dead: its place in the order still comes round. An effect applied during the anchor's own turn that lasts to the
     * end of its next turn is not over with the turn in progress.
     *
     * @param anchor the id of the creature whose turn is waited for
     */
    record TurnOf(String anchor, Edge edge) implements Ending {}

    /** See {@link #END_OF_THIS_TURN}. */
    record EndOfThisTurn() implements Ending {}

    /** See {@link #OPEN}. */
    record Open() implements Ending {}

    /** "Until the start of" that creature's "next turn". */
    static Ending startOfTurnOf(String creature) {
        return new TurnOf(creature, Edge.START);
    }

    /** "Until the end of" that creature's "next turn". */
    static Ending endOfTurnOf(String creature) {
        return new TurnOf(creature, Edge.END);
    }
}
