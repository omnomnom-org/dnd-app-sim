package org.omnomnom.dnd.sim.domain.content.build;

import org.omnomnom.dnd.sim.domain.content.ClassInfo;

/**
 * What a hero is in one class: the class, the subclass it chose and the number of its levels in that class. Every class
 * feature asks here whether the hero has it, so that the level the seed gives a feature is held against the level in the
 * feature's class. A hero of one class has as many levels in it as it has levels.
 *
 * @param subclass the subclass slug (for example {@code champion}); may be null
 * @param level the levels in this class
 */
public record ClassLevel(ClassInfo classInfo, String subclass, int level) {

    /** Whether the hero has this feature of its class. */
    public boolean has(String feature) {
        return classInfo.hasFeature(feature, level);
    }

    /** Whether the hero is of that subclass and has this feature of it. */
    public boolean has(String ofSubclass, String feature) {
        return ofSubclass.equals(subclass) && has(feature);
    }
}
