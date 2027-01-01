package org.omnomnom.dnd.sim.domain.combat;

/**
 * The mastery property of a weapon: what a hero who has learned to use it can do with an attack beside its damage. Which weapon
 * has which the seed says; who can use which, the compiler of a hero. An attack carries the property
 * ({@link AttackProfile.Wielding}), and {@link WeaponMasteries} plays it.
 */
public enum Mastery {
    /** A hit of a melee attack is followed by an attack on a second creature beside the first, once a turn. */
    CLEAVE,
    /** A miss still deals the damage of the ability modifier. */
    GRAZE,
    /** The extra attack of a Light weapon is made as part of the Attack action. Not played: nobody fights with two weapons. */
    NICK,
    /** A hit pushes a creature that is Large or smaller 10 feet straight away. */
    PUSH,
    /** A hit gives the creature Disadvantage on its next attack roll. */
    SAP,
    /** A hit that hurts takes 10 feet off the creature's Speed. */
    SLOW,
    /** A hit asks a Constitution save, and a failure knocks the creature Prone. */
    TOPPLE,
    /** A hit that hurts gives Advantage on the attacker's next attack roll against the creature. */
    VEX;

    /** Whether a fight does anything with this property. */
    public boolean isPlayed() {
        return this != NICK;
    }
}
