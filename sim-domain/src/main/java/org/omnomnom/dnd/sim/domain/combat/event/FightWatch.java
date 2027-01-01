package org.omnomnom.dnd.sim.domain.combat.event;

/**
 * What a fight tells somebody who counts more than its events say: the state in which each turn came, what each deed was
 * aimed at, which deed is under way, and every Hit Point lost and regained, with who did it and to whom. Creatures are
 * named by their ids, deeds by the name a person reads: the attack's, the spell's, the action's.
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

    /**
     * The turn of {@code who} begins: told before anything comes to it as it starts, such as the damage of a lasting effect or
     * what its own features restore. {@link #turnCame} follows.
     */
    default void turnAhead(String who) {}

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

    /** An attack of {@code by} on {@code on} has missed. What it does all the same is told by {@link #hurt} afterwards. */
    default void missed(String by, String on) {}

    /**
     * {@code on} has succeeded on the saving throw against a spell, an ability or a strike back of {@code by}. What it takes
     * all the same is told by {@link #hurt} afterwards. Not told of a save against what a hit brings besides its damage.
     */
    default void saved(String by, String on) {}

    /**
     * From here to the matching {@link #deedEnds}, what {@code by} does to Hit Points is done by {@code deed}. One deed can be
     * under way inside another: the burst of a creature that an attack kills, a Reaction, damage that a move brings on.
     *
     * @param big the deed is an ability that is no plain attack; what a spell slot makes big is told by the cast's own event
     */
    default void deedBegins(String by, String deed, boolean big) {}

    /**
     * An effect that {@code by} caused is on {@code on} now: conditions, or a hindrance that gives none. Not told of what
     * {@code on} is proof against, nor of what only gives {@code by} Advantage on its own next attack roll against it.
     */
    default void tookHold(String by, String on) {}

    /**
     * {@code who} spends its Reaction. Told before what it does with it, which is the next deed of {@code who} that begins or
     * is used. Not every such deed has an event that says it cost a Reaction: a spell cast as one has none.
     */
    default void reacted(String who) {}

    /** The deed that began last is over. */
    default void deedEnds() {}

    /**
     * The next damage of the deed under way is partly another deed's, cast with it (Divine Smite): of what the target loses,
     * {@code part} in {@code whole} is that one's.
     *
     * @param part what that other deed's dice come to after the target's defenses
     * @param whole what all of the damage comes to after them
     */
    default void deedShares(String deed, int part, int whole) {}

    /**
     * {@code by} has used {@code deed} once, and no event of the fight says so under that name: an attack roll with a weapon,
     * Lay on Hands, a spell cast with a hit, Rage, Wild Shape or a death burst. A spell that is cast, and an ability that
     * costs its user something, have their events.
     */
    default void used(String by, String deed, boolean big) {}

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

    /**
     * {@code who} has Hit Points back by what is no use of anything, such as Regeneration or a natural 20 on a death saving
     * throw. A watch that does not ask for the cause is told it as any other healing.
     *
     * @param cause the name a person reads for what gave them
     */
    default void restored(String who, String cause, int amount, boolean wasDown) {
        healed(who, who, amount, wasDown);
    }
}
