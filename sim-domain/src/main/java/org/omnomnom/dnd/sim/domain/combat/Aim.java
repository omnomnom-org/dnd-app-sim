package org.omnomnom.dnd.sim.domain.combat;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.function.ToDoubleFunction;
import org.omnomnom.dnd.sim.domain.core.AskedOnce;
import org.omnomnom.dnd.sim.domain.core.Picks;
import org.omnomnom.dnd.sim.domain.grid.Area;
import org.omnomnom.dnd.sim.domain.grid.AtOnce;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.grid.Stakes;

/**
 * Where a creature would aim a save action from where it stands, and what it expects of that. There is one search for an aim, for a
 * creature's own turn as for its legendary actions: what a creature caught is worth is up to whoever asks.
 *
 * @param cells the cell to aim at, or one for each creature that a spell for several is aimed at
 * @param value what the use is expected to be worth, in damage
 * @param harms whether it catches somebody of the creature's own side
 */
public record Aim(List<Cell> cells, double value, boolean harms) {

    public Aim {
        cells = List.copyOf(cells);
    }

    /**
     * The aim that makes the action worth the most, among the cells of the conscious opponents; the first of equally good aims wins.
     * What each opponent caught is worth is added up, and the harm to each of the creature's own side is taken off that. The action is
     * aimed at any other point that is worth more than the best of these ({@link Stakes#bestPoint}), which is looked for only if the
     * opponents stand so that there can be one ({@link AtOnce}). A spell for
     * several creatures is aimed at those it is worth the most against, and at nobody it is worth nothing against. Empty when no aim
     * catches an opponent. Whether the action is ready is not asked.
     *
     * @param worth what it is worth to catch an opponent
     * @param harm what it costs to catch a creature of the own side
     */
    public static Optional<Aim> best(
            Outlook outlook, SaveAction action, ToDoubleFunction<Combatant> worth, ToDoubleFunction<Combatant> harm) {
        if (action.area() instanceof Area.Single each && each.creatures() > 1) {
            return atCreatures(outlook, action, each.creatures(), worth, worth);
        }
        // Every aim below comes back to the same creatures, and nothing changes before one of them is chosen.
        ToDoubleFunction<Combatant> won = new AskedOnce<>(worth);
        ToDoubleFunction<Combatant> lost = new AskedOnce<>(harm);
        List<Aim> aims = new ArrayList<>();
        for (Combatant opponent : outlook.enemies()) {
            atThePoint(outlook, action, opponent.position(), won, lost).ifPresent(aims::add);
        }
        Optional<Aim> best = Picks.firstMax(aims, Aim::value);
        if (best.isEmpty()) {
            return best;
        }
        Caught open = outlook.openTo(action);
        // A point that is worth nothing is none, so it has to win more than that as well as more than the aim there is.
        if (!mayWinMore(outlook, action.area(), open.victims(), won, Math.max(best.get().value(), 0))) {
            return best;
        }
        return stakes(outlook.self(), open, won, lost).bestPoint(action.area(), outlook.self().position(), outlook.grid())
                .flatMap(point -> atThePoint(outlook, action, point, won, lost))
                .filter(aim -> aim.value() > best.get().value())
                .or(() -> best);
    }

    /** Whether there may be a point at which the area is worth more than the aim there is. */
    private static boolean mayWinMore(Outlook outlook, Area area, List<Combatant> victims, ToDoubleFunction<Combatant> won, double than) {
        return AtOnce.mayWinMore(area, outlook.self().position(), outlook.grid().cellFt(), victims.stream().map(Combatant::position).toList(),
                victims.stream().mapToDouble(won).toArray(), than);
    }

    /** The action aimed at a cell, whoever stands there; empty when it catches no opponent then. */
    private static Optional<Aim> atThePoint(
            Outlook outlook, SaveAction action, Cell point, ToDoubleFunction<Combatant> worth, ToDoubleFunction<Combatant> harm) {
        List<Cell> cells = List.of(point);
        Caught caught = outlook.caught(action, cells);
        return caught.victims().isEmpty() ? Optional.empty()
                : Optional.of(new Aim(cells, sum(caught.victims(), worth) - sum(caught.friends(), harm), !caught.friends().isEmpty()));
    }

    /** What an area of {@code self} wins and loses by where these stand, of whom it could catch any. */
    public static Stakes stakes(Combatant self, Caught open, ToDoubleFunction<Combatant> worth, ToDoubleFunction<Combatant> harm) {
        Stakes stakes = new Stakes();
        open.victims().forEach(c -> stakes.gain(c.position(), worth.applyAsDouble(c)));
        for (Combatant c : open.friends()) {
            if (c == self) {
                stakes.loseOneself(harm.applyAsDouble(c));
            } else {
                stakes.lose(c.position(), harm.applyAsDouble(c));
            }
        }
        return stakes;
    }

    private static double sum(List<Combatant> all, ToDoubleFunction<Combatant> each) {
        return all.stream().mapToDouble(each).reduce(0, Double::sum);
    }

    /**
     * The same for an action that is aimed at creatures one by one, when {@code preference} says which of them come first: up to
     * {@code creatures} of those it is worth something against, the first of equals. Empty when there are none.
     */
    public static Optional<Aim> atCreatures(
            Outlook outlook, SaveAction action, int creatures, ToDoubleFunction<Combatant> preference, ToDoubleFunction<Combatant> worth) {
        List<Aim> aims = outlook.enemies().stream().sorted(Comparator.comparingDouble(preference).reversed())
                .map(o -> at(outlook, action, o, worth)).flatMap(Optional::stream).filter(aim -> aim.value() > 0).limit(creatures).toList();
        return aims.isEmpty() ? Optional.empty()
                : Optional.of(new Aim(aims.stream().flatMap(aim -> aim.cells().stream()).toList(), aims.stream().mapToDouble(Aim::value).sum(), false));
    }

    /** The action aimed at {@code target}, and what it is worth against that one alone; empty when it does not catch it from here. */
    public static Optional<Aim> at(Outlook outlook, SaveAction action, Combatant target, ToDoubleFunction<Combatant> worth) {
        return outlook.saveActionVictims(action, target.position()).contains(target)
                ? Optional.of(new Aim(List.of(target.position()), worth.applyAsDouble(target), false))
                : Optional.empty();
    }

    /** The same aim, worth so much less for what the use costs. */
    public Aim less(double cost) {
        return new Aim(cells, value - cost, harms);
    }
}
