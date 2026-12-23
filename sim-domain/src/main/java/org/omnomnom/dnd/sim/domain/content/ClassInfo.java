package org.omnomnom.dnd.sim.domain.content;

import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import org.omnomnom.dnd.sim.domain.core.Ability;

/**
 * A class's hit die, saving-throw proficiencies, feat levels and training, resolved from the seeds.
 *
 * @param featLevels the class levels at which the class grants a feat (Ability Score Improvement, and the Epic Boon),
 *     lowest first
 * @param training the armor it may wear and the weapons it is proficient with
 */
public record ClassInfo(String slug, int hitDieSides, List<Ability> saveProficiencies, List<Integer> featLevels, ClassTraining training) {

    public ClassInfo {
        saveProficiencies = List.copyOf(saveProficiencies);
        featLevels = List.copyOf(featLevels);
    }

    /** A class that grants no feat at any level and is trained with everything, for tests and tools. */
    public ClassInfo(String slug, int hitDieSides, List<Ability> saveProficiencies) {
        this(slug, hitDieSides, saveProficiencies, List.of(), ClassTraining.EVERYTHING);
    }

    /** The saving-throw proficiencies as a set (empty-safe, unlike {@code EnumSet.copyOf}). */
    public static Set<Ability> saveSet(ClassInfo c) {
        Set<Ability> set = EnumSet.noneOf(Ability.class);
        set.addAll(c.saveProficiencies());
        return set;
    }
}
