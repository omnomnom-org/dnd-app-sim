package org.omnomnom.dnd.sim.domain.combat;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.core.Picks;
import org.omnomnom.dnd.sim.domain.grid.Area;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.grid.Route;

/**
 * Legendary actions: a boss acting at the end of other creatures' turns. It spends one legendary action on one of its
 * {@link LegendaryOption}s (the named attack, after the move the option allows, or from where it stands the option's save action
 * or its spell on the boss itself) and, as the rules require, only while it can act. An option's move is a walk like any other, cell by
 * cell along a route, or a teleport: see {@link LegendaryMoves}.
 */
final class LegendaryActions {

    /**
     * What a boss has decided to do with one legendary action, and the damage it expects of it. An attack is made with
     * {@code weapon}, after the walk {@code walk} or the teleport to {@code teleportTo} when one of them is not null,
     * and is worth the weapon's average damage to its target. A save action ({@code weapon} is null) is aimed at {@code aims},
     * one for all but a spell for several creatures, and is worth its average damage to each opponent caught, added up. A spell
     * on the boss itself has neither a weapon nor an aim, and is worth nothing beside what does damage.
     */
    private record Plan(LegendaryOption option, AttackProfile weapon, Route walk, Cell teleportTo, List<Cell> aims, double value) {

        static Plan attack(LegendaryOption option, AttackProfile weapon, Combatant target) {
            return new Plan(option, weapon, null, null, List.of(), weapon.averageDamageTo(target));
        }

        Plan afterWalk(Route route) {
            return new Plan(option, weapon, route, null, aims, value);
        }

        Plan afterTeleport(Cell to) {
            return new Plan(option, weapon, null, to, aims, value);
        }

        static Plan saveAction(LegendaryOption option, List<Cell> aims, List<Combatant> caught) {
            double value = caught.stream().mapToDouble(option.saveAction()::averageDamageTo).sum();
            return new Plan(option, null, null, null, aims, value);
        }

        static Plan onItself(LegendaryOption option) {
            return new Plan(option, null, null, null, List.of(), 0);
        }
    }

    private final FightContext ctx;
    private final Resolvers resolvers;
    /** The once-a-round options each boss has taken since its own turn last started, by boss id. */
    private final Map<String, Set<LegendaryOption>> takenThisRound = new HashMap<>();

    LegendaryActions(FightContext ctx, Resolvers resolvers) {
        this.ctx = ctx;
        this.resolvers = resolvers;
    }

    /**
     * The start of {@code c}'s own turn, whether or not it can act on it: a boss gets its legendary actions back, and
     * may again take the options it can take only once a round.
     */
    void startTurnOf(Combatant c) {
        if (c.legendaryMax() > 0) {
            c.refreshLegendary();
            takenThisRound.remove(c.id());
        }
    }

    /** At the end of {@code justActed}'s turn, each other conscious boss may spend one legendary action. */
    void takeAfterTurnOf(Combatant justActed, List<Combatant> combatants) {
        for (Combatant boss : combatants) {
            if (boss != justActed && boss.isConscious() && boss.legendaryRemaining() > 0) {
                act(boss);
            }
        }
    }

    private void act(Combatant boss) {
        if (Conditions.canAct(boss)) {
            nearestOpponent(boss).ifPresent(target -> useBestOption(boss, target));
        }
    }

    private Optional<Combatant> nearestOpponent(Combatant boss) {
        return Picks.firstMax(ctx.roster().opponentsToFight(boss), t -> -ctx.distanceFt(boss, t));
    }

    /**
     * Use the option worth the most: an attack on {@code target} from where the boss can get to, or a save action
     * aimed from where it stands. Do nothing if none can be used. An option that can be taken once a round is left out
     * until the boss's next turn once it has been taken.
     */
    private void useBestOption(Combatant boss, Combatant target) {
        Set<LegendaryOption> taken = takenThisRound.getOrDefault(boss.id(), Set.of());
        LegendaryMoves moves = new LegendaryMoves(ctx, boss);
        List<Plan> plans = new ArrayList<>();
        for (LegendaryOption option : boss.spec().legendaryOptions()) {
            if (taken.contains(option)) {
                continue;
            }
            if (option.saveAction() != null) {
                savePlan(boss, option).ifPresent(plans::add);
            }
            if (option.onItself() != null && !option.onItself().effect().isNothingNewTo(boss)) {
                plans.add(Plan.onItself(option));
            }
            for (AttackProfile weapon : option.attacks()) {
                planFor(boss, target, option, weapon, moves).ifPresent(plans::add);
            }
        }
        Optional<Plan> best = Picks.firstMax(plans, Plan::value);
        if (best.isPresent() && carriedOut(boss, target, best.get()) && best.get().option().oncePerRound()) {
            takenThisRound.computeIfAbsent(boss.id(), id -> new HashSet<>()).add(best.get().option());
        }
    }

    /**
     * Spend a legendary action on the plan; false when it came to nothing, and the legendary action is kept. A move
     * that is refused spends nothing. A boss struck down, held or left unable to act on its walk has spent the legendary
     * action and makes no attack: the move and opportunity events tell what happened, and no Legendary event is logged.
     */
    private boolean carriedOut(Combatant boss, Combatant target, Plan plan) {
        if (plan.option().onItself() != null) {
            resolvers.monsterSpells().castOnItself(boss, plan.option().onItself(), SaveAction.Cost.LEGENDARY);
            return boss.spendLegendary();
        }
        if (plan.weapon() == null) {
            // Logged as an AbilityUse by the resolver; Legendary stays the event of a legendary attack.
            return resolvers.saveActions().use(boss, plan.option().saveAction(), plan.aims()).isPresent() && boss.spendLegendary();
        }
        MoveOutcome moved = moved(boss, plan);
        if (moved == MoveOutcome.REFUSED || !boss.spendLegendary()) {
            return false;
        }
        if (moved == MoveOutcome.ARRIVED && Conditions.canAct(boss)) {
            attack(boss, target, plan.weapon());
        }
        return true;
    }

