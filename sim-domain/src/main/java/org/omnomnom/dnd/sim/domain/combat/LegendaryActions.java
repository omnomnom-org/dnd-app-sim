package org.omnomnom.dnd.sim.domain.combat;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.core.Picks;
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
     * What a boss could do with one legendary action, and what it expects of it by its {@link TurnPolicy}. An attack is made with
     * {@code weapon}, after the walk {@code walk} or the teleport to {@code teleportTo} when one of them is not null. A save action
     * ({@code weapon} is null) is aimed at {@code aims}, one for all but a spell for several creatures. A spell on the boss itself has
     * neither a weapon nor an aim.
     */
    private record Plan(LegendaryOption option, AttackProfile weapon, Combatant target, Route walk, Cell teleportTo, List<Cell> aims, double value) {

        static Plan attack(LegendaryOption option, AttackProfile weapon, Combatant target, double value) {
            return new Plan(option, weapon, target, null, null, List.of(), value);
        }

        Plan afterWalk(Route route) {
            return new Plan(option, weapon, target, route, null, aims, value);
        }

        Plan afterTeleport(Cell to) {
            return new Plan(option, weapon, target, null, to, aims, value);
        }

        static Plan saveAction(LegendaryOption option, Aim aim) {
            return new Plan(option, null, null, null, null, aim.cells(), aim.value());
        }

        static Plan onItself(LegendaryOption option, double value) {
            return new Plan(option, null, null, null, null, List.of(), value);
        }
    }

    private final FightContext ctx;
    private final Resolvers resolvers;
    private final Function<Combatant, TurnPolicy> policyFor;
    /** The once-a-round options each boss has taken since its own turn last started, by boss id. */
    private final Map<String, Set<LegendaryOption>> takenThisRound = new HashMap<>();

    LegendaryActions(FightContext ctx, Resolvers resolvers, Function<Combatant, TurnPolicy> policyFor) {
        this.ctx = ctx;
        this.resolvers = resolvers;
        this.policyFor = policyFor;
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
            List<Combatant> opponents = nearestFirst(boss);
            if (!opponents.isEmpty()) {
                useBestOption(boss, opponents);
            }
        }
    }

    private List<Combatant> nearestFirst(Combatant boss) {
        return ctx.roster().opponentsToFight(boss).stream().sorted(Comparator.comparingInt(o -> ctx.distanceFt(boss, o))).toList();
    }

    /**
     * Use the option that the boss's policy expects the most of: an attack from where the boss can get to, a save action aimed from
     * where it stands, or a spell on itself. An attack goes at the first in the policy's order whom the boss can get to. When no
     * option can be used, or none is worth anything, the legendary action is kept. An option that can be taken once a round is left
     * out until the boss's next turn once it has been taken.
     */
    private void useBestOption(Combatant boss, List<Combatant> opponents) {
        Set<LegendaryOption> taken = takenThisRound.getOrDefault(boss.id(), Set.of());
        List<Plan> plans = new ArrayList<>();
        Weighing weighing = new Weighing(boss, opponents, plans);
        boss.spec().legendaryOptions().stream().filter(option -> !taken.contains(option)).forEach(weighing::add);
        Optional<Plan> best = Picks.firstMax(plans.stream().filter(plan -> plan.value() > 0).toList(), Plan::value);
        if (best.isPresent() && resolvers.answered(() -> carriedOut(boss, best.get(), weighing))
                && best.get().option().oncePerRound()) {
            takenThisRound.computeIfAbsent(boss.id(), id -> new HashSet<>()).add(best.get().option());
        }
    }

    /** One choice of an option in the making: what the boss could do with each, as its policy sees it. */
    private final class Weighing {
        private final Combatant boss;
        /** The nearest first. */
        private final List<Combatant> opponents;
        private final List<Plan> plans;
        private final LegendaryMoves moves;
        private final TurnPolicy policy;
        /** What it sees of the fight. It has a turn's eyes, and nothing of a turn to spend. */
        private final Outlook outlook;

        Weighing(Combatant boss, List<Combatant> opponents, List<Plan> plans) {
            this.boss = boss;
            this.opponents = opponents;
            this.plans = plans;
            this.moves = new LegendaryMoves(ctx, boss);
            this.policy = policyFor.apply(boss);
            this.outlook = new TurnActions(boss, new TurnResources(0, 0), resolvers);
        }

        void add(LegendaryOption option) {
            SaveAction action = option.saveAction();
            if (action != null && outlook.isReady(action)) {
                policy.bestAim(outlook, action).ifPresent(aim -> plans.add(Plan.saveAction(option, aim)));
            }
            if (option.onItself() != null && !boss.isBarredFromSpells()) {
                plans.add(Plan.onItself(option, policy.worthOf(outlook, option.onItself())));
            }
            for (AttackProfile weapon : option.attacks().stream().filter(boss::mayMake).toList()) {
                inOrder(weapon).stream().flatMap(target -> planFor(option, weapon, target).stream()).findFirst().ifPresent(plans::add);
            }
        }

        List<Combatant> inOrder(AttackProfile weapon) {
            return policy.inOrder(outlook, weapon, opponents);
        }

        /**
         * How the boss could attack its target with this weapon: from where it stands, or after the option's move. An
         * option that walks takes the planner's walk to the nearest free cell from which the weapon reaches, round walls
         * and creatures, and takes whatever that walk provokes; one that teleports lands on the nearest such cell. There
         * is no plan when no free cell within the option's move lets the weapon reach.
         */
        private Optional<Plan> planFor(LegendaryOption option, AttackProfile weapon, Combatant target) {
            int reachFt = reachFt(weapon);
            int distanceFt = ctx.distanceFt(boss, target);
            Plan attack = Plan.attack(option, weapon, target, policy.worthOf(outlook, weapon, target));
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
    }

    /**
     * Spend a legendary action on the plan; false when it came to nothing, and the legendary action is kept. A move
     * that is refused spends nothing. A boss struck down, held or left unable to act on its walk has spent the legendary
     * action and makes no attack: the move and opportunity events tell what happened, and no Legendary event is logged.
     */
    private boolean carriedOut(Combatant boss, Plan plan, Weighing weighing) {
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
            attack(boss, plan.target(), plan.weapon(), weighing);
        }
        return true;
    }

    /** A spell is logged as a cast; of its rolls, those that {@code target} drops before go at the others in the order of preference. */
    private void attack(Combatant boss, Combatant target, AttackProfile weapon, Weighing weighing) {
        if (weapon.isASpell()) {
            List<Combatant> others = weighing.inOrder(weapon).stream().filter(o -> o != target).toList();
            resolvers.monsterSpells().cast(boss, target, weapon, others, SaveAction.Cost.LEGENDARY, null);
        } else {
            Dealt dealt = resolvers.weapons().resolve(boss, target, weapon, WeaponAttackResolver.Source.LEGENDARY).orElse(Dealt.NOTHING);
            ctx.log(new CombatEvent.Legendary(boss.id(), target.id(), dealt.damage(), dealt.taken()));
        }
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
