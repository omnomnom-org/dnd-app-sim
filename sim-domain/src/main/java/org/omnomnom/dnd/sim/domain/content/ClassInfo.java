package org.omnomnom.dnd.sim.domain.content;

import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.omnomnom.dnd.sim.domain.core.Ability;

/**
 * A class's hit die, saving-throw proficiencies, feat levels, training and feature levels, resolved from the seeds.
 *
 * @param featLevels the class levels at which the class grants a feat (Ability Score Improvement, and the Epic Boon),
 *     lowest first
 * @param training the armor it may wear and the weapons it is proficient with
 * @param featureLevels the class level at which each feature of the class and of its subclasses is gained, by the
 *     feature's slug in the seed (for example {@code champion-superior-critical})
 */
public record ClassInfo(
        String slug, int hitDieSides, List<Ability> saveProficiencies, List<Integer> featLevels, ClassTraining training,
        Map<String, Integer> featureLevels) {

    public ClassInfo {
        saveProficiencies = List.copyOf(saveProficiencies);
        featLevels = List.copyOf(featLevels);
        featureLevels = Map.copyOf(featureLevels);
    }

    /** A class that grants no feat and no feature at any level and is trained with everything, for tests and tools. */
    public ClassInfo(String slug, int hitDieSides, List<Ability> saveProficiencies) {
        this(slug, hitDieSides, saveProficiencies, List.of(), ClassTraining.EVERYTHING, Map.of());
    }

    /** Whether a member of the class (and of the subclass the feature belongs to) has the feature at a level. */
    public boolean hasFeature(String featureSlug, int level) {
        Integer gained = featureLevels.get(featureSlug);
        return gained != null && gained <= level;
    }

    /** The saving-throw proficiencies as a set (empty-safe, unlike {@code EnumSet.copyOf}). */
    public static Set<Ability> saveSet(ClassInfo c) {
        Set<Ability> set = EnumSet.noneOf(Ability.class);
        set.addAll(c.saveProficiencies());
        return set;
    }
}
