package org.omnomnom.dnd.sim.domain.content.spell;

import org.omnomnom.dnd.sim.domain.core.Coded;

/** How much of a spell, or of a class feature, the simulator plays. */
public enum SpellGrade implements Coded {
    FULL("full"),
    PARTIAL("partial"),
    NOT_PLAYED("not-played"),
    NO_EFFECT("no-effect");

    private final String code;

    SpellGrade(String code) {
        this.code = code;
    }

    @Override
    public String code() {
        return code;
    }

    /** Whether the engine does something with a spell of this grade. */
    public boolean isPlayed() {
        return this == FULL || this == PARTIAL;
    }
}
