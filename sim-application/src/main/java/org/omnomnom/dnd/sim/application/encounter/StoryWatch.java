package org.omnomnom.dnd.sim.application.encounter;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.event.EventSink;
import org.omnomnom.dnd.sim.domain.combat.event.FightWatch;
import org.omnomnom.dnd.sim.domain.core.Side;

/**
 * Hears one fight and adds what became of its turns to the sums of its {@link StoryBook}. It takes the rounds from the
 * events and the rest from what a {@link FightWatch} is told, and passes every event on. Use one per fight.
 */
final class StoryWatch implements FightWatch {

    /** One creature of the fight. */
    private static final class Seat {
        private final String id;
        private final Side side;
        private final StoryBook.Sum sum;
        /** Those of the other side that have hurt it since its previous turn. */
        private final Set<String> hurtBy = new HashSet<>();
        private boolean hasActed;

        Seat(Combatant c, StoryBook.Sum sum) {
            this.id = c.id();
            this.side = c.side();
            this.sum = sum;
        }
    }

    private final Map<String, Seat> seats = new HashMap<>();
    private final EventSink also;
    private final Set<StoryBook.Sum> acted = new HashSet<>();
    private final Set<StoryBook.Sum> wentDown = new HashSet<>();
    private final Set<StoryBook.Sum> wentDownEarly = new HashSet<>();
    private int round;
    /** Who is acting in its turn; null between turns and in a turn that nothing is done in. */
    private Seat turn;
    private boolean atFoe;
    private boolean helped;
    private boolean struckBack;

    StoryWatch(List<Combatant> fighters, Function<String, StoryBook.Sum> sumOf, EventSink also) {
        this.also = also;
        fighters.forEach(c -> seats.put(c.id(), new Seat(c, sumOf.apply(c.id()))));
    }

    /** The nodes of which a creature has had a turn to act in. */
    Set<StoryBook.Sum> acted() {
        return acted;
    }

    @Override
    public void accept(CombatEvent event) {
        if (event instanceof CombatEvent.Round(var number)) {
            round = number;
        }
        also.accept(event);
    }

    @Override
    public void turnCame(String who, TurnFate fate) {
        Seat seat = seats.get(who);
        seat.sum.came++;
        switch (fate) {
            case DEAD -> seat.sum.dead++;
            case LOST -> seat.sum.lost++;
            case DOWN -> seat.sum.down++;
            case ACTS -> begin(seat);
        }
        if (fate != TurnFate.ACTS) {
            seat.hurtBy.clear();
        }
    }

    private void begin(Seat seat) {
        seat.sum.acted++;
        seat.hasActed = true;
        acted.add(seat.sum);
        turn = seat;
        atFoe = false;
        helped = false;
        struckBack = false;
    }

    @Override
    public void turnEnded(String who) {
        if (turn == null) {
            return;
        }
        if (atFoe) {
            turn.sum.attacked++;
        } else if (helped) {
            turn.sum.helpedOnly++;
        } else {
            turn.sum.other++;
        }
        if (helped) {
            turn.sum.helped++;
        }
        if (atFoe && struckBack) {
            turn.sum.struckBack++;
        }
        turn.hurtBy.clear();
        turn = null;
    }

    private boolean isActing(String who) {
        return turn != null && turn.id.equals(who);
    }

    @Override
    public void aimed(String by, String at) {
        if (!isActing(by)) {
            return;
        }
        if (seats.get(at).side != turn.side) {
            atFoe = true;
        } else if (!by.equals(at)) {
            helped = true;
        }
    }

    @Override
    public void aimedAtFoes(String by) {
        if (isActing(by)) {
            atFoe = true;
        }
    }

    @Override
    public void hurt(String source, String target, int lost, boolean toZero, boolean died) {
        Seat from = seats.get(source);
        Seat to = seats.get(target);
        to.sum.hpLost += lost;
        boolean foes = from.side != to.side;
        if (foes && lost > 0) {
            to.hurtBy.add(source);
            if (isActing(source) && turn.hurtBy.contains(target)) {
                struckBack = true;
            }
        }
        if (toZero) {
            fell(to);
            if (foes) {
                from.sum.broughtDown++;
            }
        }
    }

    private void fell(Seat seat) {
        seat.sum.fallen++;
        if (wentDown.add(seat.sum)) {
            seat.sum.wentDownFights++;
            seat.sum.firstDownRoundSum += round;
        }
        if (!seat.hasActed && wentDownEarly.add(seat.sum)) {
            seat.sum.downBeforeFirstTurnFights++;
        }
    }
}
