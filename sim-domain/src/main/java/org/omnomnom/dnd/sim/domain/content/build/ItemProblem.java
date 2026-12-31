package org.omnomnom.dnd.sim.domain.content.build;

/**
 * Why a named magic item cannot be played as it stands.
 *
 * @param code the kind of problem, as the answer names it
 * @param item the place of the item among those named; {@link #ALL} for a problem of the list as a whole
 * @param part the part of the entry that is at fault, such as {@code item} or {@code choices.on}; empty for the list
 */
public record ItemProblem(String code, int item, String part, String text) {

    public static final int ALL = -1;
}
