package org.omnomnom.dnd.sim.domain.grid;

import java.util.Objects;
import java.util.Optional;

/**
 * Where to go to act on a target, or to get nearer to it: the answer of {@link Reachable#toward(Cell, int)} and
 * {@link Reachable#arrive(Cell, int)}.
 *
 * @param route the walk to {@code destination}; empty when the creature should stay where it is
 * @param destination the cell to end on; the creature's own cell when {@code route} is empty
 * @param feet the movement the walk spends; 0 without a walk
 * @param exits how many times the walk leaves a zone; 0 without a walk
 * @param arrives whether the creature can act on the target from {@code destination}
 */
public record Approach(Optional<Route> route, Cell destination, int feet, int exits, boolean arrives) {

    public Approach {
        Objects.requireNonNull(route, "route");
        Objects.requireNonNull(destination, "destination");
    }
}
