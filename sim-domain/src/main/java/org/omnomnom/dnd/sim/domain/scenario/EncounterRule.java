package org.omnomnom.dnd.sim.domain.scenario;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterTemplate;
import org.omnomnom.dnd.sim.domain.scenario.MonsterRoster.Kind;

/**
 * The rule that sizes every encounter of the scenario libraries. Nothing is typed by hand and nothing is tuned by
 * hand: <b>the shape gives the head-count, the budget gives the challenge rating, the roster gives the monster.</b>
 *
 * <ul>
 *   <li>The budget of an encounter is the {@link XpBudget} of its level and difficulty times the party size.
 *   <li>A {@link Shape} allows a range of counts: one monster; two or three equals for a lone hero and one to one and
 *       a half a member for a party (a pack); four or five, or two to three a member (a swarm); a leader that takes at
 *       most half the budget with two or three lesser monsters, or one to one and a half a member (mixed).
 *   <li>Of the roster's XP values and the allowed counts, the pair that spends the most XP without going over the
 *       budget is taken; of two that spend the same, the bigger monster. Of the roster's monsters of that XP, those of
 *       the kind the shape prefers, and of them the one the difficulty's {@link Difficulty#rotation() rotation} points
 *       at.
 *   <li>A monster with legendary actions stands alone or leads; it never fills a pack.
 * </ul>
 *
 * <p>Two checks decide whether an encounter becomes a scenario. Its label has to be honest: it must spend more XP than
 * the budget of the difficulty one step down, or it is left out rather than called harder than it is. And it must
 * not be the twin of an earlier encounter of its library, monster for monster.
 */
public final class EncounterRule {

    private static final List<Kind> MELEE_FIRST = List.of(Kind.MELEE, Kind.RANGED, Kind.AREA);
    private static final List<Kind> RANGED_FIRST = List.of(Kind.RANGED, Kind.MELEE, Kind.AREA);
    private static final List<Kind> AREA_FIRST = List.of(Kind.AREA, Kind.RANGED, Kind.MELEE);

    /** The shapes of a lone hero's library and of a party's, in library order. */
    public static final List<Shape> SOLO_SHAPES = List.of(Shape.SINGLE, Shape.PACK, Shape.SWARM, Shape.MIXED);
    public static final List<Shape> PARTY_SHAPES = List.of(Shape.PACK, Shape.SWARM, Shape.MIXED);

    private EncounterRule() {}

    /** So many of one monster. */
    public record Group(MonsterTemplate monster, int count) {}

    /** How many monsters a group may hold, and which. */
    private record Ask(int lowest, int highest, List<Kind> kinds, boolean legendaryAllowed) {}

    /** What the rule took from the roster for one group. */
    record Pick(MonsterRoster.Entry entry, int count) {

        Group group() {
            return new Group(entry.monster(), count);
        }

        int xp() {
            return entry.xp() * count;
        }
    }

    /**
     * An encounter the rule made.
     *
     * @param partySize the number of characters it was sized for; 1 for a lone hero
     * @param budget the XP it could spend
     * @param xp the XP it spends
     * @param groups its monsters in placement order, a leader first
     */
    public record Plan(String id, int level, boolean solo, Shape shape, Difficulty difficulty, int partySize, int budget, int xp, String mapId,
            List<Group> groups) {

        public Plan {
            groups = List.copyOf(groups);
        }

        /** Every monster of the encounter, in placement order. */
        public List<MonsterTemplate> monsters() {
            List<MonsterTemplate> out = new ArrayList<>();
            groups.forEach(g -> out.addAll(Collections.nCopies(g.count(), g.monster())));
            return out;
        }
    }

    /**
     * The group that spends the most of a budget: over every XP value of the roster and every count in the range, the
     * most XP spent, and of equal spend the bigger monster; then the roster's monster of that XP of the first wanted
     * kind that has any, at the rotation's index among them. Empty if nothing fits.
     *
     * @param xpCeiling only monsters of less XP than this count; {@link Integer#MAX_VALUE} for no ceiling
     */
    static Optional<Pick> choose(MonsterRoster roster, int budget, int lowest, int highest, List<Kind> kinds, int rotation, boolean legendaryAllowed,
            int xpCeiling) {
        Map<Integer, List<MonsterRoster.Entry>> allowedByXp = new TreeMap<>();
        for (MonsterRoster.Entry e : roster.entries()) {
            if ((legendaryAllowed || !e.legendary()) && e.xp() < xpCeiling) {
                allowedByXp.computeIfAbsent(e.xp(), xp -> new ArrayList<>()).add(e);
            }
        }
        int bestXp = 0;
        int bestCount = 0;
        for (int xp : allowedByXp.keySet()) {
            // The most this XP value can spend within the range. The values ascend, so an equal spend goes to the bigger monster.
            int count = Math.min(highest, budget / xp);
            if (count >= lowest && count * xp >= bestCount * bestXp) {
                bestXp = xp;
                bestCount = count;
            }
        }
        if (bestCount == 0) {
            return Optional.empty();
        }
        int count = bestCount;
        List<MonsterRoster.Entry> candidates = allowedByXp.get(bestXp);
        return kinds.stream()
                .map(kind -> candidates.stream().filter(e -> e.kind() == kind).toList())
                .filter(ofKind -> !ofKind.isEmpty())
                .findFirst()
                .map(ofKind -> new Pick(ofKind.get(rotation % ofKind.size()), count));
    }

