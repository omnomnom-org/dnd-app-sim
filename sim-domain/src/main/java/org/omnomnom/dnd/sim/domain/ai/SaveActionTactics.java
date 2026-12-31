package org.omnomnom.dnd.sim.domain.ai;

import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.DoubleSupplier;
import org.omnomnom.dnd.sim.domain.combat.Aim;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.Conditions;
import org.omnomnom.dnd.sim.domain.combat.Limits;
import org.omnomnom.dnd.sim.domain.combat.Outlook;
import org.omnomnom.dnd.sim.domain.combat.Rider;
import org.omnomnom.dnd.sim.domain.combat.SaveAction;
import org.omnomnom.dnd.sim.domain.combat.SavingThrow;
import org.omnomnom.dnd.sim.domain.combat.TurnApi;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.core.Picks;
import org.omnomnom.dnd.sim.domain.grid.Area;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.grid.GridMath;
import org.omnomnom.dnd.sim.domain.grid.Stakes;

/**
 * How the shared policy plays a creature's actions that force saving throws (a breath weapon, a burst, a gaze, a roar):
 * what one is worth, where to aim it, and when to use it rather than attack.
 *
 * <p>A save action is valued the way a hero's spells are: the damage one creature is expected to take, with the chance that it
 * fails the save as the engine would roll it ({@link Outlook#chanceToFail}), capped at what the creature has left, and what a failed save does to it beyond
 * damage ({@link #worthBeyondDamage}), summed over the opponents the area would catch, less the harm to those of its own side
 * ({@link OwnSide}). Who an aim would catch is always
 * asked of the engine ({@link TurnApi#caught}) and never worked out here, so what is valued is what a use
 * would do: an opponent that has become immune to the action, or that is not in the state it asks for, counts for nothing.
 * The aims considered are the cells of the conscious opponents and any other point that is worth more ({@link Aim#best}). Before
 * its action the creature may walk to where one of them is worth more.
 *
 * <p>One that is a part of the creature's Multiattack is used in its place in that routine, when it is worth more than the
 * attack it takes the place of ({@link #usedInRoutine}). There one that does something to a single creature is for the creature
 * that the attack would be made at, and for nobody else, unless that attack does not reach whom the creature goes for or can be
 * made at nobody: a creature that has begun on one
 * opponent does not turn to a fresh one because there is more left of it to hurt. Used alone, instead of all attacks, it has to be worth more than the
 * whole routine, itself included.
 *
 * <p>Only a creature with save actions gets anywhere here. For any other, each entry point asks the turn for its
 * available save actions, finds none and returns, having moved, rolled and changed nothing.
 *
 * <p>Known limits of the rule, accepted as they are:
 * <ul>
 *   <li>From out of reach an area is valued against one target only, the one the creature would close in on, however
 *       many it would catch once there.
 *   <li>An attack or a save action of short reach counts as what it does once the creature is close, also when it cannot get there this
 *       turn. So one can walk toward an opponent far off instead of using on it the breath that would reach.
 *   <li>Against a save action used alone the creature's attacks count for whom it gets to on foot, not for whom a teleport
 *       would bring it to.
 *   <li>A part of a routine that does something to only one creature is not saved up for whom the rest of the routine is
 *       about to leave Prone or Grappled: each part is weighed as things stand when its turn comes.
 *   <li>An effect that ends with the creature's own current turn still counts as being there, so that a gaze that frightens
 *       until the end of its next turn is used on the same opponent every second turn.
 *   <li>A creature does not hold back a limited action (Recharge, so many a day) for a better moment, nor try its
 *       second-best save action when the best turns out not to be usable.
 *   <li>A creature with no attacks does not move while its save actions are spent.
 *   <li>Whom to attack is chosen by attacks and the spells of a caster with slots, not by save actions; those count for what a
 *       turn is worth to deny ({@link #feared}), one creature caught.
 *   <li>That a creature may spend something of its own to roll a failed save again (Indomitable, Disciplined Survivor) is not
 *       counted. An ally's Reaction (Countercharm) is, but for every creature an area catches, though it helps only one of them.
 *   <li>An action whose failed save only slows its victims, takes their Reactions or leaves them one of their action and
 *       their Bonus Action is worth nothing beside its damage, and one without damage is then not used. The same goes for one
 *       that lowers their Armor Class, their attack rolls or their saves to keep a concentration.
 *   <li>A creature that also casts spells, and closes in for a save action it then does not use, can be left with
 *       nothing to do that turn: a control spell is aimed at the enemy against whom it is worth the most rather than at the target
 *       the creature closed in on, and may be out of range with no movement left. No creature has both spells and save
 *       actions today.
 * </ul>
 */
