package org.omnomnom.dnd.sim.application.encounter;

import java.util.List;
import java.util.Map;

/**
 * What the fights of one request were like, on top of the win rate: how they ended, how long they took, what became of
 * every turn, who did what to whom, with which deeds, and how the Hit Points went. Every number is a sum over the runs,
 * except the shortest and the longest fight and the maximum Hit Points, so the answers of several requests are merged by
 * adding them: the links by their two nodes, the deeds by node and name, and the courses entry by entry.
 *
 * <p>A <em>step</em> is how a fight ended: 0 won with every hero above 0 Hit Points; 1 won with somebody at 0 and nobody
 * dead; 2 won with somebody dead; 3 neither side was beaten within the round cap; 4 lost with at least one hero not dead;
 * 5 lost with every hero dead.
 *
 * @param ladder the fights of each step, six numbers that add up to the runs
 * @param rounds the rounds begun
 * @param endedIn how many fights ended in each round
 * @param nodes one per hero, under its id, and one per kind of monster, under its slug: the monsters of a kind are summed
 * @param links one for each pair of nodes with a number above 0
 * @param deeds what each node used
 * @param hp the Hit Points of the two sides, round by round
 * @param facts what was seen in how many fights of each step, for a comparison of the better fights with the worse; added
 *     over several requests by kind, a and b
 * @param course what happened in which round, in how many fights; added by what, who, deed and round
 * @param examples for each step that occurred, one fight from the middle of it; the examples of several requests are not
 *     added
 */
public record Story(
        List<Integer> ladder, Rounds rounds, EndedIn endedIn, Map<String, Node> nodes, List<Link> links, List<Deed> deeds, Hp hp,
        List<Fact> facts, List<Moment> course, List<Example> examples) {

    /**
     * Something that was so in some of the fights. It says what was seen together with how the fights ended, not what caused
     * what. Only {@code before} is fixed when a fight starts: an opening is chosen when the turn comes, from what has happened
     * by then, and what it reaches depends on who still stands. {@code kind} is one of:
     *
     * <ul>
     * <li>{@code before}: the turn of the hero {@code a} comes before the turn of any monster of the kind {@code b}, in the
     *     order that Initiative fixed; it does not matter whether the fight lasts as long as that. Out of all fights.
     * <li>{@code open}: on the first turn the node {@code a} had to act in (a kind of monsters: the first of them that had
     *     one), the first deed aimed at the other side was {@code b}. Help, deeds on oneself, spells that mark (Hunter's
     *     Mark, Hex), reactions, opportunity attacks and legendary actions are no such deed; a turn without one counts for
     *     nothing. Out of the fights in which the node acted: {@link Node#firstTurn}.
     * <li>{@code landed}: that use of {@code b}, one attack roll, casting or use of an action, took Hit Points from at
     *     least one of the other side, or put a condition or a hindrance on it. Out of the {@code open} with the same
     *     {@code a} and {@code b}.
     * <li>{@code caught2}: it did so on at least two. Out of the same.
     * </ul>
     *
     * @param a a hero; for all but {@code before} it may also be a kind of monster
     * @param b a kind of monster for {@code before}, else the name of a deed
     * @param n the fights of each step, six numbers
     */
    public record Fact(String kind, String a, String b, List<Integer> n) {}

    /**
     * Something that happened in a round, counted once for a fight and a round. {@code what} is one of:
     *
     * <ul>
     * <li>{@code firstTurn}: one of {@code who} had the first turn of the fight that was acted in
     * <li>{@code downBeforeFirstTurn}: the hero {@code who} was brought to 0 Hit Points before it had acted
     * <li>{@code wentDown}: the hero {@code who} was brought from above 0 Hit Points to 0, or killed outright
     * <li>{@code killed}: the hero {@code who} died
     * <li>{@code broughtBackUp}: the hero {@code who} was healed from 0 Hit Points
     * <li>{@code lostTurn}: one of {@code who} lost its turn to a condition or a command
     * <li>{@code oneBroughtDown}: one monster of the kind {@code who} was brought to 0 Hit Points
     * <li>{@code lastBroughtDown}: so was the last of that kind that stood
     * <li>{@code bigDeed}: {@code who} used {@code deed}, a spell from a slot or an ability that is no plain attack
     * <li>{@code hurtAllStanding}: one use of {@code deed} by the monsters {@code who} took Hit Points from every hero that
     *     stood when it began, two at least
     * <li>{@code ended}: the fight was over, however it ended
     * </ul>
     *
     * <p>A row is told of when at least one fight in twenty of the request saw it, rounded down (2 of 50); the 400 most
     * frequent at most, and rounds 1 to 12.
     *
     * @param who the node; null where nobody is meant
     * @param deed null but for {@code bigDeed} and {@code hurtAllStanding}
     * @param fights in how many fights
     */
    public record Moment(String what, String who, String deed, int round, int fights) {}

    /**
     * A fight that can be played again on its own: the request with this {@code seed} and {@code run} as {@code logRun}.
     *
     * @param step how it ended
     * @param run which of the request's runs it is, from 0
     * @param rounds how long it took
     */
    public record Example(int step, long seed, int run, int rounds) {}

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

    /**
     * What one node did to another, or to itself.
     *
     * @param damage the Hit Points it really took from the other
     * @param toZero how often its damage brought one of the other from above 0 Hit Points to 0, or killed it outright
     * @param kills how often its damage killed one of the other; a death by a failed death saving throw is nobody's
     * @param healing the Hit Points it gave back to the other, as far as they were regained
     * @param raised how often that brought one of the other up from 0 Hit Points
     * @param turnsTaken turns the other lost to a condition or command of this one; a turn that several hold down counts
     *     once, for the one whose hold is the oldest. A hold of one's own side takes a turn from nobody's link.
     */
    public record Link(String from, String to, int damage, int toZero, int kills, int healing, int raised, int turnsTaken) {}

    /**
     * Something a node used, over all its fights.
     *
     * @param by the node
     * @param name the spell's, the weapon's, the action's
     * @param uses one per casting, per attack roll with a weapon, per use of an action
     * @param damage the Hit Points it really took, at once or later: what a node's deeds add up to is what its links do
     * @param big it is a spell cast with a slot, or an ability that is no plain attack with a weapon
     */
    public record Deed(String by, String name, int uses, int damage, boolean big) {}

    /**
     * The Hit Points the two sides had left, in the fights that were won, lost and left undecided.
     *
     * @param hpMax what each side has at most in one fight
     */
    public record Hp(HpMax hpMax, Course won, Course lost, Course undecided) {}

    /** The maximum Hit Points of each side, all its creatures together, in one fight. */
    public record HpMax(int party, int monsters) {}

    /**
     * Sums over some of the fights of what a side had left: first at the start of the fight, then at the end of round 1, 2
     * and so on, round 12 at most. A fight that is over keeps what it ended with. The arrays end with the longest of these
     * fights; to add two of them, continue the shorter with its last entry.
     *
     * @param fights how many fights are summed
     */
    public record Course(int fights, List<Integer> party, List<Integer> monsters) {}
}
