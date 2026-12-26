package org.omnomnom.dnd.sim.domain.ai;

import java.util.List;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.Conditions;
import org.omnomnom.dnd.sim.domain.combat.Feature;
import org.omnomnom.dnd.sim.domain.combat.TurnApi;
import org.omnomnom.dnd.sim.domain.combat.TurnResources;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.grid.Grid;

/**
 * The last walk of a turn: once its action is spent, a creature that has no business hand to hand walks out of the way with the
 * movement it has left. One rule for heroes and monsters.
 *
 * <p><b>Who steps away.</b>
 * <ul>
 *   <li>Whoever fights from afar ({@link TacticalPolicy#fightsFromAfar}): a caster, an archer.
 *   <li>Whoever hits and runs: it can Disengage for a Bonus Action that it still has, and has made an attack hand to hand this
 *       turn. A tiger does, and a rogue that did not aim.
 * </ul>
 * Not one that holds somebody, since that would let the prisoner go, and not one whose action is still there: it found nothing to
 * do with it from here, and would only undo the walk it has just made. A creature that has not used its Bonus Action for anything
 * better Disengages with it, if it can, when that gets it somewhere safer than it gets without; anybody else keeps out of whatever
 * would provoke a strike ({@link MovementTactics#goWhereItIsSafest}).
 *
 * <p><b>What it takes for danger.</b> The turns of the opponents that could walk up to a cell and strike there with a plain move, as
 * the crow flies: what each is expected to do to the creature with one ({@link TacticalPolicy#expectedTurnAt}), summed. One that
 * cannot act is no danger, and one that fights from afar itself is none that a few steps would change: the archer shoots after it.
 * So a creature nobody can get at stays where it is, and asks the planner nothing; and one that is cornered stays too.
 *
 * One that is Frightened goes nowhere nearer to what it fears, for it would not get there.
 *
 * <p>What it does not weigh: whom the opponents would turn on instead, how far it will have to walk back, what lies between it and
 * them, and that an opponent may Dash.
 */
final class SteppingAway {

    /**
     * What there is to fear of one opponent.
     *
     * @param withinFt how near the creature must be for that one to walk up and strike it
     * @param expected what a turn of it is then expected to do to the creature
     */
    private record Danger(Cell from, int withinFt, double expected) {}

    private SteppingAway() {}

    /** The creature's turn is over but for the movement it has left. */
    static void afterTheAction(TurnApi api, MovementTactics moves) {
        Combatant self = api.self();
        TurnResources left = api.resources();
        if (left.action() || left.movementFt() < api.grid().cellFt() || !Conditions.canAct(self) || Conditions.effectiveSpeedFt(self) == 0) {
            return;
        }
        boolean slipsAway = left.bonus() && self.features().stream().anyMatch(Feature::disengagesForABonusAction);
        if (!(slipsAway && left.hasStruck()) && !TacticalPolicy.fightsFromAfar(self)) {
            return;
        }
        List<Combatant> enemies = api.enemies();
        if (enemies.stream().anyMatch(enemy -> enemy.isHeldBy(self)) || enemies.stream().noneMatch(enemy -> canBeShakenOff(api, enemy))) {
            return;
        }
        List<Danger> dangers = enemies.stream().filter(SteppingAway::comesToBlows)
                .map(enemy -> new Danger(
                        enemy.position(), MovementTactics.strikesWithinFt(enemy), TacticalPolicy.expectedTurnAt(self, enemy)))
                .toList();
        moves.goWhereItIsSafest(
                cell -> api.isNearerToItsFear(cell) ? Double.POSITIVE_INFINITY : dangerAt(cell, dangers, api.grid()), slipsAway);
    }

    /**
     * Whether the opponent could walk up and strike the creature where it stands, and no longer once the creature has walked straight away
     * from it. It is asked before anything is weighed: the distance answers it for most.
     */
    private static boolean canBeShakenOff(TurnApi api, Combatant enemy) {
        int distanceFt = api.grid().distanceFt(api.self().position(), enemy.position());
        int withinFt = MovementTactics.strikesWithinFt(enemy);
        return distanceFt <= withinFt && distanceFt + api.resources().movementFt() > withinFt && comesToBlows(enemy);
    }

    /** One that cannot act is no danger, and one that fights from afar is none that a few steps would change. */
    private static boolean comesToBlows(Combatant enemy) {
        return Conditions.canAct(enemy) && !TacticalPolicy.fightsFromAfar(enemy);
    }

    /** What the opponents that could strike the creature on this cell are expected to do to it, all in all. */
    private static double dangerAt(Cell cell, List<Danger> dangers, Grid grid) {
        double sum = 0;
        for (Danger danger : dangers) {
            if (grid.distanceFt(cell, danger.from()) <= danger.withinFt()) {
                sum += danger.expected();
            }
        }
        return sum;
    }
}
