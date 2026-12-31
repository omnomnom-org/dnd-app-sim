package org.omnomnom.dnd.sim.domain.content.build;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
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
 * always raises what it is best at. A person who names a background or feats chooses instead, for what is named
 * ({@link #walk}); the rest keeps to the rule.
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

    /**
     * The ability a class goes by first, which gets the increase where two scores are equal, for a hero who names a
     * background or a feat or was created with its own scores.
     */
    private static final Map<String, Ability> MAIN_ABILITY = Map.ofEntries(
            Map.entry("barbarian", Ability.STR), Map.entry("bard", Ability.CHA), Map.entry("cleric", Ability.WIS),
            Map.entry("druid", Ability.WIS), Map.entry("fighter", Ability.STR), Map.entry("monk", Ability.DEX),
            Map.entry("paladin", Ability.STR), Map.entry("ranger", Ability.DEX), Map.entry("rogue", Ability.DEX),
            Map.entry("sorcerer", Ability.CHA), Map.entry("warlock", Ability.CHA), Map.entry("wizard", Ability.INT));

    /**
     * One thing that raised scores, or took the place of one that would have.
     *
     * @param level the class level whose feat it is; null for the background and for a feat from elsewhere
     * @param feat the feat; null for the +2 and +1 of the rule where no background was named
     * @param choice what the person named of it; null where the rule chose
     * @param raised the abilities that went up, each once for each point it gained
     * @param lost the points that did not fit below the maximum
     * @param before the scores just before it
     */
    public record Step(FeatChoice.Source from, Integer level, Feat feat, FeatChoice choice, List<Ability> raised, int lost,
            AbilityScores before) {

        public Step {
            raised = List.copyOf(raised);
        }
    }

    /**
     * The scores a hero comes to, and how.
     *
     * @param scores without what a class feature adds ({@link #withClassFeatures})
     * @param steps the background, then the feats of the class by level, then the others
     */
    public record Walk(AbilityScores scores, List<Step> steps) {

        public Walk {
            steps = List.copyOf(steps);
        }
    }

    private AbilityProgression() {}

    /**
     * The scores of a hero at a level.
     *
     * @param base the scores at creation, before the background
     * @param featLevels the levels at which the hero's class grants a feat
     */
    public static AbilityScores at(AbilityScores base, List<Integer> featLevels, int level) {
        Map<Ability, Integer> scores = toMap(base);
        applyBackground(scores, List.of());
        long feats = featLevels.stream().filter(l -> l <= level).count();
        for (long i = 0; i < feats; i++) {
            applyImprovement(scores, List.of());
        }
        return fromMap(scores);
    }

    /**
     * The same, step by step, with what a person named in the place of the rule: its background, the feat of each level
     * that was named (one that raises nothing raises nothing, and the hero does not get the increase beside it), and
     * then what it has from elsewhere. With {@link FeatChoices#NONE} the scores are those of {@link #at}.
     */
    public static Walk walk(AbilityScores base, FeatChoices choices, ClassInfo classInfo, int level) {
        return walk(base, choices, classInfo, level, !FeatChoices.NONE.equals(choices));
    }

    /**
     * The walk of a hero with these choices, from the scores it was created with if it has its own, else from those of
     * its build. A hero with its own scores has equal ones served as one that names a background or a feat does, whether
     * it names any or not: rolled scores are often equal, those of an array never.
     *
     * @param build the scores its build assigns
     */
    public static Walk walk(AbilityScores build, HeroChoices choices, ClassInfo classInfo, int level) {
        boolean byClass = choices.baseScores() != null || !FeatChoices.NONE.equals(choices.feats());
        return walk(choices.startingFrom(build), choices.feats(), classInfo, level, byClass);
    }

    /** @param byClass whether equal scores go to the class's ability and Constitution before the order of a build */
    private static Walk walk(AbilityScores base, FeatChoices choices, ClassInfo classInfo, int level, boolean byClass) {
        List<Ability> ties = byClass
                ? List.of(MAIN_ABILITY.getOrDefault(classInfo.slug(), Ability.STR), Ability.CON)
                : List.of();
        Map<Ability, Integer> scores = toMap(base);
        List<Step> steps = new ArrayList<>();
        steps.add(backgroundStep(scores, choices, ties));
        classInfo.featLevels().stream().filter(l -> l <= level).sorted().forEach(l -> steps.add(levelStep(scores, choices, l, ties)));
        choices.feats().stream()
                .filter(choice -> choice.from() == FeatChoice.Source.OTHER || choice.from() == FeatChoice.Source.SPECIES)
                .forEach(choice -> steps.add(namedStep(scores, choice, null)));
        return new Walk(fromMap(scores), steps);
    }

    private static Step backgroundStep(Map<Ability, Integer> scores, FeatChoices choices, List<Ability> ties) {
        AbilityScores before = fromMap(scores);
        BackgroundChoice background = choices.background();
        if (background == null) {
            List<Ability> raised = applyBackground(scores, ties);
            return new Step(FeatChoice.Source.BACKGROUND, null, null, null, raised, 0, before);
        }
        List<Ability> raised = apply(scores, background.raise(), MAX_SCORE);
        FeatChoice own = choices.feats().stream()
                .filter(choice -> choice.from() == FeatChoice.Source.BACKGROUND)
                .findFirst().orElse(null);
        return new Step(FeatChoice.Source.BACKGROUND, null, background.background().feat(), own, raised,
                background.raise().size() - raised.size(), before);
    }

    private static Step levelStep(Map<Ability, Integer> scores, FeatChoices choices, int level, List<Ability> ties) {
        FeatChoice named = choices.feats().stream()
                .filter(choice -> choice.from() == FeatChoice.Source.CLASS && Integer.valueOf(level).equals(choice.level()))
                .findFirst().orElse(null);
        if (named != null) {
            return namedStep(scores, named, level);
        }
        AbilityScores before = fromMap(scores);
        List<Ability> raised = applyImprovement(scores, ties);
        return new Step(FeatChoice.Source.CLASS, level, Feat.ABILITY_SCORE_IMPROVEMENT, null, raised, 0, before);
    }

    private static Step namedStep(Map<Ability, Integer> scores, FeatChoice choice, Integer level) {
        AbilityScores before = fromMap(scores);
        List<Ability> raised = apply(scores, choice.raise(), choice.feat().raise().maximum());
        return new Step(choice.from(), level, choice.feat(), choice, raised, choice.raise().size() - raised.size(), before);
    }

    /** Raise each named ability by 1 where it is below the maximum; what went up. */
    private static List<Ability> apply(Map<Ability, Integer> scores, List<Ability> named, int maximum) {
        List<Ability> raised = new ArrayList<>();
        for (Ability ability : named) {
            raised.addAll(raise(scores, ability, 1, maximum));
        }
        return raised;
    }

    /**
     * The scores with what a feature of the hero's class adds to them, when the class has such a feature at this level.
     * It comes after the feats, which stop at {@link #MAX_SCORE}.
     */
    public static AbilityScores withClassFeatures(AbilityScores scores, ClassInfo classInfo, int level) {
        Map<Ability, Integer> out = toMap(scores);
        RAISED_BY_FEATURE.forEach((feature, raised) -> {
            if (classInfo.hasFeature(feature, level)) {
                raised.forEach(ability -> raise(out, ability, CLASS_FEATURE_INCREASE, CLASS_FEATURE_MAXIMUM));
            }
        });
        return fromMap(out);
    }

    /** A background fitted to the hero: +2 to its highest score and +1 to its second highest. */
    private static List<Ability> applyBackground(Map<Ability, Integer> scores, List<Ability> ties) {
        List<Ability> ranked = ranked(scores, Integer.MAX_VALUE, ties);
        List<Ability> raised = new ArrayList<>(raise(scores, ranked.get(0), 2, MAX_SCORE));
        raised.addAll(raise(scores, ranked.get(1), 1, MAX_SCORE));
        return raised;
    }

    /**
     * One Ability Score Improvement: +2 to the highest score below 20, or, when that score is 19, +1 to it and +1 to
     * the next highest below 20. A hero with every score at 20 gains nothing.
     */
    private static List<Ability> applyImprovement(Map<Ability, Integer> scores, List<Ability> ties) {
        List<Ability> ranked = ranked(scores, MAX_SCORE - 1, ties);
        if (ranked.isEmpty()) {
            return List.of();
        }
        Ability best = ranked.get(0);
        if (scores.get(best) <= MAX_SCORE - 2) {
            return raise(scores, best, 2, MAX_SCORE);
        }
        List<Ability> raised = new ArrayList<>(raise(scores, best, 1, MAX_SCORE));
        if (ranked.size() > 1) {
            raised.addAll(raise(scores, ranked.get(1), 1, MAX_SCORE));
        }
        return raised;
    }

    /**
     * The abilities whose score is at most {@code ceiling}, highest score first. Equal scores go to those of
     * {@code ties} first, in that order, and else keep the order in which a build assigns its scores: Strength,
     * Dexterity, Constitution, Intelligence, Wisdom, Charisma.
     */
    private static List<Ability> ranked(Map<Ability, Integer> scores, int ceiling, List<Ability> ties) {
        List<Ability> out = new ArrayList<>();
        for (Ability a : Ability.values()) {
            if (scores.get(a) <= ceiling) {
                out.add(a);
            }
        }
        Comparator<Ability> highestFirst = Comparator.comparing(scores::get, Comparator.reverseOrder());
        out.sort(highestFirst.thenComparingInt(a -> ties.contains(a) ? ties.indexOf(a) : ties.size())); // a stable sort
        return out;
    }

    /**
     * Raise a score by up to {@code by}, never above the maximum and never lowering one that is already above it (a boon's
     * score beside an increase that stops at 20). The ability once for each point it gained.
     */
    private static List<Ability> raise(Map<Ability, Integer> scores, Ability ability, int by, int maximum) {
        int old = scores.get(ability);
        int next = Math.clamp((long) old + by, old, Math.max(old, maximum));
        scores.put(ability, next);
        return Collections.nCopies(next - old, ability);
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
