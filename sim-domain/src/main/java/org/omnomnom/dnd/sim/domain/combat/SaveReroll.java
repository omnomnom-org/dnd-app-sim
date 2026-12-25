package org.omnomnom.dnd.sim.domain.combat;

/**
 * A failed saving throw that is rolled again (Indomitable). The new roll counts, whatever it comes to.
 *
 * @param name what the log calls what allows it
 * @param bonus added to the new roll, beside what the first had
 */
public record SaveReroll(String name, int bonus) {}
