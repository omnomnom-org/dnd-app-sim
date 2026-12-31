package org.omnomnom.dnd.sim.domain.core;

/** How defenses reduce incoming damage of a type. */
public enum DamageResponse {
    NORMAL,
    RESISTANT,
    VULNERABLE,
    /** Both at once: halved, rounded down, and then doubled. */
    RESISTANT_AND_VULNERABLE,
    IMMUNE
}