    /** A spell is logged as a cast; of its rolls, those that {@code target} drops before go at the nearest of the others. */
    private void attack(Combatant boss, Combatant target, AttackProfile weapon) {
        if (weapon.isASpell()) {
            List<Combatant> others = ctx.roster().opponentsToFight(boss).stream()
                    .filter(o -> o != target).sorted(Comparator.comparingInt(o -> ctx.distanceFt(boss, o))).toList();
            resolvers.monsterSpells().cast(boss, target, weapon, others, SaveAction.Cost.LEGENDARY, null);
        } else {
            Dealt dealt = resolvers.weapons().resolve(boss, target, weapon, WeaponAttackResolver.Source.LEGENDARY).orElse(Dealt.NOTHING);
            ctx.log(new CombatEvent.Legendary(boss.id(), target.id(), dealt.damage(), dealt.taken()));
        }
    }

    /**
     * How the boss could use the option's save action from where it stands: aimed at the cell of the opponent that
     * makes it catch the most opponents, the first of equals; a spell for several creatures at the first of those it can be
     * aimed at. Empty when the action is spent or catches nobody. An
     * action without damage is worth nothing beside an attack, so it is used when there is no attack to make; and only
     * on somebody it does something new to.
     */
    private Optional<Plan> savePlan(Combatant boss, LegendaryOption option) {
        SaveAction action = option.saveAction();
        if (!resolvers.saveActions().isAvailable(boss, action)) {
            return Optional.empty();
        }
        List<Cell> aims = aims(boss, action);
        return aims.isEmpty() ? Optional.empty() : Optional.of(Plan.saveAction(option, aims, caught(boss, action, aims)));
    }

    /** What to aim the action at; empty when no aim catches anybody. */
    private List<Cell> aims(Combatant boss, SaveAction action) {
        List<Combatant> opponents = ctx.roster().opponentsToFight(boss);
        if (action.area() instanceof Area.Single each) {
            return opponents.stream().filter(o -> caught(boss, action, List.of(o.position())).contains(o)).limit(each.creatures())
                    .map(Combatant::position).toList();
        }
        return Picks.firstMax(opponents, o -> caught(boss, action, List.of(o.position())).size()).map(Combatant::position)
                .filter(aim -> !caught(boss, action, List.of(aim)).isEmpty()).stream().toList();
    }

    /** The opponents that the save action, aimed at {@code aims}, can hurt or does something new to. */
    private List<Combatant> caught(Combatant boss, SaveAction action, List<Cell> aims) {
        return resolvers.saveActions().victims(boss, action, aims).stream()
                .filter(victim -> action.averageDamageTo(victim) > 0
                        || !action.onFail().stream().allMatch(rider -> rider.isNothingNewTo(victim)))
                .toList();
    }

    /**
     * How the boss could attack {@code target} with this weapon: from where it stands, or after the option's move. An
     * option that walks takes the planner's walk to the nearest free cell from which the weapon reaches, round walls
     * and creatures, and takes whatever that walk provokes; one that teleports lands on the nearest such cell. There
     * is no plan when no free cell within the option's move lets the weapon reach.
     */
    private Optional<Plan> planFor(
            Combatant boss, Combatant target, LegendaryOption option, AttackProfile weapon, LegendaryMoves moves) {
        int reachFt = reachFt(weapon);
        int distanceFt = ctx.distanceFt(boss, target);
        Plan attack = Plan.attack(option, weapon, target);
        if (distanceFt <= reachFt) {
            return distanceFt > 0 || weapon.kind() != AttackKind.MELEE
                    ? Optional.of(attack)
                    : Optional.empty();
        }
        if (option.provokes()) {
            return moves.walkTo(target.position(), reachFt, walkBudgetFt(boss, option)).map(attack::afterWalk);
        }
        return moves.teleportTo(target.position(), reachFt, option.moveFt()).map(attack::afterTeleport);
    }

    /**
     * How far an option that walks lets the boss go: anything that holds the boss in place holds this back too, and a
     * Prone boss walks nowhere (it stands up on its own turn).
     */
    private static int walkBudgetFt(Combatant boss, LegendaryOption option) {
        return boss.hasCondition(Condition.PRONE) ? 0 : Math.min(option.moveFt(), Conditions.effectiveSpeedFt(boss));
    }

    /** Make the plan's move, if it has one; a plan without one has arrived where it is. */
    private MoveOutcome moved(Combatant boss, Plan plan) {
        if (plan.walk() != null) {
            return resolvers.movement().move(boss, plan.walk(), new TurnResources(walkBudgetFt(boss, plan.option()), 0));
        }
        if (plan.teleportTo() != null) {
            boolean landed = resolvers.movement().teleport(boss, plan.teleportTo(), plan.option().moveFt());
            return landed ? MoveOutcome.ARRIVED : MoveOutcome.REFUSED;
        }
        return MoveOutcome.ARRIVED;
    }

    /** How far a weapon reaches: its melee reach, else its longest stated range, else the standard 5 ft. */
    private static int reachFt(AttackProfile weapon) {
        if (weapon.kind() == AttackKind.MELEE) {
            return weapon.reachFtOrDefault();
        }
        if (weapon.rangeLongFt() != null) {
            return weapon.rangeLongFt();
        }
        return weapon.rangeFt() != null ? weapon.rangeFt() : AttackProfile.DEFAULT_REACH_FT;
    }
}
