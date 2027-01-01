package org.omnomnom.dnd.sim.application.encounter;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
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
 * Hears one fight and adds what became of its turns, and who did what to whom in it, to the sums of its {@link StoryBook}.
 * It takes the rounds, the uses of deeds and the turns somebody took from the events and the rest from what a
 * {@link FightWatch} is told, and passes every event on. Use one per fight.
 */
final class StoryWatch implements FightWatch {

    /** What damage goes by that no deed under way accounts for. */
    static final String UNNAMED = "Other damage";
    private static final String DASH = "Dash";

    /** One creature of the fight. */
    private static final class Seat {
        private final Combatant creature;
        private final String id;
        private final Side side;
        private final StoryBook.Sum sum;
        /** Those of the other side that have hurt it since its previous turn. */
        private final Set<String> hurtBy = new HashSet<>();
        private boolean hasActed;

        Seat(Combatant c, StoryBook.Sum sum) {
            this.creature = c;
            this.id = c.id();
            this.side = c.side();
            this.sum = sum;
        }
    }

    /** Part of the next damage of a deed that is another's: {@code part} in {@code whole} of it. */
    private record Share(String deed, int part, int whole) {}

    /** A deed under way. */
    private static final class Deed {
        private final String by;
        private final String name;
        private Share share;

        Deed(String by, String name) {
            this.by = by;
            this.name = name;
        }
    }

    private final Map<String, Seat> seats = new HashMap<>();
    private final EventSink also;
    private final StoryExchange exchange;
    private final StoryMemory memory;
    /** The deeds under way, the latest first. */
    private final Deque<Deed> underWay = new ArrayDeque<>();
    private final List<StoryCourse.Left> course = new ArrayList<>();
    /** Whose turn has just been lost, until somebody is named who took it. */
    private Seat denied;
    private final Set<StoryBook.Sum> acted = new HashSet<>();
    private final Set<StoryBook.Sum> wentDown = new HashSet<>();
    private final Set<StoryBook.Sum> wentDownEarly = new HashSet<>();
    private int round;
    /** Who is acting in its turn; null between turns and in a turn that nothing is done in. */
    private Seat turn;
    private boolean atFoe;
    private boolean helped;
    private boolean struckBack;

    StoryWatch(List<Combatant> fighters, Function<String, StoryBook.Sum> sumOf, StoryExchange exchange, EventSink also) {
        this.also = also;
        this.exchange = exchange;
        fighters.forEach(c -> seats.put(c.id(), new Seat(c, sumOf.apply(c.id()))));
        this.memory = new StoryMemory(fighters, id -> seats.get(id).sum.node);
    }

    /** What the fight remembers of itself until it is over. */
    StoryMemory memory() {
        return memory;
    }

    /** The fight is over: what each side had left at its start and at the end of each round, the first twelve at most. */
    List<StoryCourse.Left> course() {
        note();
        return course;
    }

    /** What the two sides have left now. */
    private void note() {
        if (course.size() == StoryCourse.LENGTH) {
            return;
        }
        int party = 0;
        int monsters = 0;
        for (Seat seat : seats.values()) {
            if (seat.side == Side.PARTY) {
                party += seat.creature.hp();
            } else {
                monsters += seat.creature.hp();
            }
        }
        course.add(new StoryCourse.Left(party, monsters));
    }

    /** The nodes of which a creature has had a turn to act in. */
    Set<StoryBook.Sum> acted() {
        return acted;
    }

    @Override
    public void accept(CombatEvent event) {
        switch (event) {
            // A round begins where the one before it ends, and the first where the fight starts.
            case CombatEvent.Round(var number) -> {
                round = number;
                note();
            }
            case CombatEvent.ControlDenied(var victim, var source) -> taken(victim, source);
            case CombatEvent.SpellCast cast -> counted(cast.caster(), cast.spell(), cast.slotLevel() > 0);
            case CombatEvent.Dash dash -> counted(dash.id(), DASH, false);
            // What costs nothing is a passive, or what an earlier deed costs somebody later: no use of anything.
            case CombatEvent.AbilityUse use when !CombatEvent.AbilityUse.NO_COST.equals(use.cost()) ->
                counted(use.source(), use.ability(), false);
            default -> {
                // Nothing to count.
            }
        }
        memory.accept(event);
        also.accept(event);
    }

    /** A turn that several hold down is one turn: it goes to the first named, whose hold is the oldest still standing. */
    private void taken(String victim, String source) {
        if (denied != null && denied.id.equals(victim)) {
            exchange.link(seats.get(source).sum.node, denied.sum.node).turnsTaken++;
            denied = null;
        }
    }

    private void counted(String by, String name, boolean big) {
        String node = seats.get(by).sum.node;
        exchange.deed(node, name).uses++;
        if (big) {
            exchange.big(node, name);
        }
    }

    @Override
    public void used(String by, String deed, boolean big) {
        counted(by, deed, big);
        memory.used(by, deed, big);
    }

    @Override
    public void deedBegins(String by, String deed, boolean big) {
        underWay.push(new Deed(by, deed));
        if (big) {
            exchange.big(seats.get(by).sum.node, deed);
        }
        memory.deedBegins(by, deed, big);
    }

    @Override
    public void deedEnds() {
        underWay.pop();
        memory.deedEnds();
    }

    @Override
    public void tookHold(String by, String on) {
        memory.tookHold(by, on);
    }

    @Override
    public void deedShares(String deed, int part, int whole) {
        underWay.element().share = new Share(deed, part, whole);
    }

    @Override
    public void turnCame(String who, TurnFate fate) {
        memory.turnCame(who, fate);
        Seat seat = seats.get(who);
        seat.sum.came++;
        denied = fate == TurnFate.LOST ? seat : null;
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
        memory.turnEnded(who);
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
        memory.aimed(by, at);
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
        memory.aimedAtFoes(by);
        if (isActing(by)) {
            atFoe = true;
        }
    }

    @Override
    public void hurt(String source, String target, int lost, boolean toZero, boolean died) {
        Seat from = seats.get(source);
        Seat to = seats.get(target);
        memory.hurt(source, target, lost, toZero, died);
        to.sum.hpLost += lost;
        linked(from, to, lost, toZero, died);
        named(from, lost);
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

    private void linked(Seat from, Seat to, int lost, boolean toZero, boolean died) {
        if (lost == 0 && !toZero && !died) {
            return;
        }
        StoryExchange.LinkSum link = exchange.link(from.sum.node, to.sum.node);
        link.damage += lost;
        link.toZero += toZero ? 1 : 0;
        link.kills += died ? 1 : 0;
    }

    /** Put what {@code from} has taken from somebody under the deed it is at. */
    private void named(Seat from, int lost) {
        Deed deed = underWay.peek();
        boolean its = deed != null && deed.by.equals(from.id);
        Share share = its ? deed.share : null;
        if (its) {
            deed.share = null;
        }
        if (lost == 0) {
            return;
        }
        int others = 0;
        if (share != null) {
            others = lost * share.part() / share.whole();
            exchange.deed(from.sum.node, share.deed()).damage += others;
        }
        exchange.deed(from.sum.node, its ? deed.name : UNNAMED).damage += lost - others;
    }

    @Override
    public void healed(String healer, String target, int amount, boolean wasDown) {
        memory.healed(healer, target, amount, wasDown);
        if (amount > 0) {
            StoryExchange.LinkSum link = exchange.link(seats.get(healer).sum.node, seats.get(target).sum.node);
            link.healing += amount;
            link.raised += wasDown ? 1 : 0;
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
