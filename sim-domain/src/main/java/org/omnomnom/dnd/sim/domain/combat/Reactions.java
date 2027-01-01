package org.omnomnom.dnd.sim.domain.combat;

import java.util.HashSet;
import java.util.Set;
import java.util.function.Consumer;

/**
 * Who still has a reaction this round. Every creature has one, from the start of the fight: it is spent when it is
 * used and comes back at the start of the creature's own turn, whether or not the creature can act on that turn. One
 * of these serves a whole fight.
 *
 * <p>An opportunity attack and a {@link Parry} spend one, whichever comes first. A creature with more than one a round (the hydra's Reactive
 * Heads) would need a count for each creature here in place of the set.
 */
final class Reactions {

    /** The ids of the creatures whose reaction is spent. Only ever asked, never walked, so its order cannot matter. */
    private final Set<String> spent = new HashSet<>();

    private final Consumer<String> listener;

    Reactions() {
        this(id -> {});
    }

    /** @param listener hears the id of each creature that spends its reaction, before anything is done with it */
    Reactions(Consumer<String> listener) {
        this.listener = listener;
    }

    /** Whether {@code c} has not used its reaction since its own turn last started. */
    boolean available(Combatant c) {
        return !spent.contains(c.id());
    }

    /** Uses up {@code c}'s reaction; throws when it has none left. */
    void spend(Combatant c) {
        if (!spent.add(c.id())) {
            throw new IllegalStateException(c.id() + " has already used its reaction this round");
        }
        listener.accept(c.id());
    }

    /** The start of {@code c}'s own turn: its reaction is back. */
    void startTurnOf(Combatant c) {
        spent.remove(c.id());
    }
}
