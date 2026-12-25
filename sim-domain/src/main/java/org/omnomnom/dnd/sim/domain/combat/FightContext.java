package org.omnomnom.dnd.sim.domain.combat;

import java.util.List;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.event.EventSink;
import org.omnomnom.dnd.sim.domain.grid.Grid;
import org.omnomnom.dnd.sim.domain.grid.GridMath;
import org.omnomnom.dnd.sim.domain.rng.LabeledRandom;

/**
 * What every part of one fight shares: the grid, the combatants, the seeded random source, the event sink and the
 * reactions, plus the counters that span the whole fight. Like {@link Encounter}, it is single-use and not thread-safe.
 */
final class FightContext {

    private final Grid grid;
    private final Roster roster;
    private final LabeledRandom rng;
    private final EventSink sink;
    private final Reactions reactions = new Reactions();
    private final TurnOrder turns = new TurnOrder();
    /** Monotonic counter so each concentration save draws a distinct stream value. */
    private int concentrationSeq;
    /** See {@link #moment}. */
    private int moment;
    private int round;

    FightContext(Grid grid, List<Combatant> combatants, LabeledRandom rng, EventSink sink) {
        this.grid = grid;
        this.roster = new Roster(combatants, grid.cellFt());
        this.rng = rng;
        this.sink = sink;
    }

    Grid grid() {
        return grid;
    }

    Roster roster() {
        return roster;
    }

    LabeledRandom rng() {
        return rng;
    }

    /** Who still has a reaction this round. */
    Reactions reactions() {
        return reactions;
    }

    /** Whose turn comes when. */
    TurnOrder turns() {
        return turns;
    }

    /** Whether the next turn of {@code first} starts before that of {@code second}. */
    boolean actsBefore(Combatant first, Combatant second) {
        return turns.isNextBefore(first, second);
    }

    void log(CombatEvent event) {
        sink.accept(event);
    }

    int distanceFt(Combatant a, Combatant b) {
        return GridMath.distanceFt(a.position(), b.position(), grid.cellFt());
    }

    /** The next concentration-save sequence number; the first call returns 0. */
    int nextConcentrationSeq() {
        return concentrationSeq++;
    }

    /** The round of the fight, from 1; 0 before the first. */
    int round() {
        return round;
    }

    /** A round starts. Returns its number. */
    int nextRound() {
        return ++round;
    }

    /**
     * Which stretch of the fight this is: every turn begins one, which goes on to the start of the next. It tells an
     * effect applied during the turn in progress from one that was there before.
     */
    int moment() {
        return moment;
    }

    /** The turn of {@code c} starts. */
    void nextTurn(Combatant c) {
        turns.turnOf(c);
        moment++;
    }
}