final class SaveActionTactics {

    /**
     * The conditions that put a creature's attacks at a Disadvantage or give others Advantage against it, for as long as they last.
     * Prone is not one of them: whoever has it stands up before anything else, so that on its turn nothing hinders its attacks. The
     * Advantage that others within 5 ft have against it until then is a gain that the policy does not count.
     */
    private static final Set<Condition> HINDERING = EnumSet.of(
            Condition.BLINDED, Condition.FRIGHTENED, Condition.POISONED, Condition.RESTRAINED);

    /** How much of a creature's output such a condition takes: Disadvantage costs about 0.4 of a 0.6 chance to hit. */
    static final double SHARE_HINDERED = 0.4;

    /**
     * A use of a save action that the creature has in mind.
     *
     * @param aims the cell to aim at from where the creature stands, or one for each creature that a spell for several is aimed
     *     at; empty when no aim catches anybody from there, and the creature would have to close in on its target first
     * @param value what it expects of the use, in damage
     */
    private record Plan(SaveAction action, List<Cell> aims, double value) {

        static Plan of(SaveAction action, Aim aim) {
            return new Plan(action, aim.cells(), aim.value());
        }

        /** A use that is only hoped for: worth {@code value} once the creature has closed in on its target. */
        static Plan onceClose(SaveAction action, double value) {
            return new Plan(action, List.of(), value);
        }

        /** What it adds to a turn: one that would do more harm than good is not used. */
        double worth() {
            return Math.max(0, value);
        }

        boolean catchesSomebodyFromHere() {
            return !aims.isEmpty();
        }
    }

    private SaveActionTactics() {}

    /**
     * Spend the turn's action on a save action, if the best of those the creature has ready is worth something, and strictly
     * more than what it would do {@code otherwise}. The first of equally
     * good save actions wins. When the action was valued by an aim that catches somebody from where the creature
     * stands, it is used with that aim from there, without a step, so that what was valued is what happens. Only when
     * no aim catches anybody from there does the creature first close in on {@code damageTarget}, until the target is
     * near enough to be aimed at, and then aim as well as it can from where it has got to. There the action is weighed
     * again, against what the creature would otherwise do from there: a limited action is not spent on a bystander worth
     * less than an attack.
     *
     * <p>Returns whether one was used. When none was (none is ready, none is worth more, or after closing
     * in no aim is worth more) the action is still there to attack with, though the creature may have moved.
     *
     * @param otherwise what the creature expects this turn, from where it stands when it is asked, of the attacks or the spell it
     *     would use instead; asked only when a save action might be used
     */
    static boolean usedForAction(TurnApi api, MovementTactics moves, Combatant damageTarget, DoubleSupplier otherwise) {
        List<SaveAction> ready = ready(api, SaveAction.Cost.ACTION);
        if (ready.isEmpty()) {
            return false;
        }
        Plan best = bestOf(api, ready, damageTarget).orElseThrow();
        double instead = otherwise.getAsDouble();
        Cell stood = api.self().position();
        goToTheBestPlace(api, moves, ready, Math.max(best.worth(), instead));
        // Both are weighed again only if it went anywhere: from where it stood they are what they were.
        if (!api.self().position().equals(stood)) {
            best = bestOf(api, ready, damageTarget).orElseThrow();
            instead = otherwise.getAsDouble();
        }
        if (!isWorthMoreThan(instead, best)) {
            return false;
        }
        Optional<Plan> aimed = best.catchesSomebodyFromHere()
                ? Optional.of(best)
                : afterClosingIn(api, moves, best.action(), damageTarget).filter(plan -> isWorthMoreThan(otherwise.getAsDouble(), plan));
        return aimed.isPresent() && api.useSaveAction(aimed.get().action(), aimed.get().aims()).isPresent();
    }

