package org.omnomnom.dnd.sim.application.encounter;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.Conditions;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.event.FightWatch;

/** Hears one fight and remembers it turn by turn, to be told as a {@link ToldFight}. Use one per fight. */
final class ToldFightWatch implements FightWatch {

    /** One turn while it is being put together. */
    private static final class TurnNote {
        private final String id;
        private final List<ToldDeeds.Note> deeds = new ArrayList<>(2);
        private final TurnAim aim = new TurnAim();
        /** What the turn is as long as the creature does not act in it; null for one it acts in. */
        private ToldFight.TurnKind idle;
        private boolean over;
        private boolean died;
        private ToldFight.LostTo lostTo;

        private TurnNote(String id) {
            this.id = id;
        }

        private ToldFight.TurnKind kind() {
            if (idle != null) {
                return idle;
            }
            if (aim.atFoe()) {
                return ToldFight.TurnKind.ATTACKED;
            }
            return aim.helped() ? ToldFight.TurnKind.HELPED_ONLY : ToldFight.TurnKind.OTHER;
        }

        private ToldFight.Turn told() {
            return new ToldFight.Turn(id, kind(), lostTo, died, deeds.stream()
                    .filter(ToldDeeds.Note::tells)
                    .map(deed -> deed.told(idle == null && deed.by().equals(id)))
                    .toList());
        }
    }

    private record RoundNote(
            int number, List<TurnNote> turns, Map<String, Integer> hpAtEnd, Map<String, ToldFight.State> stateAtEnd) {}

    private final Map<String, Combatant> fighters = new LinkedHashMap<>();
    private final ToldDeeds deeds = new ToldDeeds();
    private final ToldHolds holds = new ToldHolds();
    private final List<String> order = new ArrayList<>();
    private final List<RoundNote> rounds = new ArrayList<>();
    private List<TurnNote> turns = new ArrayList<>();
    private TurnNote turn;
    private int round;
    /** Whether the last event was a death saving throw rolled: a death that follows is of it. */
    private boolean rolledASave;

    ToldFightWatch(List<Combatant> combatants) {
        combatants.forEach(c -> fighters.put(c.id(), c));
    }

    @Override
    public void accept(CombatEvent event) {
        boolean ofTheRoll = rolledASave;
        rolledASave = false;
        switch (event) {
            case CombatEvent.Initiative(var entries) -> entries.forEach(entry -> order.add(entry.id()));
            case CombatEvent.Round(var number) -> {
                closeRound();
                round = number;
            }
            case CombatEvent.ControlDenied(var victim, var source) -> denied(victim, source);
            case CombatEvent.ConditionChange change -> changed(change);
            case CombatEvent.SpellCast cast ->
                deeds.used(cast.caster(), cast.spell(), CombatEvent.AbilityUse.REACTION.equals(cast.cost()));
            case CombatEvent.Dash dash -> deeds.used(dash.id(), StoryWatch.DASH, false);
            // What costs nothing is a passive, or what an earlier deed costs somebody later: no use of anything.
            case CombatEvent.AbilityUse use when !CombatEvent.AbilityUse.NO_COST.equals(use.cost()) ->
                deeds.used(use.source(), use.ability(), CombatEvent.AbilityUse.REACTION.equals(use.cost()));
            case CombatEvent.AbilityUse use -> deeds.over(use.source(), use.ability());
            case CombatEvent.CaughtFriends caught -> deeds.over(caught.source(), caught.what());
            case CombatEvent.DeathSave save when save.cause() == null -> rolledASave = true;
            case CombatEvent.DeathSave save -> deeds.failedSave();
            case CombatEvent.Death death when ofTheRoll -> turn.died = true;
            default -> {
                // No deed and no turn.
            }
        }
    }

    /**
     * The fight as a person can be told it, once it is over.
     *
     * @param creatureOf who each id of the fight is
     */
    ToldFight told(FightPick pick, int roundCount, ToldFight.Outcome outcome, Function<Combatant, ToldFight.Creature> creatureOf) {
        closeRound();
        Map<String, ToldFight.Creature> creatures = new LinkedHashMap<>();
        Map<String, Integer> maxHp = new LinkedHashMap<>();
        for (String id : order) {
            Combatant c = fighters.get(id);
            creatures.put(id, creatureOf.apply(c));
            maxHp.put(id, c.maxHp());
        }
        List<ToldFight.Round> told = rounds.stream()
                .map(r -> new ToldFight.Round(
                        r.number(), r.turns().stream().map(TurnNote::told).toList(), r.hpAtEnd(), r.stateAtEnd()))
                .toList();
        return new ToldFight(pick.seed(), pick.run(), outcome.winner(), roundCount, outcome.ending(), List.copyOf(order),
                Collections.unmodifiableMap(creatures), Collections.unmodifiableMap(maxHp), told);
    }

