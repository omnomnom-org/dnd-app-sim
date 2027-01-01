package org.omnomnom.dnd.sim.domain.combat;

import java.util.List;
import java.util.Map;
import java.util.OptionalInt;
import org.omnomnom.dnd.sim.domain.combat.spell.Spell;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellKind;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.grid.Passage;
import org.omnomnom.dnd.sim.domain.grid.Route;

/**
 * The restricted interface a {@link TurnPolicy} uses to act on its turn, with what it sees of the fight ({@link Outlook}). It
 * enforces the action economy; illegal actions return an empty result (or {@code false}) and change nothing.
 */
public interface TurnApi extends Outlook {

    TurnResources resources();

    /** Conscious allies, excluding self. */
    List<Combatant> allies();

    /** Allies including downed-but-alive ones (for healing), excluding self. */
    List<Combatant> allAllies();

    /**
     * How this creature may cross the grid right now: allies are passed freely, opponents that are unconscious or
     * Incapacitated at double cost, other opponents not at all, and no occupied cell may be stopped on. A plan made
     * with it holds until something changes: a creature moves, drops, gets up or is freed.
     */
    Passage passage();

    /**
     * The cells of ground that hurts whoever comes onto them ({@code Spike Growth}), each with the damage that does on
     * average; empty in a fight without such ground. The {@link #passage} does not close them: that is for whoever plans a
     * walk to decide.
     */
    Map<Cell, Double> hurtfulGround();

    /**
     * The opponents that would strike at this creature if it walked out of their reach now, in roster order: those
     * that can take a reaction, still have theirs this round and have a melee attack. A creature whose reaction is
     * spent is not among them until its own next turn.
     */
    List<Threat> threats();

    /**
     * Walk a route cell by cell, spending movement; opponents whose reach it leaves may strike on the way.
     *
     * <p>The answer is {@link MoveOutcome#REFUSED}, and nothing is changed, spent or logged, when the creature is not
     * conscious, when its Speed is 0, when it lies Prone (it does not crawl), or when the route does not start where it stands, enters a cell
     * {@link #passage()} does not let it enter, ends on a cell it may not stop on or costs more than the movement
     * left. Being Incapacitated is not among the reasons: it takes away actions, not movement.
     *
     * <p>A walk is {@link MoveOutcome#STOPPED} when a strike on the way drops the creature, kills it, brings its Speed
     * to 0, knocks it Prone or moves it somewhere else; when the next cell of the route has closed (a strike broke the creature's concentration
     * and freed an opponent it held there); and before a step that would bring a Frightened creature nearer to what it
     * fears. The creature then stands on the cell it was leaving, or on the last free cell
     * of its walk if another creature occupies that one, or where a push or a pull took it, and has spent the movement it walked.
     */
    MoveOutcome move(Route route);

    /**
     * Stand up from Prone: half the creature's Speed, rounded down, is spent of this turn's movement. False, with
     * nothing changed or logged, when the creature is not Prone, its Speed is 0, it has less movement left than that,
     * or an effect keeps it Prone whatever it does.
     */
    boolean standUp();

    /**
     * Use the action to break free of what holds the creature (a monster's bite, "escape DC 17"): a Strength or
     * Dexterity check, the better of the two, or Strength alone against a spell's hold, against the highest of the escape DCs. On a success everything that held
     * it is over and it has the movement its Speed now gives it, less what it has spent, as it has whenever a Speed of 0
     * ends during its turn (the death of whoever held it). Returns whether it is free.
     * Nothing is spent when the attempt is not legal: the creature is not held, cannot act or has no action left.
     */
    boolean escape();

    /**
     * Spend the action to wake an ally within 5 feet that is under an effect which that ends (a dragon's Sleep Breath: "This
     * effect ends for the target if it takes damage or a creature within 5 feet of it takes an action to wake it"). Returns
     * false, and spends nothing, when there is no action, the ally is too far off or nothing on it can be ended so.
     */
    boolean wake(Combatant ally);

