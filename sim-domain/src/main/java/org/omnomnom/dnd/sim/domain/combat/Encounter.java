package org.omnomnom.dnd.sim.domain.combat;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.event.EventSink;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.grid.Grid;
import org.omnomnom.dnd.sim.domain.rng.LabeledRandom;

/**
 * The initiative order and turn loop that drives a fight round by round (SRD "The Order of Combat"). It handles
 * initiative, per-turn resources (action, bonus action, movement), movement cell by cell with opportunity attacks,
 * one reaction a round for each creature, weapon attacks wired to condition-derived advantage, spellcasting, death
 * saves, legendary actions, and win detection. No two creatures that are not dead ever share a cell.
 *
 * <p>What a creature does on its turn is an injected {@link TurnPolicy}, acting through a restricted
 * {@link TurnApi} that enforces the action economy. Fights are deterministic under a seed: every random draw comes
 * from a stream labeled by combatant, spell and target ids (never by draw order), exactly as in the TypeScript
 * engine, so two runs produce identical event logs.
 *
 * <p>An encounter is single-use and <strong>not thread-safe</strong>: create one per simulated fight.
 */
public final class Encounter {

    /** Default round cap for {@link #run()}. */
    public static final int DEFAULT_MAX_ROUNDS = 100;

    private final List<Combatant> combatants;
    private final FightContext ctx;
    private final Resolvers resolvers;
    private final LegendaryActions legendary;
    private final Function<Combatant, TurnPolicy> policyFor;
    private int round;
    private List<Combatant> order = List.of();

    private Encounter(Builder b) {
        this.combatants = new ArrayList<>(b.combatants);
        requireACellEach(b.grid, combatants);
        this.ctx = new FightContext(b.grid, combatants, b.rng, b.sink);
        this.resolvers = Resolvers.create(ctx);
        this.policyFor = b.policyFor;
        this.legendary = new LegendaryActions(ctx, resolvers, policyFor);
    }

    public static Builder builder(Grid grid, List<Combatant> combatants, LabeledRandom rng) {
        return new Builder(grid, combatants, rng);
    }

    /**
     * A fight starts with every creature that is not dead on ground it can stand on and that no other such creature
     * stands on. The engine keeps it so: outside a walk in progress no two creatures that are not dead share a cell.
     */
    private static void requireACellEach(Grid grid, List<Combatant> combatants) {
        Map<Cell, Combatant> standing = new HashMap<>();
        for (Combatant c : combatants) {
            if (c.dead()) {
                continue;
            }
            Cell cell = c.position();
            String where = " starts on cell (" + cell.x() + ", " + cell.y() + "), ";
            if (!grid.isPassable(cell)) {
                throw new IllegalArgumentException(c.id() + where + "which is a wall or off the grid");
            }
            Combatant first = standing.putIfAbsent(cell, c);
            if (first != null) {
                throw new IllegalArgumentException(c.id() + where + "where " + first.id() + " already stands");
            }
        }
    }

    public static final class Builder {
        private final Grid grid;
        private final List<Combatant> combatants;
        private final LabeledRandom rng;
        private Function<Combatant, TurnPolicy> policyFor = c -> TurnPolicy.IDLE;
        private EventSink sink = EventSink.NOOP;

        private Builder(Grid grid, List<Combatant> combatants, LabeledRandom rng) {
            this.grid = grid;
            this.combatants = combatants;
            this.rng = rng;
        }

        /** The policy for a given combatant. Defaults to {@link TurnPolicy#IDLE}. */
        public Builder policyFor(Function<Combatant, TurnPolicy> v) {
            this.policyFor = v;
            return this;
        }

        /** Where events go. Defaults to {@link EventSink#NOOP}. */
        public Builder sink(EventSink v) {
            this.sink = v;
            return this;
        }

        /**
         * The fight, ready to run.
         *
         * @throws IllegalArgumentException when a creature that is not dead starts on a wall, off the grid, or on a
         *     cell another such creature starts on; the message names the creature and the cell
         */
        public Encounter build() {
            return new Encounter(this);
        }
    }

    /** The outcome of {@link #run}. {@code winner} is null for a draw or when the round cap was reached. */
    public record RunResult(int rounds, Side winner) {}

