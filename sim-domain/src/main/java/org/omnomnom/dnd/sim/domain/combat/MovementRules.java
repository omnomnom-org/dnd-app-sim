package org.omnomnom.dnd.sim.domain.combat;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.core.Picks;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.grid.Passage;

/**
 * The rules of movement that planning a walk and walking it share: what another creature's cell is to a mover, which
 * opponents strike at a creature that walks out of their reach, and what they strike with. They are kept here, and
 * nowhere else, so that a rule is changed in one place.
 */
final class MovementRules {

    private MovementRules() {}

    /**
     * How {@code mover} may cross the grid right now. Every other creature that is not dead, nor away, occupies its cell, and
     * nobody may stop on an occupied cell. Whether the mover may pass through it is decided here and only here:
     *
     * <ul>
     *   <li>an ally's cell is passed freely;</li>
     *   <li>the cell of an opponent that is unconscious or Incapacitated is passed at double cost;</li>
     *   <li>the cell of any other opponent may not be entered.</li>
     * </ul>
     *
     * <p>A dead creature is no obstacle, nor is one that is away. A creature standing on a wall or off the grid is the caller's error and is
     * refused by the passage: {@link Encounter} lets no fight start that way.
     */
    static Passage passageFor(FightContext ctx, Combatant mover) {
        Passage.Builder marks = Passage.builder(ctx.grid());
        ctx.roster().forEach(other -> mark(marks, mover, other));
        return marks.build();
    }

    /**
     * {@link #passageFor} as far as a walk along {@code cells} can ask: it says of each of those cells what
     * {@code passageFor} says, and nothing of any other cell. Only the creatures standing on the walk's cells are
     * looked at, which is all a walk needs and far less to work out than the whole map. A creature that stands
     * elsewhere on a wall or off the grid is therefore not refused here.
     *
     * @param cells the cells of the walk, the first being the cell {@code mover} starts on
     */
    static Passage passageAlong(FightContext ctx, Combatant mover, List<Cell> cells) {
        Passage.Builder marks = Passage.builder(ctx.grid());
        Cell start = cells.getFirst();
        ctx.roster().forEach(other -> {
            // a cell of the walk lies fewer steps from its first cell than the walk has cells
            Cell at = other.position();
            boolean near = Math.abs(at.x() - start.x()) < cells.size() && Math.abs(at.y() - start.y()) < cells.size();
            if (near && cells.contains(at)) {
                mark(marks, mover, other);
            }
        });
        return marks.build();
    }

    /** What {@code other}'s cell is to {@code mover}: the one place that decides it. */
    private static void mark(Passage.Builder marks, Combatant mover, Combatant other) {
        if (other == mover || !Roster.isHere(other)) {
            return;
        }
        if (other.side() == mover.side()) {
            marks.shared(other.position());
        } else if (!other.isConscious() || Conditions.isIncapacitated(other)) {
            marks.sharedSlow(other.position());
        } else {
            marks.blocked(other.position());
        }
    }

    /** The creatures that {@code c} is Frightened of and that are here. */
    static List<Combatant> fearedBy(FightContext ctx, Combatant c) {
        if (!c.hasCondition(Condition.FRIGHTENED)) {
            return List.of();
        }
        return c.effects().sourcesOf(Condition.FRIGHTENED).stream()
                .map(ctx.roster()::find).flatMap(Optional::stream).filter(Roster::isHere).toList();
    }

    /**
     * The attack {@code c} makes on {@code mover} as an opportunity attack: of the melee attacks it can make right now (a
     * Wild Shape form strikes with the form's attack) the one that deals it the most, the first of equals; empty when it
     * has none. A creature is taken to hold its main weapon between its turns, so an archer that carries a sword makes none.
     */
    static Optional<AttackProfile> opportunityWeapon(Combatant c, Combatant mover) {
        List<AttackProfile> melee = new ArrayList<>();
        for (AttackProfile attack : c.activeAttacks()) {
            if (attack.kind() == AttackKind.MELEE && attack.isInHand() && !c.hasStowed(attack)) {
                melee.add(attack);
            }
        }
        return Picks.firstMax(melee, weapon -> weapon.averageDamageTo(mover));
    }

    /**
     * The opponents that would strike at {@code mover} if it walked out of their reach now, in roster order: each
     * one that can take a reaction (so is conscious and not Incapacitated), has not used its reaction this round and
     * has a melee attack. One that the mover has charmed is not among them. Every walk provokes; a teleport is not a walk and
     * never asks.
     *
     * <p>Whatever lets a creature move without provoking belongs here, as a reason for this list to be empty or shorter: a
     * feature of the mover's (Agile), the Disengage action for the rest of the turn on which it is taken ("Your movement
     * doesn't provoke Opportunity Attacks for the rest of the current turn"), and later Flyby. What a creature does on
     * somebody else's turn, a legendary creature's walk for one, is not of the turn on which it Disengaged.
     */
    static List<Threat> threatsTo(FightContext ctx, Combatant mover) {
        boolean disengaged = ctx.ownTurnOf(mover).filter(TurnResources::hasDisengaged).isPresent();
        if (disengaged || mover.features().stream().anyMatch(Feature::walksUnprovoking)) {
            return List.of();
        }
        List<Threat> threats = new ArrayList<>();
        ctx.roster().forEach(other -> {
            if (other.side() != mover.side() && ctx.reactions().available(other) && Conditions.canReact(other) && !other.isCharmedBy(mover)) {
                opportunityWeapon(other, mover).ifPresent(weapon -> threats.add(new Threat(other, weapon)));
            }
        });
        return threats;
    }
}
