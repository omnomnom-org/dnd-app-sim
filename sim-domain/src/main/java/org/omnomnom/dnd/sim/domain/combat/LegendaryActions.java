package org.omnomnom.dnd.sim.domain.combat;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.core.Picks;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.grid.GridMath;

/**
 * Legendary actions: a boss acting at the end of other creatures' turns. A boss whose stat block was compiled into
 * {@link LegendaryOption}s uses those (the named attack, after the move the option allows, or the option's save action
 * from where it stands) and, as the rules require, only while it can act. Every compiled monster that has legendary
 * actions has options. A combatant built by hand with legendary actions and no options, as the bosses of the
 * hand-written golden fights are, gets an approximation: one attack with its strongest weapon against the nearest
 * opponent already in reach, even while incapacitated. Legendary options that are neither an attack nor a save action
 * are not modelled.
 */
final class LegendaryActions {

    /**
     * What a boss has decided to do with one legendary action, and the damage it expects of it. An attack is made with
     * {@code weapon}, after a move to {@code moveTo} if not null, and is worth the weapon's average damage. A save
     * action ({@code weapon} is null) is aimed at {@code aim} and is worth its average damage for each opponent caught.
     */
    private record Plan(LegendaryOption option, AttackProfile weapon, Cell moveTo, Cell aim, double value) {

        static Plan attack(LegendaryOption option, AttackProfile weapon, Cell moveTo) {
            return new Plan(option, weapon, moveTo, null, weapon.averageDamage());
        }

        static Plan saveAction(LegendaryOption option, Cell aim, int caught) {
            return new Plan(option, null, null, aim, option.saveAction().averageDamage() * caught);
        }
    }

    private final FightContext ctx;
    private final TurnActions.Resolvers resolvers;
    /** The once-a-round options each boss has taken since its own turn last started, by boss id. */
    private final Map<String, Set<LegendaryOption>> takenThisRound = new HashMap<>();

    LegendaryActions(FightContext ctx, TurnActions.Resolvers resolvers) {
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
        if (boss.spec().legendaryOptions().isEmpty()) {
            attackWithStrongestWeapon(boss);
        } else if (Conditions.canAct(boss)) {
            nearestOpponent(boss).ifPresent(target -> useBestOption(boss, target));
        }
    }

    private Optional<Combatant> nearestOpponent(Combatant boss) {
        return Picks.firstMax(ctx.roster().consciousOpponents(boss), t -> -ctx.distanceFt(boss, t));
    }

    // ---- compiled legendary options ------------------------------------------------------------

    /**
     * Use the option worth the most: an attack on {@code target} from where the boss can get to, or a save action
     * aimed from where it stands. Do nothing if none can be used. An option that can be taken once a round is left out
     * until the boss's next turn once it has been taken.
     */
    private void useBestOption(Combatant boss, Combatant target) {
        Set<LegendaryOption> taken = takenThisRound.getOrDefault(boss.id(), Set.of());
        List<Plan> plans = new ArrayList<>();
        for (LegendaryOption option : boss.spec().legendaryOptions()) {
            if (taken.contains(option)) {
                continue;
            }
            if (option.saveAction() != null) {
                savePlan(boss, option).ifPresent(plans::add);
            }
            for (AttackProfile weapon : option.attacks()) {
                planFor(boss, target, option, weapon).ifPresent(plans::add);
            }
        }
        Optional<Plan> best = Picks.firstMax(plans, Plan::value);
        if (best.isPresent() && carriedOut(boss, target, best.get()) && best.get().option().oncePerRound()) {
            takenThisRound.computeIfAbsent(boss.id(), id -> new HashSet<>()).add(best.get().option());
        }
    }

