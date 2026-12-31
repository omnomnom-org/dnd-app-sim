package org.omnomnom.dnd.sim.domain.combat;

import java.util.List;
import org.omnomnom.dnd.sim.domain.combat.spell.Spell;
import org.omnomnom.dnd.sim.domain.grid.Area;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.grid.Grid;

/**
 * What a creature sees of the fight when it weighs what to do: on its own turn, whose {@link TurnApi} this is a part of, and at the
 * end of somebody else's when it has legendary actions. Whatever is asked here rolls, spends and logs nothing.
 */
public interface Outlook {

    Combatant self();

    /** The ground the fight is on. */
    Grid grid();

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
     * How likely {@code victim} is to fail this save as things stand, by all that it would be rolled with: its bonus, a paladin's aura,
     * the dice of a Bless, what its conditions and features bring, and an ally's Reaction that would have it rolled again. 0 when it
     * succeeds without a roll, 1 when it fails without one. Not in it: Legendary Resistance, and what the creature itself may spend to
     * roll again.
     */
    double chanceToFail(Combatant victim, SavingThrow save);

    /**
     * The opponents among {@link #caught(SaveAction, List)}, those in the fight, for one aim. Empty when the aim is not allowed.
     */
    default List<Combatant> saveActionVictims(SaveAction action, Cell aim) {
        return caught(action, List.of(aim)).victims();
    }

    /** The same for one that is aimed at several creatures ({@link Area.Single#creatures}), in the order of the aims. */
    default List<Combatant> saveActionVictims(SaveAction action, List<Cell> aims) {
        return caught(action, aims).victims();
    }

    /**
     * The creatures that a use of the action catches with these aims from where the creature stands: those whose cells the area covers
     * and that are not immune to the action, of either side. Creatures can share a cell: an area catches all of them there, but a
     * single-target action only the first opponent. An action has one aim, but one that is aimed at several creatures
     * ({@link Area.Single#creatures}), whom it affects in the order of the aims. Nobody when the aim is not allowed. It does
     * not ask whether the action is ready or can be paid for. Neither the action nor the aim may be null.
     */
    Caught caught(SaveAction action, List<Cell> aims);

    /**
     * Whom the creature would catch with a spell that has an area ({@link Spell#area}), aimed at that cell: with a cone from where it
     * stands; with a sphere wherever it stands, for it may have to walk before it can cast it there.
     */
    Caught caught(Spell spell, Cell aim);

    /**
     * Whom the creature could catch with the action, wherever they stand and whatever its range: those of either side that are in the
     * state it asks for and not immune to it. For weighing an area at many points; whom it catches at one, {@link #caught} says.
     */
    Caught openTo(SaveAction action);

    /**
     * The same for a spell that has an area. The friends that a feature of the caster takes out of the spell are not among them, those that it
     * would take if all of its friends stood in the area: with fewer in it, it spares some of the others too.
     */
    Caught openTo(Spell spell);
}
