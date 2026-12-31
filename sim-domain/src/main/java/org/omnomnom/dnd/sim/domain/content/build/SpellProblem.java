package org.omnomnom.dnd.sim.domain.content.build;

/**
 * Why a chosen spell list cannot be played as it stands.
 *
 * @param code the kind of problem, as the answer names it
 * @param list the list it is in
 * @param index the place in the list; {@link #WHOLE_LIST} for a problem of the list itself
 */
public record SpellProblem(String code, SpellList list, int index, String text) {

    public static final int WHOLE_LIST = -1;
}
