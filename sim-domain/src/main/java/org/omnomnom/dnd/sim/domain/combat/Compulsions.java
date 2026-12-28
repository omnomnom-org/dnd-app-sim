package org.omnomnom.dnd.sim.domain.combat;

import java.util.List;
import java.util.Optional;
import org.omnomnom.dnd.sim.domain.combat.Limits.Compulsion;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.grid.Route;

/** What becomes of a turn that an effect on the creature has a say in ({@link Compulsion}), before its own choices are asked for. */
final class Compulsions {

    private final FightContext ctx;
    private final Effects effects;

    Compulsions(FightContext ctx, Effects effects) {
        this.ctx = ctx;
        this.effects = effects;
    }

    /**
     * Whether {@code c}, which could act, spends its turn on doing as it was bidden: it falls Prone and the turn is over. The word
     * is "Grovel"; one that cannot be Prone is told to "Halt" and does nothing.
     */
    boolean grovels(Combatant c) {
        List<EffectSpec> bidden = c.effects().compelling(Compulsion.GROVEL);
        if (bidden.isEmpty()) {
            return false;
        }
        EffectSpec first = bidden.getFirst();
        if (!c.hasCondition(Condition.PRONE)) {
            effects.apply(c, EffectSpec.of(first.source(), first.name(), Ending.OPEN, Condition.PRONE));
        }
        return true;
    }

    /**
     * The creature whose turn it is runs from whoever has frightened it out of its wits: it stands up, takes the Dash action and
     * walks as far away as it can get ({@link Flight}). That leaves it no movement and no action; a Bonus Action it may still
     * take, but not a Dash, which would only bring it back. Nothing happens when there is nowhere to go that is farther off: then its turn is its own.
     *
     * <p>What {@code policy} would do first it does first, and it may be rid of its fright by that (Mindless Rage). It runs no farther than
     * into the aura of an ally that keeps the fright off (Aura of Courage): there nothing makes it run any more.
     */
    void flees(TurnActions turn, TurnPolicy policy) {
        Combatant c = turn.self();
        if (runsFrom(c).isEmpty()) {
            return;
        }
        policy.beforeItRuns(turn);
        List<Combatant> from = runsFrom(c);
        if (from.isEmpty()) {
            return;
        }
        wayFrom(from, c).map(route -> asFarAsItIsAfraid(route, c)).ifPresent(route -> {
            if (c.hasCondition(Condition.PRONE)) {
                turn.standUp();
            }
            turn.dash();
            turn.move(route);
            turn.resources().goesNoFarther();
        });
    }

    /** Whom {@code c} has to run from, if they are still here. */
    private List<Combatant> runsFrom(Combatant c) {
        List<EffectSpec> frights = c.effects().compelling(Compulsion.FLIGHT);
        if (frights.isEmpty()) {
            return List.of(); // nearly always, and every turn asks
        }
        return frights.stream()
                .map(effect -> ctx.roster().find(effect.source())).flatMap(Optional::stream).filter(Roster::isHere).distinct().toList();
    }

    /** The way to its end, or to the first cell on it where an ally keeps the fright off and nobody else stands. */
    private Route asFarAsItIsAfraid(Route route, Combatant c) {
        for (int at = 1; at < route.steps(); at++) {
            Cell cell = route.cells().get(at);
            if (ctx.roster().wards(c, cell, Condition.FRIGHTENED) && ctx.roster().isFree(cell, c)) {
                return new Route(route.cells().subList(0, at + 1));
            }
        }
        return route;
    }

    /**
     * The way that {@code c} runs from these creatures with a Dash on a turn of its own, once it has stood up; empty when it cannot
     * leave its cell, or nothing within its movement is farther off.
     */
    private Optional<Route> wayFrom(List<Combatant> from, Combatant c) {
        return new Flight(ctx, c, from).farthest(runsFt(c));
    }

    /** Whether there is such a way. A policy asks it of everybody that it might frighten, so it is not the way that is looked for. */
    boolean hasAWayFrom(List<Combatant> from, Combatant c) {
        return new Flight(ctx, c, from).leadsAnywhere(runsFt(c));
    }

    /** How far the creature gets with a Dash on a turn of its own, once it has stood up: 0 when it cannot leave its cell. */
    private int runsFt(Combatant c) {
        int speedFt = Conditions.effectiveSpeedFt(c);
        if (!c.hasCondition(Condition.PRONE)) {
            return 2 * speedFt;
        }
        return effects.canBeStoodUpFrom(c) ? 2 * speedFt - speedFt / 2 : 0;
    }
}