    private static Optional<Pick> choose(MonsterRoster roster, int budget, Ask ask, int rotation, int xpCeiling) {
        return choose(roster, budget, ask.lowest(), ask.highest(), ask.kinds(), rotation, ask.legendaryAllowed(), xpCeiling);
    }

    /** What the equals of a pack or a swarm, or the lesser monsters of a mixed encounter, may be. */
    private static Ask followers(Shape shape, boolean solo, int partySize) {
        if (shape == Shape.SWARM) {
            return solo ? new Ask(4, 5, MELEE_FIRST, false) : new Ask(2 * partySize, 3 * partySize, RANGED_FIRST, false);
        }
        return solo ? new Ask(2, 3, RANGED_FIRST, false) : new Ask(partySize, partySize * 3 / 2, MELEE_FIRST, false);
    }

    /** What the rule takes for an encounter of a shape within a budget, a leader first; empty if the budget affords none. */
    static List<Pick> picks(MonsterRoster roster, Shape shape, int budget, boolean solo, int partySize, int rotation) {
        if (shape == Shape.SINGLE) {
            return choose(roster, budget, new Ask(1, 1, MELEE_FIRST, true), rotation, Integer.MAX_VALUE).map(List::of).orElse(List.of());
        }
        if (shape != Shape.MIXED) {
            return choose(roster, budget, followers(shape, solo, partySize), rotation, Integer.MAX_VALUE).map(List::of).orElse(List.of());
        }
        // The leader takes at most half the budget; the others share what it leaves and are lesser than it.
        Optional<Pick> leader = choose(roster, budget / 2, new Ask(1, 1, AREA_FIRST, true), rotation, Integer.MAX_VALUE);
        return leader.flatMap(l -> choose(roster, budget - l.xp(), followers(Shape.PACK, solo, partySize), rotation, l.entry().xp())
                .map(lesser -> List.of(l, lesser))).orElse(List.of());
    }

    /** The map a lone hero meets a shape on: open ground for one monster or a swarm, the corridor for the others. */
    static String soloMap(Shape shape) {
        return shape == Shape.SINGLE || shape == Shape.SWARM ? Maps.OPEN_FIELD_ID : Maps.CORRIDOR_CHOKEPOINT_ID;
    }

    /** A lone hero's library at a level: every shape at every one of the difficulties, less what the two checks leave out. */
    public static List<Plan> soloLibrary(MonsterRoster roster, int level, List<Difficulty> difficulties) {
        return library(roster, level, true, 1, difficulties);
    }

    /** A party's library at a level, sized for {@code partySize} members. */
    public static List<Plan> partyLibrary(MonsterRoster roster, int level, int partySize, List<Difficulty> difficulties) {
        return library(roster, level, false, partySize, difficulties);
    }

    private static List<Plan> library(MonsterRoster roster, int level, boolean solo, int partySize, List<Difficulty> difficulties) {
        List<Difficulty> ascending = difficulties.stream().sorted(Comparator.naturalOrder()).toList();
        List<Plan> out = new ArrayList<>();
        Set<Map<String, Integer>> seen = new HashSet<>();
        for (Shape shape : solo ? SOLO_SHAPES : PARTY_SHAPES) {
            for (Difficulty difficulty : ascending) {
                scenario(roster, level, solo, partySize, shape, difficulty, seen).ifPresent(out::add);
            }
        }
        return List.copyOf(out);
    }

    /**
     * The scenario of a shape and a difficulty, or empty if the budget affords no such encounter or one of the two
     * checks leaves it out.
     *
     * @param seen the monsters of every encounter of the library so far, which this one is added to: an earlier
     *     encounter makes a twin even if it was itself left out
     */
    private static Optional<Plan> scenario(MonsterRoster roster, int level, boolean solo, int partySize, Shape shape, Difficulty difficulty,
            Set<Map<String, Integer>> seen) {
        int budget = XpBudget.of(level, difficulty, partySize);
        List<Pick> picks = picks(roster, shape, budget, solo, partySize, difficulty.rotation());
        if (picks.isEmpty()) {
            return Optional.empty();
        }
        Map<String, Integer> monsters = new TreeMap<>();
        picks.forEach(p -> monsters.merge(p.entry().monster().slug(), p.count(), Integer::sum));
        int xp = picks.stream().mapToInt(Pick::xp).sum();
        boolean twin = !seen.add(monsters);
        if (twin || !honest(level, difficulty, partySize, xp)) {
            return Optional.empty();
        }
        String map = solo ? soloMap(shape) : Maps.PARTY_FIELD_ID;
        return Optional.of(new Plan(id(solo, level, shape, difficulty), level, solo, shape, difficulty, partySize, budget, xp, map,
                picks.stream().map(Pick::group).toList()));
    }

    /** Whether an encounter spends more than the budget of the difficulty one step down; the lowest has no floor. */
    static boolean honest(int level, Difficulty difficulty, int partySize, int xp) {
        return difficulty.below().map(below -> xp > XpBudget.of(level, below, partySize)).orElse(true);
    }

    /** The id of a scenario: its kind, level, shape and difficulty, unique across both libraries and all levels. */
    public static String id(boolean solo, int level, Shape shape, Difficulty difficulty) {
        return (solo ? "solo" : "party") + "-l" + level + "-" + shape.code() + "-" + difficulty.code();
    }
}
