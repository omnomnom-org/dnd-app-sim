package org.omnomnom.dnd.sim.application.encounter;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.core.Condition;

/** The conditions that the creatures of one fight are under, with who put each there and what the log names as its cause. */
final class ToldHolds {

    private record Held(Condition condition, String source, String cause) {}

    private final Map<String, List<Held>> held = new HashMap<>();

    /**
     * A cause as a person reads it. What a feature puts on a creature goes by the feature's code ({@code stunning-strike}),
     * and what a weapon mastery puts on it by the code of the mastery ({@code mastery-topple}); every other cause is a name.
     */
    static String shown(String cause) {
        if (cause == null || !cause.equals(cause.toLowerCase(Locale.ROOT))) {
            return cause;
        }
        return Arrays.stream(cause.replace("mastery-", "").split("-"))
                .map(word -> word.substring(0, 1).toUpperCase(Locale.ROOT) + word.substring(1))
                .collect(Collectors.joining(" "));
    }

    void gained(CombatEvent.ConditionChange change) {
        held.computeIfAbsent(change.target(), id -> new ArrayList<>())
                .add(new Held(change.condition(), change.source(), shown(change.cause())));
    }

    void lost(CombatEvent.ConditionChange change) {
        held.getOrDefault(change.target(), new ArrayList<>())
                .removeIf(h -> h.condition() == change.condition() && h.source().equals(change.source()));
    }

    /** Who put the newest of these conditions on {@code victim}, with what; null when it is under none of them. */
    ToldFight.LostTo incapacitating(String victim, Set<Condition> conditions) {
        ToldFight.LostTo found = null;
        for (Held h : held.getOrDefault(victim, List.of())) {
            if (conditions.contains(h.condition())) {
                found = new ToldFight.LostTo(h.source(), h.cause());
            }
        }
        return found;
    }
}
