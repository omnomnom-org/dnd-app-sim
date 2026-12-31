package org.omnomnom.dnd.sim.domain.combat;

/**
 * A failed saving throw that is rolled again (Indomitable, Countercharm). The new roll counts, whatever it comes to.
 *
 * @param name what the log calls what allows it
 * @param bonus added to the new roll, beside what the first had
 * @param withAdvantage the new roll has Advantage, beside what the first had
 */
public record SaveReroll(String name, int bonus, boolean withAdvantage) {

    /** A new roll with this bonus and nothing else that the first had not. */
    public SaveReroll(String name, int bonus) {
        this(name, bonus, false);
    }
}
