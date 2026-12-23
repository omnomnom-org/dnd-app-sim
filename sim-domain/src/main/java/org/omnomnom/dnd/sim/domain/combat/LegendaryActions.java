package org.omnomnom.dnd.sim.domain.combat;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.core.Picks;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.grid.GridMath;

/**
 * Legendary actions: a boss acting at the end of other creatures' turns. A boss whose stat block was compiled into
 * {@link LegendaryOption}s uses those (the named attack, after the move the option allows) and, as the rules require,
 * only while it can act. A boss without options keeps the older approximation: one attack with its strongest weapon
 * against the nearest opponent already in reach, even while incapacitated. Legendary options that are not attacks are
 * not modelled.
 */
final class LegendaryActions {

    /** What a boss has decided to do with one legendary action: an attack, after a move to {@code moveTo} if not null. */
    private record Plan(LegendaryOption option, AttackProfile weapon, Cell moveTo) {}

    private final FightContext ctx;
    private final TurnActions.Resolvers resolvers;

    LegendaryActions(FightContext ctx, TurnActions.Resolvers resolvers) {
        this.ctx = ctx;
        this.resolvers = resolvers;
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

    /** Use the option that deals the most to {@code target} from where the boss can get to; do nothing if none can. */
    private void useBestOption(Combatant boss, Combatant target) {
        List<Plan> plans = new ArrayList<>();
        for (LegendaryOption option : boss.spec().legendaryOptions()) {
            for (AttackProfile weapon : option.attacks()) {
                planFor(boss, target, option, weapon).ifPresent(plans::add);
            }
        }
        Optional<Plan> best = Picks.firstMax(plans, p -> p.weapon().averageDamage());
        if (best.isEmpty() || !moved(boss, best.get()) || !boss.spendLegendary()) {
            return;
        }
        int dealt = resolvers.weapons()
                .resolve(boss, target, best.get().weapon(), WeaponAttackResolver.Source.OPPORTUNITY)
                .orElse(0);
        ctx.log(new CombatEvent.Legendary(boss.id(), target.id(), dealt));
    }

    /** How the boss could attack {@code target} with this weapon: from where it stands, or after the option's move. */
    private Optional<Plan> planFor(Combatant boss, Combatant target, LegendaryOption option, AttackProfile weapon) {
        int reachFt = reachFt(weapon);
        int distanceFt = ctx.distanceFt(boss, target);
        if (distanceFt <= reachFt) {
            return distanceFt > 0 || weapon.kind() != AttackKind.MELEE
                    ? Optional.of(new Plan(option, weapon, null))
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
        return Optional.of(new Plan(option, weapon, dest));
    }

    /** Make the plan's move, if it has one; false if the way is blocked. */
    private boolean moved(Combatant boss, Plan plan) {
        if (plan.moveTo() == null) {
            return true;
        }
        TurnResources budget = new TurnResources(plan.option().moveFt(), 0);
        return resolvers.movement().moveTo(boss, plan.moveTo(), budget, plan.option().provokes());
    }

    // ---- the approximation for a boss without compiled options ---------------------------------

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