    public Grid grid() {
        return ctx.grid();
    }

    public List<Combatant> combatants() {
        return combatants;
    }

    public int round() {
        return round;
    }

    /** The fight is over when at most one side still has a combatant standing, one that is away and will be back among them. */
    public boolean isOver() {
        return !ctx.roster().anyStillStanding(Side.PARTY) || !ctx.roster().anyStillStanding(Side.ENEMY);
    }

    /** The winning side, or null if both or neither side has a combatant standing. */
    public Side winner() {
        boolean party = ctx.roster().anyStillStanding(Side.PARTY);
        boolean enemy = ctx.roster().anyStillStanding(Side.ENEMY);
        if (party == enemy) {
            return null;
        }
        return party ? Side.PARTY : Side.ENEMY;
    }

    /**
     * Roll initiative: d20 + Dex modifier, advantage if Invisible, disadvantage if Incapacitated when rolling (the
     * surprise rule). Ordered high to low; ties break by Dex modifier, then party before enemy, then id.
     */
    public List<Combatant> rollInitiative() {
        Initiative.Result rolled = Initiative.roll(combatants, ctx.rng());
        this.order = rolled.order();
        ctx.turns().is(order);
        ctx.log(rolled.event());
        order.stream().filter(Combatant::isConscious).forEach(this::beforeTheFight);
        return order;
    }

    private void beforeTheFight(Combatant c) {
        c.features().forEach(f -> f.beforeTheFight(c, ctx.rng()).ifPresent(ctx::log));
    }

    /**
     * Run one round: every combatant acts in initiative order. The turn of a dead creature comes round as well, for
     * what lasts until then: the wyvern's poison is over when the wyvern would have acted.
     */
    public void runRound() {
        if (order.isEmpty()) {
            rollInitiative();
        }
        round = ctx.nextRound();
        ctx.log(new CombatEvent.Round(round));
        for (Combatant c : order) {
            if (isOver()) {
                break;
            }
            takeTurn(c);
        }
    }

    private void takeTurn(Combatant c) {
        ctx.turnAhead(c.id());
        if (c.dead()) {
            ctx.turnOfTheDead(c.id());
            turnStarts(c);
            turnEnds(c);
            return;
        }
        combatants.forEach(any -> any.features().forEach(Feature::onAnyTurnStart));
        // A creature has its reaction back at the start of its own turn, whether or not it can act on it.
        ctx.reactions().startTurnOf(c);
        // A boss refreshes its legendary actions at the start of its own turn.
        legendary.startTurnOf(c);
        turnStarts(c);
        boolean startsAtZero = c.isDying();
        resolvers.startOfTurn().comesTo(c);
        // "Until the start of your next turn" is over with a turn the creature loses as well.
        c.features().forEach(f -> f.onTurnStart(c));
        if (startsAtZero) {
            // Start of turn: a dying creature rolls a death save and does nothing else.
            ctx.turnOfTheDown(c.id());
            rollDeathSave(c);
        } else if (c.isConscious()) { // what came to it at the start of its turn may have dropped it: then it does nothing at all
            regenerate(c);
            // Spent Recharge actions roll to come back, like Regeneration even on a turn the creature loses.
            resolvers.saveActions().rechargeAtTurnStart(c);
            if (Conditions.canAct(c) && !resolvers.compulsions().grovels(c)) {
                ctx.turnOf(c.id(), true);
                act(c);
            } else {
                ctx.turnOf(c.id(), false);
                denyTurn(c);
            }
        } else {
            ctx.turnOfTheDown(c.id());
        }
        ctx.turnEnded(c.id());
        endOfTurn(c);
        resolvers.later().comesTo(c);
        turnEnds(c);
        legendary.takeAfterTurnOf(c, combatants);
    }

    private void turnStarts(Combatant c) {
        boolean groundIsGone = ctx.liftSpentGround(c.id());
        boolean anEffectEnded = resolvers.effects().turnStarts(c);
        settleIf(groundIsGone || anEffectEnded);
    }

    private void turnEnds(Combatant c) {
        settleIf(resolvers.effects().turnEnds(c));
    }

    /** An effect that ended may have been the last thing somebody was concentrating on. */
    private void settleIf(boolean anEffectEnded) {
        if (anEffectEnded) {
            resolvers.concentration().settle();
        }
    }