    /**
     * Walk to where one of these actions, aimed at an opponent, is worth the most for both sides taken together, if that is a cell the
     * creature gets to without leaving anybody's reach, and if it is worth more there than anything the creature would do from where it
     * stands. A dragon goes round its kobolds before it breathes, or to where its breath catches one hero more. Once there it aims as from
     * anywhere.
     */
    private static void goToTheBestPlace(TurnApi api, MovementTactics moves, List<SaveAction> ready, double fromHere) {
        List<Placing> placings = ready.stream().map(action -> Placing.of(api, action)).toList();
        moves.walkToTheBest(cell -> placings.stream().mapToDouble(placing -> placing.worthFrom(cell, fromHere)).max().orElse(0), fromHere);
    }

    /**
     * An action and all that is at stake with it, to ask what it would be worth from another cell.
     *
     * @param aims where it would be aimed: where the opponents stand
     */
    private record Placing(Area area, List<Cell> aims, Stakes stakes, int cellFt) {

        static Placing of(TurnApi api, SaveAction action) {
            Stakes stakes = Aim.stakes(api.self(), api.openTo(action), victim -> worth(api, action, victim), friend -> harm(api, action, friend));
            return new Placing(action.area(), api.enemies().stream().map(Combatant::position).toList(), stakes, api.grid().cellFt());
        }

        /** The most it is worth from there, if that is more than {@code than}, else no more than {@code than}. */
        double worthFrom(Cell cell, double than) {
            return aims.stream().mapToDouble(aim -> stakes.worthIfMore(area, cell, aim, cellFt, than)).max().orElse(0);
        }
    }

    /** The one that is worth most before the creature has moved, the first of equals. */
    private static Optional<Plan> bestOf(TurnApi api, List<SaveAction> ready, Combatant damageTarget) {
        return Picks.firstMax(ready.stream().map(action -> fromHereOrOnceClose(api, action, damageTarget)).toList(), Plan::value);
    }

    /** What the best of the save actions that {@link #usedForAction} would weigh is worth; 0 when none is ready. */
    static double worthForAction(TurnApi api, Combatant damageTarget) {
        return bestOf(api, ready(api, SaveAction.Cost.ACTION), damageTarget).map(Plan::worth).orElse(0.0);
    }

    /** Nor is an action used that would do nothing, by a creature with nothing better to do. */
    private static boolean isWorthMoreThan(double otherwise, Plan plan) {
        return plan.value() > 0 && plan.value() > otherwise;
    }

    /**
     * Close in on {@code damageTarget} until it is near enough for the action to be aimed at it, as far as this turn
     * allows and the creature will go ({@link MovementTactics#closeIn}), and take the best aim from there. Empty when
     * no aim catches anybody even then.
     */
    private static Optional<Plan> afterClosingIn(TurnApi api, MovementTactics moves, SaveAction action, Combatant damageTarget) {
        moves.closeIn(damageTarget, action.area().aimedReachFt());
        return bestAim(api, action);
    }

    /**
     * After the action: use the bonus-action save action that is worth the most from where the creature stands, the
     * first of equals. Nothing happens when none is ready, none catches anybody, or the bonus action is spent.
     *
     * <p>The policy comes here only on a turn that got as far as attacking or casting. A turn whose action went to a heal or
     * a buff ends before this step, as it does before the policy's other bonus-action steps.
     */
    static void useForBonusAction(TurnApi api) {
        List<SaveAction> ready = ready(api, SaveAction.Cost.BONUS_ACTION);
        if (ready.isEmpty() || !api.resources().bonus()) {
            return;
        }
        List<Plan> plans = ready.stream().map(action -> bestAim(api, action)).flatMap(Optional::stream)
                .filter(plan -> plan.value() > 0).toList();
        Picks.firstMax(plans, Plan::value).ifPresent(best -> api.useSaveAction(best.action(), best.aims()));
    }

