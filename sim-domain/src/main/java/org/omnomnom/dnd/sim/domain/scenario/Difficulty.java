package org.omnomnom.dnd.sim.domain.scenario;

import java.util.Optional;
import org.omnomnom.dnd.sim.domain.core.Coded;

/**
 * How hard an encounter is meant to be, in ascending order. Low, Moderate and High are the three difficulties of the
 * 2024 rules, each with an XP budget per character ({@link XpBudget}). {@link #EASY} is not one of them: it is the
 * simulator's own step, half the Low budget, and exists for the lone hero, who is one character with one turn a
 * round.
 */
public enum Difficulty implements Coded {
    EASY("easy", 3),
    LOW("low", 0),
    MODERATE("moderate", 1),
    HIGH("high", 2);

    private final String code;
    private final int rotation;

    Difficulty(String code, int rotation) {
        this.code = code;
        this.rotation = rotation;
    }

    @Override
    public String code() {
        return code;
    }

    /**
     * Which of several equal candidates of the roster an encounter of this difficulty takes ({@link EncounterRule}). It
     * is a fixed number of the difficulty and not its place in the order, so that a difficulty added later changes no
     * scenario of the others: Low 0, Moderate 1, High 2, and Easy, which came last, 3.
     */
    public int rotation() {
        return rotation;
    }

    /** The difficulty one step down, or empty for the lowest. */
    public Optional<Difficulty> below() {
        return ordinal() == 0 ? Optional.empty() : Optional.of(values()[ordinal() - 1]);
    }
}