    /**
     * Take the Dash action: for the rest of this turn the creature has extra movement equal to its Speed as it is now.
     * It spends the action, so no Extra Attack follows it. False, with nothing changed or logged, when the action is
     * already spent, the creature's Speed is 0, or the creature can no longer act.
     */
    boolean dash();

    /**
     * Take the Dash action as a Bonus Action, for a creature with a feature that lets it ({@link Feature#dashesForABonusAction}):
     * the same extra movement, and the action is still there. False, with nothing changed or logged, when the creature has no
     * such feature, cannot act, has no Bonus Action left, its Speed is 0 or it has run from what frightens it.
     */
    boolean dashForBonusAction();

    /**
     * Take the Disengage action: for the rest of this turn no walk of the creature's provokes an opportunity attack
     * ({@link #threats} is empty). It spends the action, so no Extra Attack follows it. False, with nothing changed or logged,
     * when the action is already spent, the creature can no longer act or it has Disengaged this turn.
     */
    boolean disengage();

    /**
     * Take the Disengage action as a Bonus Action, for a creature with a feature that lets it
     * ({@link Feature#disengagesForABonusAction}). False, with nothing changed or logged, when the creature has no such feature,
     * cannot act, has no Bonus Action left or has Disengaged this turn.
     */
    boolean disengageForBonusAction();

    /**
     * Take Steady Aim (Rogue) as a Bonus Action: Advantage on the creature's next attack roll of this turn, whatever it
     * is made with, and a Speed of 0 until the turn ends, so that it neither walks, Dashes nor stands up after it. False,
     * with nothing spent or logged, when the creature does not have the feature, cannot act, has no Bonus Action left or
     * has moved this turn.
     */
    boolean steadyAim();

    /**
     * Make an attack with an action: with a weapon, or with a spell that is an attack of the creature's stat block
     * ({@link AttackProfile.Casting}). Returns the damage dealt, or empty if illegal.
     *
     * @param thenAt for a spell that makes several attack rolls: when the creature a roll is about to go at has dropped, that
     *     roll and those after it go at the first of these that can be attacked with it; with none they are lost
     */
    OptionalInt attack(Combatant target, AttackProfile profile, List<Combatant> thenAt);

    /** Make an attack all of whose rolls, if it has several, go at {@code target}. */
    default OptionalInt attack(Combatant target, AttackProfile profile) {
        return attack(target, profile, List.of());
    }

    /**
     * Cast a spell at a target (or, for a point/area spell, aimed at the target's cell). Spends the action and a slot
     * (cantrips are free). {@code slotLevel} may be null for the spell's own level. A creature with uses left in a pool that
     * has the spell's id (the ranger's Hunter's Mark) pays with one of them in place of a slot, unless it asks for a higher
     * level. Returns total damage dealt, or
     * empty if illegal (no slot, out of range, wrong action, a second slot in the turn, against the rule of Quickened
     * Spell, a spell that is neither a heal nor a buff at a creature that is not conscious, or a mark on one of its own side);
     * nothing is spent then.
     *
     * @param quickened cast it as a Bonus Action for Sorcery Points; only a spell cast as an action can be, not after
     *     a spell of level 1 or higher this turn, and no such spell can follow it
     * @param thenAt for a spell that makes several attack rolls: when the creature a ray is about to go at is no longer
     *     conscious, that ray and those after it go at the first of these that is a conscious opponent within the spell's
     *     range; with none they are lost. For a spell that goes on from its target to further creatures
     *     ({@link SpellKind.FurtherTargets}): the further ones, the first first, of which those count that are conscious
     *     opponents near enough to the target, as many as the slot gives
     */
    OptionalInt castSpell(Spell spell, Combatant target, Integer slotLevel, boolean quickened, List<Combatant> thenAt);

    /**
     * Cast a spell that has an area ({@link Spell#area}) at a point, whoever stands there or nobody: the centre of a sphere or the direction of a cone. All
     * else is as in {@link #castSpell(Spell, Combatant, Integer, boolean, List)}. Empty, with nothing spent, also when the spell has no
     * area, when it would catch no opponent in the fight, and when the point is out of range, in a wall, or where somebody stands that has
     * charmed the caster.
     */
    OptionalInt castSpellAt(Spell spell, Cell point, Integer slotLevel, boolean quickened);

