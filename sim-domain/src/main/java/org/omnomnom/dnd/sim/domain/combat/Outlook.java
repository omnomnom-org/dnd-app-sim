package org.omnomnom.dnd.sim.domain.combat;

import java.util.List;
import org.omnomnom.dnd.sim.domain.grid.Area;
import org.omnomnom.dnd.sim.domain.grid.Cell;

/**
 * What a creature sees of the fight when it weighs what to do: on its own turn, whose {@link TurnApi} this is a part of, and at the
 * end of somebody else's when it has legendary actions. Whatever is asked here rolls, spends and logs nothing.
 */
public interface Outlook {

    Combatant self();

    /** Conscious opponents. */
    List<Combatant> enemies();

    /**
     * Whether the next turn of {@code first} starts before the next turn of {@code second}. The creature whose turn this is, or
     * has just ended, has its next one after everybody else's. The order of initiative is open to all.
     */
    boolean actsBefore(Combatant first, Combatant second);

    /**
     * Whether a ranged attack made from where the creature stands now would have Disadvantage because an enemy stands at arm's
     * length: a conscious one, neither Incapacitated nor Blinded, within 5 ft. That holds for every ranged attack, with a
     * weapon or a spell, whomever it is aimed at.
     */
    boolean isBeset();

    /**
     * Whether {@code runner}, frightened by this creature so that it runs from it, would get any farther from it on its turn than
     * it is: not when it is held where it stands, or cornered.
     */
    boolean hasSomewhereToRun(Combatant runner);

    /**
     * Whether the limit of this save action lets the creature use it now, one of its own or one of a Beast whose form it might take:
     * what it has used up is remembered by the action's name whatever form it is in.
     */
    default boolean isReady(SaveAction action) {
        return isReady(self(), action);
    }

    /**
     * The same of any creature: whether the limit of one of its save actions lets it use it now. That a breath is spent is seen, and so is
     * its return.
     */
    boolean isReady(Combatant creature, SaveAction action);

    /**
     * The creatures that a use of the action affects with that aim from where the creature stands: the conscious
     * opponents whose cells the area covers and that are not immune to the action, in roster order. Creatures can
     * share a cell: an area catches all of them there, but a single-target action only the first. Empty when the
     * aim is not allowed. It does not ask whether the action is ready or can be paid for. Neither the action nor the aim may be null.
     */
    default List<Combatant> saveActionVictims(SaveAction action, Cell aim) {
        return saveActionVictims(action, List.of(aim));
    }

    /** The same for one that is aimed at several creatures ({@link Area.Single#creatures}), in the order of the aims. */
    List<Combatant> saveActionVictims(SaveAction action, List<Cell> aims);
}
