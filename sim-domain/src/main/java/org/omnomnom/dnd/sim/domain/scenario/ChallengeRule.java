package org.omnomnom.dnd.sim.domain.scenario;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterCatalog;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterTemplate;

/**
 * A fight made for a budget, for a caller who names no monsters. It is {@link EncounterRule} on a wider roster than the
 * libraries': every monster the engine can play fairly, of more than {@value #LOWEST_XP} XP. The libraries keep their
 * own roster, {@link MonsterRoster#SLUGS}; nothing here changes a scenario.
 */
public final class ChallengeRule {

    /** A monster of no more XP than this is left out: a Challenge Rating of 0 gives 10 XP or none. */
    private static final int LOWEST_XP = 10;

    /** The shapes tried, in this order, for a caller who names none. */
    public static final List<Shape> SHAPES_TRIED = List.of(Shape.MIXED, Shape.PACK, Shape.SINGLE);

    private ChallengeRule() {}

    /**
     * The monsters of a fight.
     *
     * @param shape the shape that was played
     * @param groups the monsters in placement order, a leader first
     */
    public record Fight(Shape shape, List<EncounterRule.Group> groups) {}

    /**
     * The roster of these fights: by challenge rating, and within one the monsters of the libraries first, in their
     * order, then by slug.
     */
    public static MonsterRoster roster(MonsterCatalog monsters, Map<Double, Integer> xpByCr) {
        Comparator<MonsterTemplate> order = Comparator.comparingDouble(MonsterTemplate::cr)
                .thenComparingInt(monster -> placeInLibraries(monster.slug()))
                .thenComparing(MonsterTemplate::slug);
        return MonsterRoster.of(monsters.all().stream()
                .filter(monster -> MonsterRoster.ineligible(monster, xpByCr).isEmpty() && xpByCr.get(monster.cr()) > LOWEST_XP)
                .sorted(order)
                .toList(), xpByCr);
    }

    private static int placeInLibraries(String slug) {
        int place = MonsterRoster.SLUGS.indexOf(slug);
        return place < 0 ? Integer.MAX_VALUE : place;
    }

    /** A budget with {@code percent} more, or less for a negative one, as the rule can take it. */
    public static int budgetAt(long plain, int percent) {
        return (int) Math.min(Integer.MAX_VALUE, plain * (100L + percent) / 100);
    }

    /**
     * The fight of the first of these shapes that the budget affords; empty if it affords none. A party of one is met as
     * a lone hero.
     *
     * @param variant which of several monsters of equal XP is taken
     */
    public static Optional<Fight> pick(MonsterRoster roster, List<Shape> shapes, int budget, int partySize, int variant) {
        return shapes.stream()
                .map(shape -> new Fight(shape, EncounterRule.groups(roster, shape, budget, partySize, variant)))
                .filter(fight -> !fight.groups().isEmpty())
                .findFirst();
    }

    /**
     * How far the XP spent is from the plain budget, in whole percent of it: 20 means 20 % more, -4 means 4 % less.
     * Rounded half away from zero.
     */
    public static int reachedPercent(long xp, long plain) {
        long difference = (xp - plain) * 100;
        long rounded = (2 * Math.abs(difference) + plain) / (2 * plain);
        return (int) (difference < 0 ? -rounded : rounded);
    }
}
