package org.omnomnom.dnd.sim.application.encounter;

import java.util.List;
import java.util.Map;

/**
 * What the fights of one request were like, on top of the win rate: how they ended, how long they took and what became of
 * every turn. Every number is a sum over the runs, except the shortest and the longest fight, so the answers of several
 * requests are merged by adding them field by field.
 *
 * <p>A <em>step</em> is how a fight ended: 0 won with every hero above 0 Hit Points; 1 won with somebody at 0 and nobody
 * dead; 2 won with somebody dead; 3 neither side was beaten within the round cap; 4 lost with at least one hero not dead;
 * 5 lost with every hero dead.
 *
 * @param ladder the fights of each step, six numbers that add up to the runs
 * @param rounds the rounds begun
 * @param endedIn how many fights ended in each round
 * @param nodes one per hero, under its id, and one per kind of monster, under its slug: the monsters of a kind are summed
 */
public record Story(List<Integer> ladder, Rounds rounds, EndedIn endedIn, Map<String, Node> nodes) {

    /**
     * @param sum the rounds of all runs
     * @param min the rounds of the shortest fight
     * @param max the rounds of the longest
     */
    public record Rounds(int sum, int min, int max) {}

    /** By the round in which a fight ended: how many were won, lost, and left undecided by the round cap. */
    public record EndedIn(Map<Integer, Integer> won, Map<Integer, Integer> lost, Map<Integer, Integer> undecided) {}

    /**
     * One hero, or one kind of monster. A turn <em>came</em> whenever the order reached the creature while the fight went
     * on; it is then exactly one of attacked, helpedOnly, other, lost, down and dead. The first three are the turns it
     * acted.
     *
     * @param came turns that came
     * @param acted turns it was free to act in
     * @param attacked acted turns with a deed aimed at the other side, whether it also helped or not
     * @param helpedOnly acted turns with a deed that helps a companion and none aimed at the other side
     * @param helped acted turns with a deed that helps a companion
     * @param other every other acted turn: moving, a deed on itself only, nothing
     * @param lost turns that a condition or somebody's command denied
     * @param down turns at 0 Hit Points, or that what came at their start brought there
     * @param dead turns of one that was dead
     * @param struckBack turns counted as attacked in which it hurt one of the other side that had hurt it since its
     *     previous turn
     * @param wentDownFights fights in which one of this node was brought to 0 Hit Points
     * @param firstDownRoundSum over those fights, the round of the first time
     * @param downBeforeFirstTurnFights fights in which one of this node was brought to 0 Hit Points before it had acted
     * @param broughtDown how many of the other side its damage brought from above 0 to 0 Hit Points, or killed outright
     * @param fallen how often one of this node was brought from above 0 Hit Points to 0 or killed
     * @param hpLost the Hit Points it really lost, after its defenses and Temporary Hit Points
     * @param firstTurn for each step, the fights in which one of this node had at least one acted turn
     */
    public record Node(int came, int acted, int attacked, int helpedOnly, int helped, int other, int lost, int down, int dead,
            int struckBack, int wentDownFights, int firstDownRoundSum, int downBeforeFirstTurnFights, int broughtDown, int fallen,
            int hpLost, List<Integer> firstTurn) {}
}
