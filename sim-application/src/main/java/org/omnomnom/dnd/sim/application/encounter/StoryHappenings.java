package org.omnomnom.dnd.sim.application.encounter;

import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Counts the fights in which each thing happened in each round: the {@link Story.Moment course} of the fights. */
final class StoryHappenings {

    /** How many rows an answer holds at most. */
    static final int MOST = 400;
    /** The last round that is told of. */
    static final int LAST_ROUND = 12;
    /** An event is told of when at least one fight in this many saw it, rounded down. */
    private static final int ONE_IN = 20;

    enum What {
        FIRST_TURN("firstTurn"),
        DOWN_BEFORE_FIRST_TURN("downBeforeFirstTurn"),
        WENT_DOWN("wentDown"),
        KILLED("killed"),
        BROUGHT_BACK_UP("broughtBackUp"),
        LOST_TURN("lostTurn"),
        ONE_BROUGHT_DOWN("oneBroughtDown"),
        LAST_BROUGHT_DOWN("lastBroughtDown"),
        BIG_DEED("bigDeed"),
        HURT_ALL_STANDING("hurtAllStanding"),
        ENDED("ended");

        private final String code;

        What(String code) {
            this.code = code;
        }
    }

    /**
     * @param who the node; null where nobody is meant
     * @param deed null where no deed is meant
     */
    record Key(What what, String who, String deed, int round) {}

    private static final Comparator<String> ABSENT_FIRST = Comparator.nullsFirst(Comparator.naturalOrder());
    private static final Comparator<Map.Entry<Key, Integer>> BY_KEY =
            Comparator.<Map.Entry<Key, Integer>, What>comparing(e -> e.getKey().what())
                    .thenComparing(e -> e.getKey().who(), ABSENT_FIRST)
                    .thenComparing(e -> e.getKey().deed(), ABSENT_FIRST);
    private static final Comparator<Map.Entry<Key, Integer>> MOST_FREQUENT_FIRST =
            Comparator.<Map.Entry<Key, Integer>>comparingInt(e -> -e.getValue())
                    .thenComparingInt(e -> e.getKey().round())
                    .thenComparing(BY_KEY);
    private static final Comparator<Map.Entry<Key, Integer>> BY_ROUND =
            Comparator.<Map.Entry<Key, Integer>>comparingInt(e -> e.getKey().round()).thenComparing(MOST_FREQUENT_FIRST);

    private final Map<Key, Integer> fights = new HashMap<>();

    /** One fight had these. */
    void add(Set<Key> moments) {
        moments.stream().filter(key -> key.round() <= LAST_ROUND).forEach(key -> fights.merge(key, 1, Integer::sum));
    }

    /** What at least one in twenty of these {@code runs} fights saw, the {@value #MOST} most frequent, by round. */
    List<Story.Moment> told(int runs) {
        int enough = Math.max(1, runs / ONE_IN);
        return fights.entrySet().stream()
                .filter(e -> e.getValue() >= enough)
                .sorted(MOST_FREQUENT_FIRST)
                .limit(MOST)
                .sorted(BY_ROUND)
                .map(e -> new Story.Moment(e.getKey().what().code, e.getKey().who(), e.getKey().deed(), e.getKey().round(),
                        e.getValue()))
                .toList();
    }
}
