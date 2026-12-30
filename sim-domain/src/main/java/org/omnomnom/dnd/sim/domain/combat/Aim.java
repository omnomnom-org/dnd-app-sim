package org.omnomnom.dnd.sim.domain.combat;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.function.ToDoubleFunction;
import org.omnomnom.dnd.sim.domain.core.Picks;
import org.omnomnom.dnd.sim.domain.grid.Area;
import org.omnomnom.dnd.sim.domain.grid.Cell;

/**
 * Where a creature would aim a save action from where it stands, and what it expects of that. There is one search for an aim, for a
 * creature's own turn as for its legendary actions: what a creature caught is worth is up to whoever asks.
 *
 * @param cells the cell to aim at, or one for each creature that a spell for several is aimed at
 * @param value what the use is expected to be worth, in damage
 */
public record Aim(List<Cell> cells, double value) {

    public Aim {
        cells = List.copyOf(cells);
    }

    /**
     * The aim that makes the action worth the most, among the cells of the conscious opponents; the first of equally good aims wins.
     * What each creature caught is worth is added up. A spell for several creatures is aimed at those it is worth the most against, and
     * at nobody it is worth nothing against. Empty when no aim catches anybody. Whether the action is ready is not asked.
     */
    public static Optional<Aim> best(Outlook outlook, SaveAction action, ToDoubleFunction<Combatant> worth) {
        if (action.area() instanceof Area.Single each && each.creatures() > 1) {
            return atCreatures(outlook, action, each.creatures(), worth, worth);
        }
        List<Aim> aims = new ArrayList<>();
        for (Combatant opponent : outlook.enemies()) {
            List<Combatant> caught = outlook.saveActionVictims(action, opponent.position());
            if (!caught.isEmpty()) {
                aims.add(new Aim(List.of(opponent.position()), caught.stream().mapToDouble(worth).reduce(0, Double::sum)));
            }
        }
        return Picks.firstMax(aims, Aim::value);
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
                : Optional.of(new Aim(aims.stream().flatMap(aim -> aim.cells().stream()).toList(), aims.stream().mapToDouble(Aim::value).sum()));
    }

    /** The action aimed at {@code target}, and what it is worth against that one alone; empty when it does not catch it from here. */
    public static Optional<Aim> at(Outlook outlook, SaveAction action, Combatant target, ToDoubleFunction<Combatant> worth) {
        return outlook.saveActionVictims(action, target.position()).contains(target)
                ? Optional.of(new Aim(List.of(target.position()), worth.applyAsDouble(target)))
                : Optional.empty();
    }

    /** The same aim, worth so much less for what the use costs. */
    public Aim less(double cost) {
        return new Aim(cells, value - cost);
    }
}