    private void closeRound() {
        if (round == 0) {
            return;
        }
        Map<String, Integer> hp = new LinkedHashMap<>();
        Map<String, ToldFight.State> state = new LinkedHashMap<>();
        for (String id : order) {
            Combatant c = fighters.get(id);
            hp.put(id, c.hp());
            state.put(id, stateOf(c));
        }
        rounds.add(new RoundNote(round, turns, Collections.unmodifiableMap(hp), Collections.unmodifiableMap(state)));
        turns = new ArrayList<>();
        round = 0;
    }

    private static ToldFight.State stateOf(Combatant c) {
        if (c.dead()) {
            return ToldFight.State.DEAD;
        }
        return c.hp() > 0 ? ToldFight.State.UP : ToldFight.State.DOWN;
    }

    private void changed(CombatEvent.ConditionChange change) {
        if (change.applied()) {
            holds.gained(change);
            deeds.held(change.source(), change.target(), change.condition(), ToldHolds.shown(change.cause()));
        } else {
            holds.lost(change);
        }
    }

    /** A turn that several hold down is one turn: it goes to the first named, as in the sums of a story. */
    private void denied(String victim, String source) {
        if (turn != null && turn.id.equals(victim) && turn.idle == ToldFight.TurnKind.LOST && turn.lostTo == null) {
            // The engine still has the effect, also where it brought no condition for the log to tell of, as of a command.
            turn.lostTo = new ToldFight.LostTo(source, ToldHolds.shown(fighters.get(victim).turnTakenBy(source).orElse(null)));
        }
    }

    @Override
    public void turnAhead(String who) {
        turn = new TurnNote(who);
        turns.add(turn);
        deeds.into(turn.deeds);
    }

    @Override
    public void turnCame(String who, TurnFate fate) {
        turn.idle = switch (fate) {
            case DEAD -> ToldFight.TurnKind.DEAD;
            case LOST -> ToldFight.TurnKind.LOST;
            case DOWN -> ToldFight.TurnKind.DOWN;
            case ACTS -> null;
        };
    }

    @Override
    public void turnEnded(String who) {
        turn.over = true;
        deeds.turnOver();
        // A turn that a companion's spell takes has no ControlDenied: what holds the creature says who it was.
        if (turn.idle == ToldFight.TurnKind.LOST && turn.lostTo == null) {
            turn.lostTo = holds.incapacitating(who, Conditions.INCAPACITATING);
        }
    }

    /** Whether the turn under way is {@code who}'s and not yet over: what else is aimed does not make the turn. */
    private boolean isOwnTurn(String who) {
        return turn != null && !turn.over && turn.id.equals(who);
    }

    @Override
    public void aimed(String by, String at) {
        if (isOwnTurn(by)) {
            turn.aim.at(fighters.get(at).side() != fighters.get(by).side(), !by.equals(at));
        }
    }

    @Override
    public void aimedAtFoes(String by) {
        if (isOwnTurn(by)) {
            turn.aim.atFoes();
        }
    }

    @Override
    public void reacted(String who) {
        deeds.reacted(who);
    }

    @Override
    public void deedBegins(String by, String deed, boolean big) {
        deeds.begins(by, deed);
    }

    @Override
    public void deedEnds() {
        deeds.ends();
    }

    @Override
    public void used(String by, String deed, boolean big) {
        deeds.used(by, deed, false);
    }

    @Override
    public void missed(String by, String on) {
        deeds.missed(by, on);
    }

    @Override
    public void saved(String by, String on) {
        deeds.saved(by, on);
    }

    @Override
    public void hurt(String source, String target, int lost, boolean toZero, boolean died) {
        deeds.hurt(source, target, lost, toZero, died);
    }

    @Override
    public void restored(String who, String cause, int amount, boolean wasDown) {
        if (amount > 0) {
            deeds.restored(who, cause, amount, wasDown);
        }
    }

    @Override
    public void healed(String healer, String target, int amount, boolean wasDown) {
        if (amount > 0) {
            deeds.healed(healer, target, amount, wasDown);
        }
    }
}
