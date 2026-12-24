package org.omnomnom.dnd.sim.domain.dice;

/**
 * What bears on one d20 roll: whether anything gives it Advantage, and whether anything gives it Disadvantage. Every
 * source is gathered here first and the two are netted once, at the end ({@link #net}). Netting source by source goes
 * wrong as soon as a third one is there: Disadvantage and Advantage make a plain roll, and one more Advantage on top of
 * that plain roll would count again.
 *
 * <p>The rule is not in the seed; the 2024 rules as remembered: "If circumstances cause a roll to have both Advantage
 * and Disadvantage, you are considered to have neither of them, and you roll one d20. This is true even if multiple
 * circumstances impose Disadvantage and only one grants Advantage or vice versa."
 *
 * @param advantage at least one source gives the roll Advantage
 * @param disadvantage at least one source gives the roll Disadvantage
 */
public record Circumstances(boolean advantage, boolean disadvantage) {

    /** Nothing bears on the roll. */
    public static final Circumstances NONE = new Circumstances(false, false);

    /** One source of Advantage when {@code holds}, else nothing. */
    public static Circumstances advantageIf(boolean holds) {
        return new Circumstances(holds, false);
    }

    /** One source of Disadvantage when {@code holds}, else nothing. */
    public static Circumstances disadvantageIf(boolean holds) {
        return new Circumstances(false, holds);
    }

    /** These sources and those of {@code others} together, still not netted. */
    public Circumstances and(Circumstances others) {
        return new Circumstances(advantage || others.advantage, disadvantage || others.disadvantage);
    }

    /** How the roll is made once every source is in: with neither when both are there, however many there are of each. */
    public Advantage net() {
        if (advantage == disadvantage) {
            return Advantage.NORMAL;
        }
        return advantage ? Advantage.ADVANTAGE : Advantage.DISADVANTAGE;
    }
}
