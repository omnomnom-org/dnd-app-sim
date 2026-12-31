package org.omnomnom.dnd.sim.domain.content.build;

/**
 * Why a named background or feat cannot be played as it stands.
 *
 * @param code the kind of problem, as the answer names it
 * @param feat the place of the feat among those named; {@link #BACKGROUND} for a problem of the background
 * @param part the part of it that is at fault, such as {@code level} or {@code choices.raise}; empty for the whole entry
 */
public record FeatProblem(String code, int feat, String part, String text) {

    public static final int BACKGROUND = -1;
}