    // ---- as a part of a routine ----------------------------------------------------------------

    /**
     * Use the best of these {@code actions}, those that one part of the creature's attack routine may be, in place of the attack
     * that part would else be: of those that are ready, the one that is worth the most from where the creature stands, if that
     * is strictly more than {@code otherwise}. One that catches a single creature is aimed at {@code attacked}, any other as well
     * as it can be. Returns whether one was used.
     *
     * @param attacked whom the attack would be made at; null when none can be made at whom the creature goes for, and then every action
     *     is aimed as well as it can be
     * @param otherwise what is expected of the attack; 0 when none can be made
     */
    static boolean usedInRoutine(TurnApi api, List<SaveAction> actions, Combatant attacked, double otherwise) {
        return bestFromHere(api, actions, attacked)
                .filter(best -> best.value() > otherwise)
                .filter(best -> api.useInRoutine(best.action(), best.aims()).isPresent())
                .isPresent();
    }

    /**
     * Use the best of {@code breaths} ({@link TurnApi#breaths}) in place of an attack, if from where the creature stands it
     * catches somebody and is worth more than {@code otherwise}, the harm to friends counted against it. Returns whether one
     * was used.
     */
    static boolean breathed(TurnApi api, List<SaveAction> breaths, double otherwise) {
        return bestFromHere(api, breaths, null)
                .filter(best -> best.value() > otherwise)
                .filter(best -> api.breathe(best.action(), best.aims()).isPresent())
                .isPresent();
    }

    /** What the best of these actions would be worth from {@code cell}; 0 when none is ready or would be worth anything there. */
    static double worthFromCell(TurnApi api, List<SaveAction> actions, Cell cell) {
        return readyAmong(api, actions).stream().mapToDouble(action -> Placing.of(api, action).worthFrom(cell, 0)).max().orElse(0);
    }

    /**
     * What the best of these actions is worth from where the creature stands, in place of an attack at {@code attacked} (null: of
     * none); 0 when none is ready or catches anybody.
     */
    static double worthFromHere(TurnApi api, List<SaveAction> actions, Combatant attacked) {
        return bestFromHere(api, actions, attacked).map(Plan::worth).orElse(0.0);
    }

    /**
     * What the best of these actions is worth before the creature moves: from where it stands or, for one that catches nobody
     * from there, against {@code target} alone once the creature has closed in on it. 0 when none is ready. It is asked for by
     * a creature that weighs its routine against a save action used alone, and counts one as it would count alone, whoever it
     * would be aimed at: so an action that the routine has is never worth more without the rest of it.
     */
    static double worthOnceCloseTo(TurnApi api, List<SaveAction> actions, Combatant target) {
        return readyAmong(api, actions).stream().mapToDouble(action -> fromHereOrOnceClose(api, action, target).worth()).max().orElse(0);
    }

    /**
     * What the best of these actions is worth in place of an attack at {@code target}, before the creature moves and as
     * {@link #usedInRoutine} would then aim it: one that catches a single creature at {@code target}, from here or once the creature
     * has closed in, any other as {@link #worthOnceCloseTo} has it. 0 when none is ready.
     */
    static double worthInPlaceOfAnAttackAt(TurnApi api, List<SaveAction> actions, Combatant target) {
        return readyAmong(api, actions).stream()
                .mapToDouble(action -> isForOne(action) ? worthTo(api, action, target) : fromHereOrOnceClose(api, action, target).worth())
                .max().orElse(0);
    }

    /** Whether one of these actions is ready and would do something to {@code target} from this many feet. */
    static boolean works(TurnApi api, List<SaveAction> actions, int distanceFt, Combatant target) {
        return readyAmong(api, actions).stream()
                .anyMatch(action -> distanceFt <= action.area().aimedReachFt() && worthTo(api, action, target) > 0);
    }

    /** What the action is worth against {@code target} alone, aimed at it from here or once the creature has closed in on it. */
    private static double worthTo(TurnApi api, SaveAction action, Combatant target) {
        return aimedAt(api, action, target).map(Plan::value).orElseGet(() -> worthOnceClose(api, action, target));
    }

