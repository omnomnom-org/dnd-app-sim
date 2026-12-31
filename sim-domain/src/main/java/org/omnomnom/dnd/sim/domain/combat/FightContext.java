package org.omnomnom.dnd.sim.domain.combat;

import java.util.List;
import java.util.Optional;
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

    private final Grounds grounds;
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
    /** Whose turn is in progress; null between turns. */
    private Combatant acting;
    private TurnResources turn;

    FightContext(Grid grid, List<Combatant> combatants, LabeledRandom rng, EventSink sink) {
        this.grounds = new Grounds(grid, sink);
        this.roster = new Roster(combatants, grid.cellFt());
        this.rng = rng;
        this.sink = sink;
        combatants.forEach(c -> c.entersTheFight(condition -> roster.wards(c, condition)));
    }

    /** The map with whatever ground has been laid on it. */
    Grid grid() {
        return grounds.grid();
    }

    /** What has been laid on the map. */
    Grounds grounds() {
        return grounds;
    }

    /** Lift what {@code owner} has laid and is good for no longer, as its turn starts. Returns whether anything was lifted. */
    boolean liftSpentGround(String owner) {
        return grounds.liftSpent(owner, round);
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

    /** Log that {@code who} has spent its action on a Dash. */
    void logDashOf(Combatant who) {
        log(new CombatEvent.Dash(who.id()));
    }

    /** Log that {@code who} has spent its action on something of this name that hurts nobody. */
    void logActionOf(Combatant who, String name) {
        log(CombatEvent.AbilityUse.harmless(who.id(), name, SaveAction.Cost.ACTION.code()));
    }

    /**
     * Log what something that {@code source} did earlier costs {@code bearer} now, at its turn or as it moves, under the name of the attack, action or
     * spell it came with. What it costs one of its own side, the source itself among them, is no success of the source's.
     *
     * @param up whether the bearer had Hit Points to lose; what one at 0 takes is a failed death save, and in no figure
     */
    void logTurnCost(Combatant source, Combatant bearer, String name, boolean up, Dealt dealt) {
        Dealt felt = up ? dealt : Dealt.NOTHING;
        if (source.side() == bearer.side()) {
            log(new CombatEvent.CaughtFriends(source.id(), name, 1, felt.damage(), felt.taken()));
        } else {
            log(new CombatEvent.AbilityUse(source.id(), name, CombatEvent.AbilityUse.NO_COST, up ? 1 : 0, felt.damage(), felt.taken()));
        }
    }

    int distanceFt(Combatant a, Combatant b) {
        return GridMath.distanceFt(a.position(), b.position(), grid().cellFt());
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

    /** The turn of {@code c} is in progress, with this left to spend. */
    void turnBegins(Combatant c, TurnResources resources) {
        this.acting = c;
        this.turn = resources;
    }

    /** What the creature acting is done with: what happens from here to the next turn happens on nobody's. */
    void turnIsDone() {
        this.acting = null;
        this.turn = null;
    }

    /** What {@code c} has left of its own turn; empty when that is not in progress. */
    Optional<TurnResources> ownTurnOf(Combatant c) {
        return c == acting ? Optional.of(turn) : Optional.empty();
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
