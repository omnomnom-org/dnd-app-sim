package org.omnomnom.dnd.sim.domain.combat;

/**
 * Something a creature may be able to use only so many times: a save action or a special move. It is known by its name, in the
 * random streams, in the events and in what is counted against its limit.
 */
public sealed interface Limited permits SaveAction, SpecialMove {

    String name();

    SaveAction.Usage usage();

    /** Whether using it is casting a spell, which a creature that is barred from spells cannot. */
    default boolean isASpell() {
        return false;
    }
}