    /** Start-of-turn healing from the creature's own features (Regeneration); it happens even on a turn it loses. */
    private void regenerate(Combatant c) {
        int amount = 0;
        for (Feature f : c.features()) {
            amount += f.startOfTurnHealing(c);
        }
        int healed = amount > 0 ? resolvers.effects().restore(c, amount, "Regeneration") : 0;
        if (healed > 0) {
            ctx.log(new CombatEvent.Heal(c.id(), c.id(), healed));
        }
    }

    private void rollDeathSave(Combatant c) {
        if (c.stable() || c.dead()) {
            return;
        }
        DeathSaveOutcome out = resolvers.deathSave(c);
        ctx.log(CombatEvent.DeathSave.rolled(c.id(), out.d20(), out.bonus(), out.success()));
        if (out.revived()) {
            ctx.restored(c.id(), "Death Saving Throw", c.hp(), true);
            resolvers.effects().liesProne(c);
        }
        if (out.died()) {
            ctx.log(new CombatEvent.Death(c.id()));
            resolvers.concentration().settle();
        }
    }

    /**
     * The creature's turn is denied, or spent on what somebody bade it; attribute it to whoever controls it. A turn that its own
     * side cost it (the lethargy after a Haste) is nobody's control, and is not logged as such.
     */
    private void denyTurn(Combatant c) {
        for (String source : new LinkedHashSet<>(c.controlSources())) {
            boolean ownSide = ctx.roster().find(source).filter(by -> by.side() == c.side()).isPresent();
            if (!ownSide) {
                ctx.log(new CombatEvent.ControlDenied(c.id(), source));
            }
        }
    }

    /** A normal turn: the creature's policy acts with fresh turn resources, or with what is left of them when it has run away first. */
    private void act(Combatant c) {
        ctx.log(new CombatEvent.Turn(c.id(), round));
        TurnResources resources = new TurnResources(
                Conditions.effectiveSpeedFt(c), c.hasExtraAttackAction() ? 1 : 0, c.hasOnlyOneOfActionAndBonusAction());
        for (Feature f : c.features()) {
            resources.bonusStrikes += f.bonusAttackActions(c);
        }
        TurnActions turn = TurnActions.begin(c, resources, resolvers);
        TurnPolicy policy = policyFor.apply(c);
        resolvers.compulsions().flees(turn, policy);
        if (Conditions.canAct(c)) { // somebody whose reach it ran out of may have struck it down
            policy.act(turn);
        }
        ctx.turnIsDone();
    }

    /**
     * End-of-turn upkeep, on every turn of a creature that is not dead, also of one that lost the turn or spent it at
     * 0 Hit Points: the saves it repeats, the rounds its effects have left, and its buffs.
     */
    private void endOfTurn(Combatant c) {
        if (!c.dead()) {
            resolvers.effects().endOfTurnOf(c, "tick:" + c.id() + ":" + round);
            resolvers.concentration().afterItCannotAct(c); // the second stage of an effect may have come upon it
            resolvers.concentration().afterBuffs(c, c.tickBuffs());
        }
        // An aura that has moved off somebody takes its turns again with nothing laid on it: who cannot act holds on to nothing.
        ctx.roster().forEach(resolvers.concentration()::afterItCannotAct);
        // What ended on this creature may have been the last thing somebody was concentrating on.
        resolvers.concentration().settle();
    }

    /** Run the fight to a conclusion (or the round cap). */
    public RunResult run(int maxRounds) {
        if (order.isEmpty()) {
            rollInitiative();
        }
        while (!isOver() && round < maxRounds) {
            runRound();
        }
        Side winner = winner();
        ctx.log(new CombatEvent.End(round, winner));
        return new RunResult(round, winner);
    }

    public RunResult run() {
        return run(DEFAULT_MAX_ROUNDS);
    }

    /**
     * The bonus a saving creature gets from allied auras such as Aura of Protection - the best (non-stacking,
     * never below 0) save bonus any conscious ally's features grant at {@code target}'s distance. Pure.
     */
    public static int auraSaveBonus(List<Combatant> combatants, Combatant target, int cellFt) {
        return new Roster(combatants, cellFt).auraSaveBonus(target);
    }
}
