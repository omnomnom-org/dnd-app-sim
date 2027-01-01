package org.omnomnom.dnd.sim.application.encounter;

import java.util.ArrayList;
import java.util.List;
import java.util.function.ToIntFunction;

/**
 * Keeps three numbers of every fight and names, for each step of the ladder that occurred, the fight nearest to the middle
 * of its step: the one whose distances from the medians of the rounds, of the party's share of Hit Points left and of the
 * monsters' add up to the least, the distance in rounds as a share of the median and of 1 at least. Of several, the first
 * run.
 */
final class StoryExamples {

    /** One fight: how it ended, how long it took and the Hit Points each side had left, all its creatures together. */
    private record Fight(int run, int step, int rounds, int party, int monsters) {}

    private final List<Fight> fights = new ArrayList<>();

    /** The next fight, in the order of the runs. */
    void add(int step, int rounds, int party, int monsters) {
        fights.add(new Fight(fights.size(), step, rounds, party, monsters));
    }

    /**
     * @param seed the seed of the request, by which a run is played again
     * @param hpMax what each side has at most, which is the same in every fight of a request
     */
    List<Story.Example> told(long seed, Story.HpMax hpMax) {
        return fights.stream().map(Fight::step).distinct().sorted().map(step -> nearest(step, seed, hpMax)).toList();
    }

    private Story.Example nearest(int step, long seed, Story.HpMax hpMax) {
        List<Fight> all = fights.stream().filter(f -> f.step() == step).toList();
        // The medians are kept doubled, and the three shares are brought to one denominator: whole numbers, so ties are ties.
        long rounds = doubledMedian(all, Fight::rounds);
        long party = doubledMedian(all, Fight::party);
        long monsters = doubledMedian(all, Fight::monsters);
        long ofRounds = Math.max(rounds, 2);
        long ofParty = 2L * Math.max(hpMax.party(), 1);
        long ofMonsters = 2L * Math.max(hpMax.monsters(), 1);
        Fight best = null;
        long least = Long.MAX_VALUE;
        for (Fight fight : all) {
            long apart = Math.abs(2L * fight.rounds() - rounds) * ofParty * ofMonsters
                    + Math.abs(2L * fight.party() - party) * ofRounds * ofMonsters
                    + Math.abs(2L * fight.monsters() - monsters) * ofRounds * ofParty;
            if (apart < least) {
                best = fight;
                least = apart;
            }
        }
        return new Story.Example(step, seed, best.run(), best.rounds());
    }

    private static long doubledMedian(List<Fight> of, ToIntFunction<Fight> number) {
        int[] sorted = of.stream().mapToInt(number).sorted().toArray();
        return (long) sorted[(sorted.length - 1) / 2] + sorted[sorted.length / 2];
    }
}
