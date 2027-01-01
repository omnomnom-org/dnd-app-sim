package org.omnomnom.dnd.sim.application.encounter;

import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Counts, for each step of the ladder, the fights in which each {@link Story.Fact fact} was so. */
final class StoryFacts {

    /** How many facts an answer holds at most. */
    static final int MOST = 400;

    /** In the order in which the facts of the same number of fights are told: a fact before what builds on it. */
    enum Kind {
        OPEN("open"),
        LANDED("landed"),
        CAUGHT2("caught2"),
        BEFORE("before");

        private final String code;

        Kind(String code) {
            this.code = code;
        }
    }

    record Key(Kind kind, String a, String b) {}

    private static final Comparator<Map.Entry<Key, int[]>> MOST_FREQUENT_FIRST =
            Comparator.<Map.Entry<Key, int[]>>comparingInt(e -> -Arrays.stream(e.getValue()).sum())
                    .thenComparing(e -> e.getKey().kind())
                    .thenComparing(e -> e.getKey().a())
                    .thenComparing(e -> e.getKey().b());

    private final int steps;
    private final Map<Key, int[]> byKey = new HashMap<>();

    StoryFacts(int steps) {
        this.steps = steps;
    }

    /** A fight that ended on {@code step} had these. */
    void add(int step, Set<Key> facts) {
        facts.forEach(key -> byKey.computeIfAbsent(key, k -> new int[steps])[step]++);
    }

    List<Story.Fact> told() {
        return byKey.entrySet().stream()
                .sorted(MOST_FREQUENT_FIRST)
                .limit(MOST)
                .map(e -> new Story.Fact(e.getKey().kind().code, e.getKey().a(), e.getKey().b(),
                        Arrays.stream(e.getValue()).boxed().toList()))
                .toList();
    }
}
