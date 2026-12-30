package org.omnomnom.dnd.sim.domain.combat;

import java.util.List;
import org.omnomnom.dnd.sim.domain.combat.spell.Spell;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.grid.Grid;

/**
 * The {@link Outlook} of a turn: what the combatant on its turn may ask about the fight without doing anything. What it may do
 * is {@link TurnActions}.
 */
interface TurnOutlook extends Outlook {

    /** The engine parts that answer. */
    Resolvers resolvers();

    @Override
    default List<Combatant> enemies() {
        return resolvers().ctx().roster().opponentsToFight(self());
    }

    @Override
    default Grid grid() {
        return resolvers().ctx().grid();
    }

    @Override
    default boolean actsBefore(Combatant first, Combatant second) {
        return resolvers().ctx().actsBefore(first, second);
    }

    @Override
    default boolean isBeset() {
        return resolvers().ctx().roster().hasWatchfulOpponentBeside(self());
    }

    @Override
    default boolean hasSomewhereToRun(Combatant runner) {
        return resolvers().hasSomewhereToRun(runner, self());
    }

    @Override
    default boolean isReady(Combatant creature, SaveAction action) {
        return resolvers().saveActions().isAvailable(creature, action);
    }

    @Override
    default Caught caught(SaveAction action, List<Cell> aims) {
        return resolvers().saveActions().caught(self(), action, aims);
    }

    @Override
    default Caught caught(Spell spell, Cell aim) {
        return resolvers().spells().caught(self(), spell, aim);
    }

    @Override
    default double chanceToFail(Combatant victim, SavingThrow save) {
        return resolvers().rolls().chanceToFail(victim, save);
    }

    @Override
    default Caught openTo(SaveAction action) {
        return resolvers().saveActions().openTo(self(), action);
    }

    @Override
    default Caught openTo(Spell spell) {
        return resolvers().spells().openTo(self(), spell);
    }
}
