package org.omnomnom.dnd.sim.domain.combat.event;

/**
 * What a fight tells somebody who counts more than its events say: the state in which each turn came, what each deed was
 * aimed at, and every Hit Point lost and regained, with who did it and to whom. Creatures are named by their ids.
 *
 * <p>A watch is a sink: a fight whose {@link EventSink} is a watch tells it all of this besides its events. It only listens:
 * nothing it does reaches the fight, and no die is rolled for it. Every method does nothing by default.
 *
 * <p>A watch is heard only as the outermost sink: the fight asks the sink it was given, and one that hands events on to a
 * watch hands on none of the rest. Nothing warns of that.
 */
public interface FightWatch extends EventSink {

    /** A watch that counts nothing. */
    FightWatch NONE = new FightWatch() {};

    @Override
    default void accept(CombatEvent event) {}

    /** What became of a turn as it came. */
    enum TurnFate {
        /** The creature acts, or is free to: whatever happens to it from here on, the turn was not lost. */
        ACTS,
        /** A condition, or somebody's command, denies it the turn. */
        LOST,
        /** It is at 0 Hit Points, or what comes to it as the turn starts brings it there. */
        DOWN,
        /** It was dead before its turn. */
        DEAD
    }

    /** The order has reached {@code who} while the fight goes on. Told once for every such turn, before anything is done in it. */
    default void turnCame(String who, TurnFate fate) {}

    /**
     * {@code who}, which was not dead when its turn came, has done what it does in it. What happens from here to the next
     * {@link #turnCame} (the end-of-turn upkeep, legendary actions) is no deed of anybody's turn.
     */
    default void turnEnded(String who) {}

    /**
     * A deed of {@code by} is aimed at this creature, of either side and maybe {@code by} itself: an attack roll, hit or not,
     * other than an opportunity attack or a counter; a heal; a spell that helps; Lay on Hands; a mark moved on; waking.
     */
    default void aimed(String by, String at) {}

    /** {@code by} casts a spell that is no help to anybody, or uses an ability that forces a save: a deed against the other side. */
    default void aimedAtFoes(String by) {}

    /**
     * Damage of {@code source}, or a death it causes, has come to {@code target}.
     *
     * @param lost the Hit Points really lost, after the target's defenses and Temporary Hit Points; 0 for one already at 0
     * @param toZero whether this brought a conscious creature to 0 Hit Points
     * @param died whether the creature died of it
     */
    default void hurt(String source, String target, int lost, boolean toZero, boolean died) {}

    /**
     * {@code target} has Hit Points back.
     *
     * @param healer who gave them; the target itself for what its own features restore
     * @param amount the Hit Points it has more than before, which may be 0
     * @param wasDown whether it was at 0 Hit Points before
     */
    default void healed(String healer, String target, int amount, boolean wasDown) {}
}
