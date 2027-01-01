package org.omnomnom.dnd.sim.application.encounter;

import java.util.List;
import java.util.Map;
import org.omnomnom.dnd.sim.domain.core.Coded;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.core.Side;

/**
 * One fight, round by round and turn by turn, as it was played. Creatures are named by their ids throughout: a party
 * member's own id and {@code enemy-0}, {@code enemy-1} and so on, and {@link #creatures} says who each is. Hit Points are
 * without Temporary Hit Points, here as in the {@link Story}.
 *
 * @param seed the seed of the request that this fight is a run of
 * @param run which of that request's runs it is
 * @param winner the side that won, or null when neither was beaten within the round cap
 * @param roundCount the rounds begun, which is the length of {@code rounds}
 * @param ending the step of the ladder, as the {@link Story} counts it
 * @param order the ids in the order of Initiative
 * @param creatures who each id is
 * @param maxHp the Hit Points each creature starts with
 * @param rounds what happened, round by round
 */
public record ToldFight(
        long seed, int run, Side winner, int roundCount, int ending, List<String> order, Map<String, Creature> creatures,
        Map<String, Integer> maxHp, List<Round> rounds) {

    /** How a fight ended: the side that won, or null, and the step of the ladder. */
    public record Outcome(Side winner, int ending) {}

    /**
     * @param name what a person reads: the name a party member was given, else that of its build or its monster
     * @param node what the creature goes under in the {@link Story}: a hero's id, a monster's slug
     */
    public record Creature(String name, String node, Side side) {}

    /**
     * @param turns the turns that came in this round, in order; one that the end of the fight forestalled is not among them
     * @param hpAtEnd the Hit Points of every creature after the last thing that happened in the round
     * @param stateAtEnd what every creature was then
     */
    public record Round(int round, List<Turn> turns, Map<String, Integer> hpAtEnd, Map<String, State> stateAtEnd) {}

    /** What became of a turn; the words are those of {@link Story.Node}'s numbers. */
    public enum TurnKind implements Coded {
        ATTACKED("attacked"),
        HELPED_ONLY("helpedOnly"),
        OTHER("other"),
        LOST("lost"),
        DOWN("down"),
        DEAD("dead");

        private final String code;

        TurnKind(String code) {
            this.code = code;
        }

        @Override
        public String code() {
            return code;
        }
    }

    /** What a creature is: above 0 Hit Points, at 0 and alive, or dead. */
    public enum State implements Coded {
        UP("up"),
        DOWN("down"),
        DEAD("dead");

        private final String code;

        State(String code) {
            this.code = code;
        }

        @Override
        public String code() {
            return code;
        }
    }

    /**
     * One creature's turn and what happened until the next one began: its own deeds, those of others that fell into it
     * (Reactions, legendary actions) and what lasting effects did.
     *
     * @param lostTo who took the turn, for a lost one that somebody took; else null
     * @param died whether the creature died of the death saving throw it rolled in it, which no hit of a deed says
     */
    public record Turn(String id, TurnKind kind, LostTo lostTo, boolean died, List<Deed> deeds) {

        /** A turn that its creature came out of as it went in: alive, or dead of what a hit says. */
        public Turn(String id, TurnKind kind, LostTo lostTo, List<Deed> deeds) {
            this(id, kind, lostTo, false, deeds);
        }
    }

    /**
     * @param by whose hold it was: one of the other side, which the {@link Story} counts, or one of the creature's own
     * @param with what the log names as the cause of the hold, the spell or the ability; null where it names none
     */
    public record LostTo(String by, String with) {}

    /**
     * One use of something, with all that came of it (one attack roll with a weapon, one casting, one use of an ability), or
     * something that only comes about, such as lasting damage or Regeneration. It goes by the name of what was used, else of
     * its cause; damage and healing that nothing names go under {@code Other damage} and {@code Other healing}.
     *
     * @param used whether somebody used it, which is what the {@link Story} counts as a use; false for what only comes about
     * @param outOfTurn whether it was no deed of the turn it is listed in: somebody else's, a Reaction, one of a creature
     *     that had no turn to act in, or something that came after the turn was over
     * @param hits whom it was rolled against or hurt, once for each roll and each lot of damage
     */
    public record Deed(
            String by, String name, boolean used, boolean outOfTurn, List<Hit> hits, List<Healed> healed, List<Hold> conditions) {}

    /**
     * @param taken the Hit Points really lost, after the target's defenses and Temporary Hit Points
     * @param toZero whether it brought a conscious creature to 0 Hit Points
     * @param kill whether the creature died of it
     * @param missed whether this is an attack that missed; what it does all the same is a hit of its own
     * @param saved whether the target succeeded on the saving throw, with {@code taken} what it lost all the same
     * @param failedSaves the death saving throws that a target already at 0 Hit Points fails by it
     */
    public record Hit(String on, int taken, boolean toZero, boolean kill, boolean missed, boolean saved, int failedSaves) {

        /** A hit that cost no death saving throw. */
        public Hit(String on, int taken, boolean toZero, boolean kill, boolean missed, boolean saved) {
            this(on, taken, toZero, kill, missed, saved, 0);
        }

        Hit withAFailedSave() {
            return new Hit(on, taken, toZero, kill, missed, saved, failedSaves + 1);
        }
    }

    /** @param raised whether it brought the creature back up from 0 Hit Points */
    public record Healed(String on, int amount, boolean raised) {}

    /** A condition that took hold of {@code on}. */
    public record Hold(String on, Condition what) {}
}
