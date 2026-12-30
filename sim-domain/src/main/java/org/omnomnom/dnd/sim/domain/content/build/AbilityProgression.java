package org.omnomnom.dnd.sim.domain.content.build;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import org.omnomnom.dnd.sim.domain.content.ClassInfo;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;

/**
 * How a hero's ability scores grow from the scores it was given at creation: a background, then an Ability Score
 * Improvement at every level at which its class grants a feat, and at last what a class feature of level 20 adds.
 * Which scores rise by the first two is a fixed function of the scores themselves, not a choice of the build: the hero
 * always raises what it is best at. It becomes a choice when feats are modelled.
 *
 * <p>From the seed: the Ability Score Improvement feat reads "Increase one ability score of your choice by 2, or
 * increase two ability scores of your choice by 1. This feat can't increase an ability score above 20."
 *
 * <p>Not from the seed: the background. That it raises the highest score by 2 and the second highest by 1 is an
 * assumption of the simulator, a background chosen to fit the class. The seed's four backgrounds each offer three
 * abilities and cannot supply every pair (none has Strength with Charisma, or Dexterity with Wisdom).
 */
public final class AbilityProgression {

    /** No feat or background raises a score above this. */
    public static final int MAX_SCORE = 20;

    /** What Primal Champion and Body and Mind add to each of their two scores: "increase by 4, to a maximum of 25". */
    private static final int CLASS_FEATURE_INCREASE = 4;

    private static final int CLASS_FEATURE_MAXIMUM = 25;

    /** The class features that raise ability scores, by the seed's slug, and the scores they raise. */
    private static final Map<String, List<Ability>> RAISED_BY_FEATURE = Map.of(
            "barbarian-primal-champion", List.of(Ability.STR, Ability.CON),
            "monk-body-and-mind", List.of(Ability.DEX, Ability.WIS));

    private AbilityProgression() {}

    /**
     * The scores of a hero at a level.
     *
     * @param base the scores at creation, before the background
     * @param featLevels the levels at which the hero's class grants a feat
     */
    public static AbilityScores at(AbilityScores base, List<Integer> featLevels, int level) {
        Map<Ability, Integer> scores = toMap(base);
        applyBackground(scores);
        long feats = featLevels.stream().filter(l -> l <= level).count();
        for (long i = 0; i < feats; i++) {
            applyImprovement(scores);
        }
        return fromMap(scores);
    }

    /**
     * The scores with what a feature of the hero's class adds to them, when the class has such a feature at this level.
     * It comes after the feats, which stop at {@link #MAX_SCORE}.
     */
    public static AbilityScores withClassFeatures(AbilityScores scores, ClassInfo classInfo, int level) {
        Map<Ability, Integer> out = toMap(scores);
        RAISED_BY_FEATURE.forEach((feature, raised) -> {
            if (classInfo.hasFeature(feature, level)) {
                raised.forEach(ability -> out.put(ability, Math.min(CLASS_FEATURE_MAXIMUM, out.get(ability) + CLASS_FEATURE_INCREASE)));
            }
        });
        return fromMap(out);
    }

    /** A background fitted to the hero: +2 to its highest score and +1 to its second highest. */
    private static void applyBackground(Map<Ability, Integer> scores) {
        List<Ability> ranked = ranked(scores, Integer.MAX_VALUE);
        raise(scores, ranked.get(0), 2);
        raise(scores, ranked.get(1), 1);
    }

    /**
     * One Ability Score Improvement: +2 to the highest score below 20, or, when that score is 19, +1 to it and +1 to
     * the next highest below 20. A hero with every score at 20 gains nothing.
     */
    private static void applyImprovement(Map<Ability, Integer> scores) {
        List<Ability> ranked = ranked(scores, MAX_SCORE - 1);
        if (ranked.isEmpty()) {
            return;
        }
        Ability best = ranked.get(0);
        if (scores.get(best) <= MAX_SCORE - 2) {
            raise(scores, best, 2);
            return;
        }
        raise(scores, best, 1);
        if (ranked.size() > 1) {
            raise(scores, ranked.get(1), 1);
        }
    }

    /**
     * The abilities whose score is at most {@code ceiling}, highest score first. Equal scores keep the order in which a
     * build assigns its scores: Strength, Dexterity, Constitution, Intelligence, Wisdom, Charisma.
     */
    private static List<Ability> ranked(Map<Ability, Integer> scores, int ceiling) {
        List<Ability> out = new ArrayList<>();
        for (Ability a : Ability.values()) {
            if (scores.get(a) <= ceiling) {
                out.add(a);
            }
        }
        out.sort((a, b) -> Integer.compare(scores.get(b), scores.get(a))); // stable: ties keep the order above
        return out;
    }

    private static void raise(Map<Ability, Integer> scores, Ability ability, int by) {
        scores.put(ability, Math.min(MAX_SCORE, scores.get(ability) + by));
    }

    private static Map<Ability, Integer> toMap(AbilityScores scores) {
        Map<Ability, Integer> out = new EnumMap<>(Ability.class);
        for (Ability a : Ability.values()) {
            out.put(a, scores.get(a));
        }
        return out;
    }

    private static AbilityScores fromMap(Map<Ability, Integer> s) {
        return AbilityScores.of(s.get(Ability.STR), s.get(Ability.DEX), s.get(Ability.CON), s.get(Ability.INT), s.get(Ability.WIS),
                s.get(Ability.CHA));
    }
}
