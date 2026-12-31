package org.omnomnom.dnd.sim.domain.combat;

import java.util.List;
import java.util.OptionalInt;
import org.omnomnom.dnd.sim.domain.combat.spell.Spell;
import org.omnomnom.dnd.sim.domain.grid.Cell;

/**
 * The restricted interface a {@link TurnPolicy} uses to act on its turn. It enforces the action economy; illegal
 * actions return an empty result (or {@code false}) and change nothing.
 */
public interface TurnApi {

    Combatant self();

    TurnResources resources();

    /** Conscious opponents. */
    List<Combatant> enemies();

    /** Conscious allies, excluding self. */
    List<Combatant> allies();

    /** Allies including downed-but-alive ones (for healing), excluding self. */
    List<Combatant> allAllies();

    /** Straight-line move to {@code dest}, spending movement and provoking opportunity attacks. */
    boolean moveTo(Cell dest);

    /** Make a weapon attack with an action. Returns the damage dealt, or empty if illegal. */
    OptionalInt attack(Combatant target, AttackProfile profile);

    /**
     * Cast a spell at a target (or, for a point/area spell, aimed at the target's cell). Spends the action and a slot
     * (cantrips are free). {@code slotLevel} may be null for the spell's own level. Returns total damage dealt, or
     * empty if illegal (no slot, out of range, wrong action).
     */
    OptionalInt castSpell(Spell spell, Combatant target, Integer slotLevel, boolean quickened);

    default OptionalInt castSpell(Spell spell, Combatant target) {
        return castSpell(spell, target, null, false);
    }

    /** Heal an ally from a pool as a Bonus Action (Paladin Lay on Hands). Returns HP restored, or empty. */
    OptionalInt layOnHands(Combatant target);

    /** Place Hunter's Mark on an enemy as a Bonus Action (Ranger). Returns success. */
    boolean markTarget(Combatant target);

    /**
     * The creature's own save actions (those costing an action or a bonus action) whose limits let it use them now:
     * every at-will one, each Recharge one that is not spent, each per-day one with uses left, in the order the
     * creature lists them. Whether the action or bonus action is still there to pay with is for {@link #resources()}.
     * A save action is known by its name on its creature, so one that a legendary option of the same name has spent
     * is spent here too.
     */
    List<SaveAction> availableSaveActions();

    /**
     * The creatures {@link #useSaveAction} affects with that aim from where the creature stands: the conscious
     * opponents whose cells the area covers and that are not immune to the action, in roster order. Creatures can
     * share a cell: an area catches all of them there, but a single-target action only the first. Empty when the
     * aim is not allowed. It rolls, spends and logs nothing, and it does not ask whether the action is ready or can
     * be paid for: see {@link #availableSaveActions()}. Neither the action nor the aim may be null.
     */
    List<Combatant> saveActionVictims(SaveAction action, Cell aim);

    /**
     * Use a save action (a breath weapon) aimed at {@code aim}: the direction of a cone or line, the centre of a
     * sphere, the one creature a single-target effect lands on; an emanation ignores it. Spends the action (no Extra
     * Attacks follow) or the bonus action, and counts against the action's Recharge or per-day limit. Returns total
     * damage dealt, or empty if illegal (not one of the creature's own, spent, its cost already used, an aim that is
     * not allowed) or if it would affect nobody; nothing is spent or logged then. Neither the action nor the aim may
     * be null. What is spent lasts for the fight: a new {@link Encounter} starts with every save action ready.
     */
    OptionalInt useSaveAction(SaveAction action, Cell aim);
}