    private static Optional<Plan> bestFromHere(TurnApi api, List<SaveAction> actions, Combatant attacked) {
        List<Plan> plans = readyAmong(api, actions).stream()
                .map(action -> attacked != null && isForOne(action) ? aimedAt(api, action, attacked) : bestAim(api, action))
                .flatMap(Optional::stream).toList();
        return Picks.firstMax(plans, Plan::value);
    }

    private static boolean isForOne(SaveAction action) {
        return action.area() instanceof Area.Single each && each.creatures() == 1;
    }

    /** The action aimed at {@code target}; empty when it does not catch it from where the creature stands. */
    private static Optional<Plan> aimedAt(TurnApi api, SaveAction action, Combatant target) {
        return Aim.at(api, action, target, victim -> worth(api, action, victim)).map(aim -> Plan.of(action, aim));
    }

    /** Those of {@code actions} whose limits let the creature use them now. The engine is not asked about none. */
    private static List<SaveAction> readyAmong(TurnApi api, List<SaveAction> actions) {
        return actions.isEmpty() ? List.of() : actions.stream().filter(api::isReady).toList();
    }

    // ---- what one is worth ---------------------------------------------------------------------

    /** The creature's save actions of that cost whose limits let it use them now, in the order it lists them. */
    private static List<SaveAction> ready(TurnApi api, SaveAction.Cost cost) {
        return api.availableSaveActions().stream().filter(action -> action.cost() == cost).toList();
    }

    /**
     * What the action is worth before the creature moves: aimed as well as it can be from where the creature stands
     * or, when no aim catches anybody from there, against {@code damageTarget} alone, as if the approach will bring
     * that target into the area.
     */
    private static Plan fromHereOrOnceClose(TurnApi api, SaveAction action, Combatant damageTarget) {
        return bestAim(api, action).orElseGet(() -> Plan.onceClose(action, worthOnceClose(api, action, damageTarget)));
    }

    /**
     * What the action is expected to do to {@code damageTarget} alone once the creature has closed in on it, given
     * that no aim catches anybody from where the creature stands. That is nothing when the target is already near
     * enough to be aimed at: the aim at its own cell did not catch it (it is immune to the action), and going closer
     * cannot change that. Nor does going closer knock the target down or take hold of it, when the action asks for that.
     */
    private static double worthOnceClose(TurnApi api, SaveAction action, Combatant damageTarget) {
        int distanceFt = GridMath.distanceFt(api.self().position(), damageTarget.position());
        boolean closerChangesNothing = distanceFt <= action.area().aimedReachFt() || !action.mayTarget(api.self(), damageTarget);
        return closerChangesNothing ? 0 : worth(api, action, damageTarget);
    }

    /** The aim that makes the action worth the most from where the creature stands; empty when no aim catches anybody. */
    private static Optional<Plan> bestAim(TurnApi api, SaveAction action) {
        return Aim.best(api, action, victim -> worth(api, action, victim), friend -> harm(api, action, friend)).map(aim -> Plan.of(action, aim));
    }

    /**
     * What one creature caught is worth: the damage expected of it, but no more than it has left, and the rest. A spell that asks
     * for concentration is worth nothing to a creature that concentrates: it lets go of nothing that it holds.
     */
    static double worth(Outlook outlook, SaveAction action, Combatant victim) {
        return worth(outlook, action, victim, victim.hp());
    }

    /**
     * What it costs to catch a creature of the own side ({@link OwnSide}). A spell that asks for concentration and would keep its
     * caster from acting ends as it begins.
     */
    static double harm(Outlook outlook, SaveAction action, Combatant friend) {
        if (friend == outlook.self() && action.needsConcentration() && incapacitates(action)) {
            return OwnSide.NEVER;
        }
        double damage = action.averageDamageTo(friend);
        double later = action.averageLaterDamageTo(friend);
        boolean evades = action.halfOnSuccess() && friend.evades(action.save());
        double failed = evades ? (damage + later) / 2 : damage + later;
        double saved = action.halfOnSuccess() && !evades ? damage / 2 : 0;
        return OwnSide.harm(outlook, friend, worth(outlook, action, friend),
                new OwnSide.Blow(failed, saved, chanceToFail(outlook, action, friend)));
    }