    /** Cast a spell whose attack rolls, if it has several, all go at {@code target}. */
    default OptionalInt castSpell(Spell spell, Combatant target, Integer slotLevel, boolean quickened) {
        return castSpell(spell, target, slotLevel, quickened, List.of());
    }

    default OptionalInt castSpell(Spell spell, Combatant target) {
        return castSpell(spell, target, null, false);
    }

    /**
     * Heal a creature from a pool as a Bonus Action (Paladin Lay on Hands). It is a touch: the creature is the paladin
     * itself or one within {@link ResourceIds#LAY_ON_HANDS_REACH_FT} of it. Returns HP restored, or empty if illegal
     * (out of reach, a dead creature, an empty pool, no Bonus Action); nothing is spent then.
     */
    OptionalInt layOnHands(Combatant target);

    /**
     * Spend the Bonus Action and a use of Second Wind to regain 1d10 plus the creature's level in Hit Points. Returns the Hit
     * Points regained, or empty without a use or a Bonus Action; nothing is spent then.
     */
    OptionalInt secondWind();

    /**
     * Use an Action Surge: one more action on this turn, once on a turn, when the action has been taken and all its attacks are
     * made. The Magic action cannot be taken with it. Returns whether it was used; nothing is spent otherwise.
     */
    boolean actionSurge();

    /**
     * Spend the Bonus Action to start the first of the creature's features that lasts, takes one to start and is not going
     * on (a barbarian's Rage). Returns whether one was started; nothing is spent otherwise.
     */
    boolean startLastingFeature();

    /**
     * Spend the Bonus Action to take the form of a Beast that one of the creature's features offers ({@link
     * Feature#formToTake}, a druid's Wild Shape), in the place of any it has. The Beast's Speed is then its Speed, for this
     * turn as well: what it has moved already counts against it. Returns whether it took the form; nothing is spent
     * otherwise.
     */
    boolean takeForm();

    /**
     * Spend the Bonus Action to have its own form again. The seed, Wild Shape: "You can also leave the form early as a Bonus
     * Action." Its Speed changes as in {@link #takeForm}. Returns whether it left a form; nothing is spent otherwise.
     */
    boolean leaveForm();

    /**
     * Move the mark the creature concentrates on (Hunter's Mark, Hex) to {@code target} as a Bonus Action, when the creature
     * it marked is no longer conscious. It costs nothing else. False, with nothing changed or logged, when the creature
     * cannot act, has no Bonus Action left or concentrates on no mark, when the creature it marked still stands, when
     * {@code target} is not a conscious opponent within the spell's range, or, for a mark that is moved on a later turn only
     * (Hex), when the creature marked dropped on this very turn.
     */
    boolean moveMark(Combatant target);

    /**
     * Spend the action on casting one of the creature's own spells on itself ({@link CombatantSpec#selfSpells}); false when it has no
     * such spell or cannot take the action.
     */
    boolean castOnItself(SelfSpell spell);

    /**
     * The creature's own save actions (those costing an action or a bonus action) whose limits let it use them now:
     * every at-will one, each Recharge one that is not spent, each per-day one with uses left, in the order the
     * creature lists them. Whether the action or bonus action is still there to pay with is for {@link #resources()}.
     * A save action is known by its name on its creature, so one that a legendary option of the same name has spent
     * is spent here too.
     */
    List<SaveAction> availableSaveActions();

    /**
     * Use a save action (a breath weapon) aimed at {@code aim}: the direction of a cone or line, the centre of a
     * sphere, the one creature a single-target effect lands on; an emanation ignores it. Spends the action (no Extra
     * Attacks follow) or the bonus action, and counts against the action's Recharge or per-day limit. Returns total
     * damage dealt, or empty if illegal (not one of the creature's own, spent, its cost already used, an aim that is
     * not allowed) or if it would affect nobody; nothing is spent or logged then. Neither the action nor the aim may
     * be null. What is spent lasts for the fight: a new {@link Encounter} starts with every save action ready.
     */
    default OptionalInt useSaveAction(SaveAction action, Cell aim) {
        return useSaveAction(action, List.of(aim));
    }

