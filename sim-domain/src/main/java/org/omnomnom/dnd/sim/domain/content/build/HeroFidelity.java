package org.omnomnom.dnd.sim.domain.content.build;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Predicate;
import org.omnomnom.dnd.sim.domain.content.FeatureFidelity;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterFidelity;

/**
 * How much of a hero's class features the simulator plays, so that a result of a party can be read with the right
 * amount of trust. Read from the table of features; no fight is fought for it.
 *
 * @param tier the same three words a monster has
 * @param text one line about the hero for a person to read
 * @param held the rows of the hero's features, one for each feature
 * @param gaps those of them that miss something, the big gaps first and then by the level they hold from
 */
public record HeroFidelity(
        MonsterFidelity.Tier tier, String text, List<FeatureFidelity> held, List<FeatureFidelity> gaps) {

    /** The subclass features that are a table of spells always prepared, each of which can be said on its own. */
    public static final Set<String> SUBCLASS_SPELLS = Set.of("life-domain-spells", "devotion-oath-of-devotion-spells",
            "fiend-patron-fiend-spells", "draconic-sorcery-draconic-spells");

    private static final String ALL_PLAYED = "Every class feature that counts in a fight is played.";
    private static final String SMALL_THINGS =
            "A little weaker than at the table: only smaller things are missing.";
    private static final String MISSING_MOST = "Weaker than at the table. Missing most: ";
    private static final int NAMED = 3;

    /**
     * What stands in place of rows taken out of the way.
     *
     * @param missedMost a big thing that is missing and is named first; null if there is none
     * @param missedLess whether a smaller thing is missing
     * @param played how many big things are played that none of the other rows says
     */
    public record Instead(String missedMost, boolean missedLess, int played) {}

    public HeroFidelity {
        held = List.copyOf(held);
        gaps = List.copyOf(gaps);
    }

    /**
     * The fidelity of a hero of a class and level.
     *
     * @param rows the table of features, in the order of class and level; rows of other classes are passed over
     * @param subclass null for a hero that has none
     */
    public static HeroFidelity of(List<FeatureFidelity> rows, String classSlug, String subclass, int level) {
        Map<String, FeatureFidelity> held = new LinkedHashMap<>();
        for (FeatureFidelity row : rows) {
            boolean own = row.classSlug().equals(classSlug)
                    && (row.subclass() == null || row.subclass().equals(subclass));
            if (own && row.from() <= level) {
                held.merge(row.slug(), row, (earlier, later) -> later.from() > earlier.from() ? later : earlier);
            }
        }
        return judged(List.copyOf(held.values()), new Instead(null, false, 0));
    }

    /**
     * The same hero with some rows out of the way and other things said beside what is left, judged by the same rule.
     * The line and the tier are both drawn from what is left and what stands in.
     *
     * @param aside the rows that no longer hold
     * @param stands what is said of each kind of chosen thing, in the order in which the line names them
     */
    public HeroFidelity instead(Predicate<FeatureFidelity> aside, Instead... stands) {
        return judged(held.stream().filter(aside.negate()).toList(), stands);
    }

    /**
     * The same hero with one of its rows graded anew. A row that left what it misses to that one ({@code with}) says it
     * itself again, as the new text of that one does not say it.
     */
    public HeroFidelity regraded(FeatureFidelity anew) {
        return judged(held.stream().map(row -> regraded(row, anew)).toList());
    }

    private static FeatureFidelity regraded(FeatureFidelity row, FeatureFidelity anew) {
        if (row.slug().equals(anew.slug())) {
            return anew;
        }
        return anew.slug().equals(row.with()) ? row.standingAlone() : row;
    }

    private static HeroFidelity judged(List<FeatureFidelity> held, Instead... stands) {
        List<FeatureFidelity> gaps = new ArrayList<>(held.stream().filter(row -> row.gap() != null).toList());
        gaps.sort(Comparator.comparing((FeatureFidelity row) -> row.gap() != FeatureFidelity.Weight.MAIN)
                .thenComparingInt(FeatureFidelity::from));
        List<String> mostMissed = new ArrayList<>(
                Arrays.stream(stands).map(Instead::missedMost).filter(Objects::nonNull).toList());
        boolean anyGap = !gaps.isEmpty() || !mostMissed.isEmpty() || Arrays.stream(stands).anyMatch(Instead::missedLess);
        gaps.stream()
                .filter(row -> row.gap() == FeatureFidelity.Weight.MAIN)
                .forEach(row -> mostMissed.add(row.name()));
        long played = Arrays.stream(stands).mapToLong(Instead::played).sum()
                + held.stream().filter(row -> row.plays() == FeatureFidelity.Weight.MAIN).count();
        return new HeroFidelity(tier(played, mostMissed.size(), anyGap), textOf(mostMissed, anyGap), held, gaps);
    }

    /** Small things never decide: a hero is minimal only if more of the big things are missing than are played. */
    private static MonsterFidelity.Tier tier(long played, int missed, boolean anyGap) {
        if (!anyGap) {
            return MonsterFidelity.Tier.FULL;
        }
        return missed > played ? MonsterFidelity.Tier.MINIMAL : MonsterFidelity.Tier.PARTIAL;
    }

    /** The line about a hero, which names the first of the big things that are missing. */
    private static String textOf(List<String> mostMissed, boolean anyGap) {
        if (!anyGap) {
            return ALL_PLAYED;
        }
        if (mostMissed.isEmpty()) {
            return SMALL_THINGS;
        }
        String named = String.join(", ", mostMissed.subList(0, Math.min(NAMED, mostMissed.size())));
        int more = mostMissed.size() - NAMED;
        return MISSING_MOST + named + (more > 0 ? " and " + more + " more." : ".");
    }
}