    /** Whether a creature that fails its save cannot act any more. */
    static boolean incapacitates(SaveAction action) {
        return action.onFail().stream().anyMatch(rider -> !Collections.disjoint(rider.conditions(), Conditions.INCAPACITATING));
    }

    /** The same without the end that its Hit Points put to it: which of two is hurt the most, not what comes of it. */
    static double worthWhateverItHasLeft(Outlook outlook, SaveAction action, Combatant victim) {
        return worth(outlook, action, victim, Double.MAX_VALUE);
    }

    private static double worth(Outlook outlook, SaveAction action, Combatant victim, double mostDamage) {
        if (action.needsConcentration() && outlook.self().concentratingOn() != null) {
            return 0;
        }
        return Math.min(expectedDamage(outlook, action, victim), mostDamage) + worthBeyondDamage(outlook, action, victim);
    }

    /**
     * What a failed save does to the creature beyond damage, in damage prevented, as the policy values a control spell:
     * what its turns are worth while the effect lasts ({@link #turns}), at the chance that it fails and gets the effect
     * ({@link SpellReach#chanceToFailBeyondDamage}). An effect that keeps it
     * from acting, or has it grovel or run with somewhere to run to, denies whole turns ({@link TacticalPolicy#worthOfATurn(Outlook,
     * Combatant)}). One that puts its attacks at a Disadvantage or gives others Advantage against it denies two fifths of its attacks,
     * of those with a weapon or a spell ({@link TacticalPolicy#worthOfItsAttacks}), and nothing of a spell that asks for a save. One that
     * weakens it denies what {@link #weakening} says, and any other nothing. Nothing is denied by conditions it has already or is
     * immune to, now or by the time they would cost it anything ({@link Rider#feltOnTheTurnOf}), nor on a creature that cannot act as it
     * is: its turns are denied already.
     */
    private static double worthBeyondDamage(Outlook outlook, SaveAction action, Combatant victim) {
        if (!Conditions.canAct(victim)) {
            return 0;
        }
        double worth = 0;
        double fails = action.onFail().isEmpty() ? 0
                : SpellReach.chanceToFailBeyondDamage(outlook, SavingThrow.askedBy(action, victim), victim);
        for (Rider rider : action.onFail()) {
            Rider felt = rider.isNothingNewTo(victim) ? null : rider.feltOnTheTurnOf(victim).orElse(null);
            if (felt != null) {
                double denied = denied(outlook, felt, victim) + weakening(outlook, felt.limits().penalties(), victim);
                worth += fails * turns(outlook, felt, victim) * denied;
            }
        }
        return worth;
    }

    /**
     * What an effect takes off a turn of the creature's attacks by weakening it, at the assumed chance that they hit: two fifths of
     * them when it hinders the Strength of one that strikes with Strength, and what comes off a damage roll for each of them, the strikes
     * of a monk among them.
     */
    private static double weakening(Outlook outlook, Limits.Penalties penalties, Combatant victim) {
        boolean hinders = penalties.strength() && TacticalPolicy.strikesWithStrength(victim);
        double hindered = hinders ? SHARE_HINDERED * TacticalPolicy.attacksAsFeared(victim, outlook.self()) : 0;
        int hits = TacticalPolicy.attacksOf(victim) + TacticalPolicy.strikesOf(victim);
        double lessDamage = penalties.damage() == null ? 0 : penalties.damage().mean() * hits;
        return (hindered + lessDamage) * TacticalPolicy.ASSUMED_HIT;
    }

