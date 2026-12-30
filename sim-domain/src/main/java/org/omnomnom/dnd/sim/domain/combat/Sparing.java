package org.omnomnom.dnd.sim.domain.combat;

/**
 * How far a creature goes out of its way to place an area: as far as it takes to spare its own side, and no farther. The texts let everybody
 * choose any point, and a monster may walk to the best place for its breath. That both always do so changes who wins by so much that it is
 * to come with fights that are made for it. Until then it is held back here and nowhere else, by one limit that has two sides and falls as
 * one: whoever looks for the best place for its own sake {@linkplain #looksFurther looks further} every time, and a place {@linkplain #worthOfGoing is
 * worth} all that is won there.
 */
public final class Sparing {

    private Sparing() {}

    /**
     * Whether a creature looks beyond an aim at an opponent from where it stands.
     *
     * @param friendInTheWay whether that would catch somebody of its own side
     */
    public static boolean looksFurther(boolean friendInTheWay) {
        return friendInTheWay;
    }

    /**
     * What it is worth to go somewhere else to use an area: no more than the use would be where the creature stands with nobody of its own
     * side in the way. So it never goes for the sake of another opponent.
     *
     * @param won what the area does to opponents from there
     * @param lost what it does to the own side
     * @param wonFromHere the most it does to opponents from where the creature stands
     */
    public static double worthOfGoing(double won, double lost, double wonFromHere) {
        return Math.min(won, wonFromHere) - lost;
    }
}
