package org.omnomnom.dnd.sim.domain.scenario;

import java.util.Optional;
import org.omnomnom.dnd.sim.domain.core.Coded;

/**
 * How hard an encounter is meant to be, in ascending order. Low, Moderate and High are the three difficulties of the
 * 2024 rules, each with an XP budget per character ({@link XpBudget}). {@link #EASY} and {@link #ABOVE_HIGH} are not
 * among them: they are the simulator's own steps, for its own test fights. Easy is half the Low budget and exists for
 * the lone hero, who is one character with one turn a round. Above High is a quarter more than the High budget; the
 * party library has it at levels 5 and 11, and a challenge cannot name it.
 */
public enum Difficulty implements Coded {
    EASY("easy", 3),
    LOW("low", 0),
    MODERATE("moderate", 1),
    HIGH("high", 2),
    ABOVE_HIGH("above-high", 4);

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
     * scenario of the others: Low 0, Moderate 1, High 2, Easy, which came after them, 3, and Above High 4.
     */
    public int rotation() {
        return rotation;
    }

    /** The difficulty one step down, or empty for the lowest. */
    public Optional<Difficulty> below() {
        return ordinal() == 0 ? Optional.empty() : Optional.of(values()[ordinal() - 1]);
    }
}
