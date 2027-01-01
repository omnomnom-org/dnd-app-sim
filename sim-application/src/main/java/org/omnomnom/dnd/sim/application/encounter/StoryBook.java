package org.omnomnom.dnd.sim.application.encounter;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.Encounter;
import org.omnomnom.dnd.sim.domain.combat.event.EventSink;
import org.omnomnom.dnd.sim.domain.core.Side;

/**
 * Sums up the {@link Story} of the fights of one request. Each fight is heard by a {@link StoryWatch} that this book opens
 * and closes. Not thread-safe; use one per request.
 */
final class StoryBook {

    private static final int STEPS = 6;
    private static final int WON_UNHURT = 0;
    private static final int WON_WITH_SOMEBODY_DOWN = 1;
    private static final int WON_WITH_SOMEBODY_DEAD = 2;
    private static final int UNDECIDED = 3;
    private static final int LOST_WITH_SOMEBODY_ALIVE = 4;
    private static final int LOST_WITH_ALL_DEAD = 5;

    /** The sums of one node while they are added up. */
    static final class Sum {
        final String node;
        int came;
        int acted;
        int attacked;
        int helpedOnly;
        int helped;
        int other;
        int lost;
        int down;
        int dead;
        int struckBack;
        int wentDownFights;
        int firstDownRoundSum;
        int downBeforeFirstTurnFights;
        int broughtDown;
        int fallen;
        int hpLost;
        private final int[] firstTurn = new int[STEPS];

        private Sum(String node) {
            this.node = node;
        }

        private Story.Node told() {
            return new Story.Node(came, acted, attacked, helpedOnly, helped, other, lost, down, dead, struckBack, wentDownFights,
                    firstDownRoundSum, downBeforeFirstTurnFights, broughtDown, fallen, hpLost,
                    Arrays.stream(firstTurn).boxed().toList());
        }
    }

    private final Map<String, String> nodeById;
    private final Map<String, Sum> sums = new LinkedHashMap<>();
    private final int[] ladder = new int[STEPS];
    private final Map<Integer, Integer> won = new TreeMap<>();
    private final Map<Integer, Integer> lost = new TreeMap<>();
    private final Map<Integer, Integer> undecided = new TreeMap<>();
    private int roundSum;
    private int shortest = Integer.MAX_VALUE;
    private int longest;
    private final long seed;
    private final StoryExchange exchange = new StoryExchange();
    private final StoryFacts facts = new StoryFacts(STEPS);
    private final StoryHappenings happenings = new StoryHappenings();
    private final StoryExamples examples = new StoryExamples();
    private final StoryCourse wonCourse = new StoryCourse();
    private final StoryCourse lostCourse = new StoryCourse();
    private final StoryCourse undecidedCourse = new StoryCourse();
    /** Each side's maximum Hit Points in one fight; the creatures of every fight of a request have the same. */
    private Story.HpMax hpMax;

    /**
     * @param nodeById the node of every combatant id, iterated in the order in which the nodes are answered
     * @param seed the seed of the request, which the example fights are named by
     */
    StoryBook(Map<String, String> nodeById, long seed) {
        this.nodeById = nodeById;
        this.seed = seed;
        nodeById.values().forEach(node -> sums.computeIfAbsent(node, Sum::new));
    }

    /** What hears the next fight, of these creatures, and passes its events on to {@code also}. */
    StoryWatch open(List<Combatant> fighters, EventSink also) {
        hpMax = new Story.HpMax(maxHp(fighters, Side.PARTY), maxHp(fighters, Side.ENEMY));
        return new StoryWatch(fighters, id -> sums.get(nodeById.get(id)), exchange, also);
    }

    /**
     * The fight that {@code watch} has heard is over, with these creatures as they are now. The fights are closed in the
     * order of their runs, from run 0.
     */
    void close(StoryWatch watch, List<Combatant> fighters, Encounter.RunResult result) {
        int step = step(fighters, result.winner());
        ladder[step]++;
        int rounds = result.rounds();
        roundSum += rounds;
        shortest = Math.min(shortest, rounds);
        longest = Math.max(longest, rounds);
        endedBy(step).merge(rounds, 1, Integer::sum);
        watch.acted().forEach(sum -> sum.firstTurn[step]++);
        courseOf(step).add(watch.course());
        facts.add(step, watch.memory().facts());
        happenings.add(watch.memory().moments());
        examples.add(step, rounds, hp(fighters, Side.PARTY), hp(fighters, Side.ENEMY));
    }

    private static int hp(List<Combatant> fighters, Side side) {
        return fighters.stream().filter(c -> c.side() == side).mapToInt(Combatant::hp).sum();
    }

    private static int maxHp(List<Combatant> fighters, Side side) {
        return fighters.stream().filter(c -> c.side() == side).mapToInt(Combatant::maxHp).sum();
    }

    private StoryCourse courseOf(int step) {
        if (step == UNDECIDED) {
            return undecidedCourse;
        }
        return step < UNDECIDED ? wonCourse : lostCourse;
    }

    private Map<Integer, Integer> endedBy(int step) {
        if (step == UNDECIDED) {
            return undecided;
        }
        return step < UNDECIDED ? won : lost;
    }

    /** A fight without a winner in which no hero is left standing, both sides beaten at once, is a lost one. */
    private static int step(List<Combatant> fighters, Side winner) {
        List<Combatant> heroes = fighters.stream().filter(c -> c.side() == Side.PARTY).toList();
        if (winner == Side.PARTY) {
            if (heroes.stream().anyMatch(Combatant::dead)) {
                return WON_WITH_SOMEBODY_DEAD;
            }
            return heroes.stream().anyMatch(c -> c.hp() == 0) ? WON_WITH_SOMEBODY_DOWN : WON_UNHURT;
        }
        if (winner == null && heroes.stream().anyMatch(Combatant::isStillStanding)) {
            return UNDECIDED;
        }
        return heroes.stream().allMatch(Combatant::dead) ? LOST_WITH_ALL_DEAD : LOST_WITH_SOMEBODY_ALIVE;
    }

    /** The story of the fights closed so far; at least one has to be. */
    Story story() {
        Map<String, Story.Node> nodes = new LinkedHashMap<>();
        sums.forEach((name, sum) -> nodes.put(name, sum.told()));
        List<String> order = List.copyOf(sums.keySet());
        return new Story(Arrays.stream(ladder).boxed().toList(), new Story.Rounds(roundSum, shortest, longest),
                new Story.EndedIn(won, lost, undecided), nodes, exchange.links(order), exchange.deeds(order),
                new Story.Hp(hpMax, wonCourse.told(), lostCourse.told(), undecidedCourse.told()), facts.told(),
                happenings.told(Arrays.stream(ladder).sum()), examples.told(seed, hpMax));
    }
}
