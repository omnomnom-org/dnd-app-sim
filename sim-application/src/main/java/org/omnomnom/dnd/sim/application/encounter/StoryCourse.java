package org.omnomnom.dnd.sim.application.encounter;

import java.util.ArrayList;
import java.util.List;

/**
 * The Hit Points the two sides had left, summed over the fights of one outcome: at the start, and at the end of each round. A
 * fight that is over keeps what it ended with, so the arrays are as long as the longest of them needs. Not thread-safe.
 */
final class StoryCourse {

    /** The start of a fight and the ends of its first twelve rounds. */
    static final int LENGTH = 13;

    /** What each side had left at one moment of one fight. */
    record Left(int party, int monsters) {}

    private final List<Left> sums = new ArrayList<>();
    private int fights;

    /** Add a fight: what was left at its start and at the end of each of its rounds, {@link #LENGTH} entries at most. */
    void add(List<Left> fight) {
        fights++;
        // Each fight so far stays as it ended, so what is new to the sums begins as their last entry.
        Left last = sums.isEmpty() ? new Left(0, 0) : sums.getLast();
        while (sums.size() < fight.size()) {
            sums.add(last);
        }
        for (int i = 0; i < sums.size(); i++) {
            Left now = fight.get(Math.min(i, fight.size() - 1));
            Left sum = sums.get(i);
            sums.set(i, new Left(sum.party() + now.party(), sum.monsters() + now.monsters()));
        }
    }

    Story.Course told() {
        return new Story.Course(fights, sums.stream().map(Left::party).toList(), sums.stream().map(Left::monsters).toList());
    }
}
