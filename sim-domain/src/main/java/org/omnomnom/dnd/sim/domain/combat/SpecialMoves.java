package org.omnomnom.dnd.sim.domain.combat;

import java.util.List;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.grid.Route;

/**
 * Makes the {@link SpecialMove}s of a creature on its turn. Each is refused, with nothing changed, spent or logged, when the
 * creature does not have it, its limit or the turn does not allow it, or it would come to nothing. Whether the creature can act
 * at all is for whoever calls to ask. A use is logged as the use of an ability, before what it leads to.
 */
final class SpecialMoves {

    private final FightContext ctx;
    private final MovementResolver movement;
    private final WeaponAttackResolver weapons;
    /** Keeps count of the uses, beside those of the save actions. */
    private final SaveActionResolver uses;

    SpecialMoves(FightContext ctx, MovementResolver movement, WeaponAttackResolver weapons, SaveActionResolver uses) {
        this.ctx = ctx;
        this.movement = movement;
        this.weapons = weapons;
        this.uses = uses;
    }

    /** The moves of {@code self} whose limits let it make them now, in its own order. */
    List<SpecialMove> available(Combatant self) {
        List<SpecialMove> own = self.statBlock().specialMoves();
        return own.isEmpty() ? own : own.stream().filter(move -> isAvailable(self, move)).toList();
    }

    /** Its limit lets it, and a move that is a spell is not one the creature is kept from casting. */
    private boolean isAvailable(Combatant self, SpecialMove move) {
        return uses.isAvailable(self, move) && !(move.isASpell() && self.features().stream().anyMatch(Feature::forbidsCasting));
    }

    /**
     * A Bonus Action for more movement this turn: the creature's Speed as it is now, or half of it rounded down. A creature
     * that is held in place gains nothing, and one that lies Prone does not charge: both are refused.
     */
    boolean charge(Combatant self, SpecialMove.Charge charge, TurnResources turn) {
        int speedFt = Conditions.effectiveSpeedFt(self);
        if (!turn.bonus || speedFt == 0 || self.hasCondition(Condition.PRONE) || !available(self).contains(charge)) {
            return false;
        }
        use(self, charge, SaveAction.Cost.BONUS_ACTION, turn);
        turn.movementFt += charge.feet(speedFt);
        return true;
    }

    /**
     * A Bonus Action on a turn on which an attack of the creature's has damaged one that was Bloodied before it: a walk of up to
     * half its Speed, which provokes as any other, then the attack at {@code target}. The attack is lost when the walk is cut
     * short out of its reach or leaves the creature unable to act.
     *
     * @param walk the walk to where it attacks from; null to attack from where it stands
     */
    boolean rampage(Combatant self, SpecialMove.Rampage rampage, Combatant target, Route walk, TurnResources turn) {
        if (!turn.bonus || !turn.hurtTheBloodied() || !target.isInTheFight() || !available(self).contains(rampage)) {
            return false;
        }
        int halfSpeedFt = Conditions.effectiveSpeedFt(self) / 2;
        Cell from = walk == null ? self.position() : walk.end();
        int distanceFt = ctx.grid().distanceFt(from, target.position());
        boolean inReach = distanceFt > 0 && distanceFt <= rampage.attack().reachFtOrDefault() && !target.isSparedFrom(self, rampage.attack());
        if (!inReach || walk != null && !movement.mayWalk(self, walk, halfSpeedFt)) {
            return false;
        }
        use(self, rampage, SaveAction.Cost.BONUS_ACTION, turn);
        if (walk != null) {
            movement.move(self, walk, new TurnResources(halfSpeedFt, 0));
        }
        if (Conditions.canAct(self)) {
            weapons.attackOnItsTurn(self, target, rampage.attack(), turn, false);
        }
        return true;
    }

    /**
     * To {@code dest}, at the move's cost and within its range, as {@link MovementResolver#teleport} has it. One that is a spell is
     * logged as a cast, after what it led to.
     */
    boolean teleport(Combatant self, SpecialMove.Teleport teleport, Cell dest, TurnResources turn) {
        boolean canPay = teleport.cost() == SaveAction.Cost.ACTION ? turn.action : turn.bonus;
        if (!canPay || !available(self).contains(teleport) || !movement.mayTeleport(self, dest, teleport.rangeFt())) {
            return false;
        }
        pay(self, teleport, teleport.cost(), turn);
        if (!teleport.isASpell()) {
            logUse(self, teleport, teleport.cost());
        }
        boolean there = movement.teleport(self, dest, teleport.rangeFt());
        if (teleport.isASpell()) {
            ctx.log(new CombatEvent.SpellCast(self.id(), teleport.name(), teleport.spellLevel(), 0, 0, 0, 0));
        }
        return there;
    }

    private void use(Combatant self, SpecialMove move, SaveAction.Cost cost, TurnResources turn) {
        pay(self, move, cost, turn);
        logUse(self, move, cost);
    }

    private void pay(Combatant self, SpecialMove move, SaveAction.Cost cost, TurnResources turn) {
        if (cost == SaveAction.Cost.ACTION) {
            turn.spendAction();
        } else {
            turn.spendBonus();
        }
        uses.spend(self, move);
    }

    private void logUse(Combatant self, SpecialMove move, SaveAction.Cost cost) {
        ctx.log(CombatEvent.AbilityUse.harmless(self.id(), move.name(), cost.code()));
    }
}