    /**
     * How many turns of the creature an effect lasts: the two that a control is assumed to deny, or one for what ends with
     * somebody's next turn. What ends with the next turn of the creature that uses the action takes none from an opponent that has
     * no turn before that one, which is so of some when the action is used at the end of somebody else's turn. And what a creature takes
     * off itself at the end of its turn (Self-Restoration) lasts it no longer than that one.
     */
    private static double turns(Outlook outlook, Rider rider, Combatant victim) {
        return switch (rider.until()) {
            case MINUTE, OPEN -> rider.isTakenOffBy(victim) ? 1 : TacticalPolicy.ROUNDS_DENIED;
            case START_OF_SOURCE_TURN, END_OF_SOURCE_TURN -> outlook.actsBefore(victim, outlook.self()) ? 1 : 0;
            case START_OF_TARGET_TURN, END_OF_TARGET_TURN, END_OF_THIS_TURN -> 1;
        };
    }

    /** What the effect denies of one turn of the creature. */
    private static double denied(Outlook outlook, Rider rider, Combatant victim) {
        if (!Collections.disjoint(rider.conditions(), Conditions.INCAPACITATING) || takesTheTurn(outlook, rider.limits().compulsion(), victim)) {
            return TacticalPolicy.worthOfATurn(outlook, victim);
        }
        return Collections.disjoint(rider.conditions(), HINDERING) ? 0 : SHARE_HINDERED * TacticalPolicy.worthOfItsAttacks(victim, outlook.self());
    }

    private static boolean takesTheTurn(Outlook outlook, Limits.Compulsion compulsion, Combatant victim) {
        return switch (compulsion) {
            case GROVEL -> true;
            case FLIGHT -> outlook.hasSomewhereToRun(victim);
            case NONE -> false;
        };
    }

    /** The damage a creature in the area is expected to take. What a spell does later it does to whoever failed. */
    static double expectedDamage(Outlook outlook, SaveAction action, Combatant victim) {
        double damage = action.averageDamageTo(victim);
        double later = action.averageLaterDamageTo(victim);
        if (damage == 0 && later == 0) {
            return 0;
        }
        boolean evades = action.halfOnSuccess() && victim.evades(action.save());
        return expected(action, damage, later, chanceToFail(outlook, action, victim), evades);
    }

    /** The same where there is nobody to ask how likely the save is failed: at the assumed chance. */
    static double assumedDamage(SaveAction action, Combatant victim) {
        return expected(action, action.averageDamageTo(victim), action.averageLaterDamageTo(victim), TacticalPolicy.ASSUMED_SAVE_FAIL, false);
    }

    private static double chanceToFail(Outlook outlook, SaveAction action, Combatant victim) {
        return outlook.chanceToFail(victim, SavingThrow.askedBy(action, victim));
    }

    /** What is left of that average damage, and of what comes later, for one that fails the save with this chance. */
    private static double expected(SaveAction action, double damage, double later, double fails, boolean evades) {
        return damage * shareTaken(fails, action.halfOnSuccess(), evades) + later * (evades ? fails / 2 : fails);
    }

    /**
     * The share of the damage that is expected to come through a save that is failed with this chance: all of it on a failure and half
     * or none on a success, and with Evasion half on a failure and none on a success.
     *
     * @param evades the save is one that Evasion counts for, and the creature has it now
     */
    static double shareTaken(double fails, boolean halfOnSuccess, boolean evades) {
        if (evades) {
            return fails / 2;
        }
        return fails + (1 - fails) * (halfOnSuccess ? 0.5 : 0);
    }

    /**
     * What there is to fear on a turn of {@code creature} from its own save actions, breaths and spells alike: the damage expected of
     * the best that costs its action and that it has left, to one creature that nothing protects. One that asks something of its
     * targets counts for nothing: whom it could be used on is not known here.
     */
    static double feared(Outlook outlook, Combatant creature) {
        double most = 0;
        for (SaveAction action : creature.statBlock().saveActions()) {
            boolean ofUse = action.cost() == SaveAction.Cost.ACTION
                    && (action.targetNeeds() == null || action.targetNeeds().sparesOnlyItsOwn());
            if (ofUse && outlook.isReady(creature, action)) {
                most = Math.max(most, expected(action, action.averageDamage(), action.averageLaterDamage(), TacticalPolicy.ASSUMED_SAVE_FAIL, false));
            }
        }
        return most;
    }
}