    /** Spend a legendary action on the plan; false when it came to nothing, and the legendary action is kept. */
    private boolean carriedOut(Combatant boss, Combatant target, Plan plan) {
        if (plan.weapon() == null) {
            // Logged as an AbilityUse by the resolver; Legendary stays the event of a legendary attack.
            return resolvers.saveActions().use(boss, plan.option().saveAction(), plan.aim()).isPresent() && boss.spendLegendary();
        }
        if (!moved(boss, plan) || !boss.spendLegendary()) {
            return false;
        }
        int dealt = resolvers.weapons()
                .resolve(boss, target, plan.weapon(), WeaponAttackResolver.Source.OPPORTUNITY)
                .orElse(0);
        ctx.log(new CombatEvent.Legendary(boss.id(), target.id(), dealt));
        return true;
    }

    /**
     * How the boss could use the option's save action from where it stands: aimed at the cell of the opponent that
     * makes it catch the most opponents, the first of equals. Empty when the action is spent or catches nobody.
     */
    private Optional<Plan> savePlan(Combatant boss, LegendaryOption option) {
        SaveAction action = option.saveAction();
        if (!resolvers.saveActions().isAvailable(boss, action)) {
            return Optional.empty();
        }
        return Picks.firstMax(ctx.roster().consciousOpponents(boss), o -> caught(boss, action, o.position()))
                .map(Combatant::position)
                .filter(aim -> caught(boss, action, aim) > 0)
                .map(aim -> Plan.saveAction(option, aim, caught(boss, action, aim)));
    }

    /** How many opponents the save action affects when the boss aims it at {@code aim}. */
    private int caught(Combatant boss, SaveAction action, Cell aim) {
        return resolvers.saveActions().victims(boss, action, aim).size();
    }

    /** How the boss could attack {@code target} with this weapon: from where it stands, or after the option's move. */
    private Optional<Plan> planFor(Combatant boss, Combatant target, LegendaryOption option, AttackProfile weapon) {
        int reachFt = reachFt(weapon);
        int distanceFt = ctx.distanceFt(boss, target);
        if (distanceFt <= reachFt) {
            return distanceFt > 0 || weapon.kind() != AttackKind.MELEE
                    ? Optional.of(Plan.attack(option, weapon, null))
                    : Optional.empty();
        }
        int cellFt = ctx.grid().cellFt();
        int steps = GridMath.stepDistance(boss.position(), target.position()) - Math.max(1, reachFt / cellFt);
        // Real movement is held back by anything that holds the boss in place; a teleport is not.
        int budgetFt = option.provokes() ? Math.min(option.moveFt(), Conditions.effectiveSpeedFt(boss)) : option.moveFt();
        if (steps <= 0 || steps * cellFt > budgetFt) {
            return Optional.empty();
        }
        Cell dest = MovementResolver.linePath(boss.position(), target.position()).get(steps);
        return Optional.of(Plan.attack(option, weapon, dest));
    }

    /** Make the plan's move, if it has one; false if the way is blocked. */
    private boolean moved(Combatant boss, Plan plan) {
        if (plan.moveTo() == null) {
            return true;
        }
        TurnResources budget = new TurnResources(plan.option().moveFt(), 0);
        return resolvers.movement().moveTo(boss, plan.moveTo(), budget, plan.option().provokes());
    }

    // ---- the approximation for a hand-built boss without options -------------------------------

    private void attackWithStrongestWeapon(Combatant boss) {
        AttackProfile weapon = Picks.firstMax(boss.activeAttacks(), w -> w.damage().mean()).orElse(null);
        if (weapon == null) {
            return;
        }
        Optional<Combatant> nearest = nearestOpponent(boss);
        if (nearest.isEmpty() || ctx.distanceFt(boss, nearest.get()) > reachFt(weapon) || !boss.spendLegendary()) {
            return;
        }
        Combatant target = nearest.get();
        int dealt = resolvers.weapons().resolve(boss, target, weapon, WeaponAttackResolver.Source.OPPORTUNITY).orElse(0);
        ctx.log(new CombatEvent.Legendary(boss.id(), target.id(), dealt));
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