    /**
     * The same for one that is aimed at several creatures, with an aim for each: no more of them than the action allows, no
     * creature twice, and without those aims that are not allowed. Any other action has one aim, the first.
     */
    OptionalInt useSaveAction(SaveAction action, List<Cell> aims);

    /**
     * Use a save action as one part of the creature's attack routine ("The behir makes one Bite attack and uses Constrict"), in
     * place of an attack. It is paid for as {@link #attack} is: with the Attack action, and after that with the attacks that
     * action has left, so the routine goes on after it. An attack that something else gives (Haste) does not pay for it. In all
     * else it is {@link #useSaveAction}: the same limits, the same victims, the same answer. Empty, with nothing spent
     * or logged, also when no routine of the creature has a part that may be this action.
     */
    default OptionalInt useInRoutine(SaveAction action, Cell aim) {
        return useInRoutine(action, List.of(aim));
    }

    /** The same with an aim for each creature, as with {@link #useSaveAction(SaveAction, List)}. */
    OptionalInt useInRoutine(SaveAction action, List<Cell> aims);

    /**
     * The save actions that the creature can now use in place of one attack of its Attack action
     * ({@link CombatantSpec#inPlaceOfAnAttack}): those whose uses last, and none once one has been used on this turn. Whether
     * an attack of the action is left is for {@link #resources()}.
     */
    List<SaveAction> breaths();

    /**
     * Use one of {@link #breaths()} in place of one attack of the Attack action. It is paid for as {@link #attack} is, with
     * the Attack action and after that with the attacks that action has left; an attack that something else gives (Haste, a
     * Bonus Action) does not pay for it. The same victims and the same answer as {@link #useSaveAction}. Empty, with nothing
     * spent or logged, also when nothing would be caught.
     */
    OptionalInt breathe(SaveAction action, List<Cell> aims);

    /**
     * The creature's {@link SpecialMove}s whose limits let it make them now, in the order it lists them. As with
     * {@link #availableSaveActions()}, whether what they cost is still there is for {@link #resources()}.
     */
    List<SpecialMove> availableMoves();

    /**
     * Spend the Bonus Action for more movement this turn: the creature's Speed as it is now, or half of it rounded down. False,
     * with nothing changed or logged, when it cannot act or has no Bonus Action left, when its Speed is 0 or it lies Prone, and
     * when the charge is not one of its own.
     */
    boolean charge(SpecialMove.Charge charge);

    /**
     * Spend the Bonus Action, on a turn on which an attack of the creature's has damaged a creature that was Bloodied before
     * it, for a walk of up to half its Speed and the rampage's attack at {@code target}. The walk is one of its own, not of the
     * turn's movement, and provokes as {@link #move} does; when it is cut short out of reach, or leaves the creature unable to
     * act, the attack is lost. False, with nothing changed, spent or logged, when it cannot act, has no Bonus Action left or has
     * damaged no such creature this turn, when the rampage is not its own or is used up, when {@code target} is down or would
     * be out of reach, and when the walk is one that {@link #move} would refuse with that much movement.
     *
     * @param walk the walk to where it attacks from; null to attack from where it stands
     */
    boolean rampage(SpecialMove.Rampage rampage, Combatant target, Route walk);

    /**
     * Teleport to {@code cell}, for the action or the Bonus Action the move costs (after the action no Extra Attack follows).
     * It crosses nothing, provokes nothing and gets the creature out of whatever holds it. False, with nothing changed, spent or
     * logged, when the creature cannot act or cannot pay, when the move is not its own or not ready, and when the cell is out of
     * range or not free to stand on, or nearer to what the creature is Frightened of.
     */
    boolean teleport(SpecialMove.Teleport teleport, Cell cell);
}
