package org.omnomnom.dnd.sim.domain.combat;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * What one creature has used up of its save actions and special moves during one fight, and who has become immune to them. An
 * action is known by its name, as it is in the random streams and the events: a legendary option's save action with the name of
 * one of the creature's own save actions shares its uses and its immunities. Not thread-safe; it lives as long as the
 * fight.
 */
final class SaveActionUses {

    /** How many times the action or move of each name has been used since it was last ready. */
    private final Map<String, Integer> spent = new HashMap<>();
    /** The ids of the creatures that have become immune to the action of each name. */
    private final Map<String, Set<String>> immune = new HashMap<>();

    /**
     * Whether the action's limit lets it be used now: always at will, a Recharge action until it is spent, a per-day
     * action while uses remain.
     */
    boolean isAvailable(Limited action) {
        int used = spent.getOrDefault(action.name(), 0);
        return switch (action.usage()) {
            case SaveAction.Usage.AtWill atWill -> true;
            case SaveAction.Usage.Recharge recharge -> used == 0;
            case SaveAction.Usage.PerDay(int uses) -> used < uses;
            // what is left in a pool is the creature's to say, which its resolver asks
            case SaveAction.Usage.Pool(String resourceId) -> true;
        };
    }

    /** Count one use of the action against its limit. */
    void spend(Limited action) {
        spent.merge(action.name(), 1, Integer::sum);
    }

    /** The action is ready again. */
    void recharge(Limited action) {
        spent.remove(action.name());
    }

    /** Whether {@code victim} has become immune to the action. */
    boolean isImmune(SaveAction action, Combatant victim) {
        return immune.getOrDefault(action.name(), Set.of()).contains(victim.id());
    }

    /** {@code victim} is immune to the action for the rest of the fight. */
    void makeImmune(SaveAction action, Combatant victim) {
        immune.computeIfAbsent(action.name(), name -> new HashSet<>()).add(victim.id());
    }
}
