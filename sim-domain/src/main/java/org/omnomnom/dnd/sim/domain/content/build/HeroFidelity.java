package org.omnomnom.dnd.sim.domain.content.build;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.omnomnom.dnd.sim.domain.content.FeatureFidelity;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterFidelity;

/**
 * How much of a hero's class features the simulator plays, so that a result of a party can be read with the right
 * amount of trust. Read from the table of features; no fight is fought for it.
 *
 * @param tier the same three words a monster has
 * @param text one line about the hero for a person to read
 * @param gaps the rows of the hero's features that miss something, the big gaps first and then by the level they hold
 *     from
 */
public record HeroFidelity(MonsterFidelity.Tier tier, String text, List<FeatureFidelity> gaps) {

    private static final String ALL_PLAYED = "Every class feature that counts in a fight is played.";
    private static final String SMALL_THINGS =
            "A little weaker than at the table: only smaller things are missing.";
    private static final String MISSING_MOST = "Weaker than at the table. Missing most: ";
    private static final int NAMED = 3;

    public HeroFidelity {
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
        List<FeatureFidelity> gaps = new ArrayList<>(held.values().stream().filter(row -> row.gap() != null).toList());
        gaps.sort(Comparator.comparing((FeatureFidelity row) -> row.gap() != FeatureFidelity.Weight.MAIN)
                .thenComparingInt(FeatureFidelity::from));
        List<String> mostMissed = gaps.stream()
                .filter(row -> row.gap() == FeatureFidelity.Weight.MAIN)
                .map(FeatureFidelity::name)
                .toList();
        return new HeroFidelity(tier(held.values().stream().toList(), mostMissed.size(), gaps.isEmpty()),
                textOf(mostMissed, !gaps.isEmpty()), gaps);
    }

    /** Small things never decide: a hero is minimal only if more of the big things are missing than are played. */
    private static MonsterFidelity.Tier tier(List<FeatureFidelity> held, int missed, boolean nothingMissing) {
        if (nothingMissing) {
            return MonsterFidelity.Tier.FULL;
        }
        long played = held.stream().filter(row -> row.plays() == FeatureFidelity.Weight.MAIN).count();
        return missed > played ? MonsterFidelity.Tier.MINIMAL : MonsterFidelity.Tier.PARTIAL;
    }

    /**
     * The line about a hero.
     *
     * @param mostMissed the names of the big things that are missing, the first of which are named
     * @param anyGap whether anything at all is missing
     */
    public static String textOf(List<String> mostMissed, boolean anyGap) {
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
