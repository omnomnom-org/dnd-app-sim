package org.omnomnom.dnd.sim.domain.content.spell;

import java.util.Set;

/**
 * A spell of the reference data.
 *
 * @param level 0 for a cantrip
 * @param classes the classes whose spell list holds it
 * @param grade how much of it the simulator plays, as far as a hero holds it
 * @param text what the person should know of that grade
 */
public record SpellEntry(String slug, String name, int level, Set<String> classes, SpellGrade grade, String text) {

    /** The text of a spell nothing is written about. */
    public static final String NOT_PLAYED_TEXT = "The simulator does not play this spell yet.";

    public SpellEntry {
        classes = Set.copyOf(classes);
    }

    /** The same spell with another grade and text. */
    public SpellEntry graded(SpellGrade otherGrade, String otherText) {
        return new SpellEntry(slug, name, level, classes, otherGrade, otherText);
    }
}
