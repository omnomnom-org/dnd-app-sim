package org.omnomnom.dnd.sim.domain.ai;

import java.util.List;
import java.util.function.Predicate;
import java.util.function.ToDoubleFunction;
import org.omnomnom.dnd.sim.domain.combat.AttackKind;
import org.omnomnom.dnd.sim.domain.combat.AttackProfile;
import org.omnomnom.dnd.sim.domain.combat.AttackRoutine;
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
 *   <li>Whoever fights from afar ({@link TacticalPolicy#fightsFromAfar}) and gets clearly more by it than by coming to blows
 *       ({@link #WORTH_THE_GROUND}): a caster, an archer. Nobody gives ground for a few points: a knight that shoots a little better than it
 *       strikes shoots while nobody is near, and stands its ground.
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
 * One that is Frightened goes nowhere nearer to what it fears, for it would not get there.
 *
 * <p>What it does not weigh: whom the opponents would turn on instead, how far it will have to walk back, what lies between it and
 * them, that an opponent may Dash, and a friend it leaves, whose aura it stood in or whose heal would have reached it.
 */
final class SteppingAway {

    /**
     * What there is to fear of one opponent.
     *
     * @param withinFt how near the creature must be for that one to walk up and strike it
     * @param expected what a turn of it is then expected to do to the creature
     */
    private record Danger(Cell from, int withinFt, double expected) {}

    /**
     * How much more a creature must get by fighting from afar than by coming to blows, to give ground for it: a quarter. It parts those
     * that live by their bow or their spells from those that carry a crossbow as well.
     */
    private static final double WORTH_THE_GROUND = 1.25;

    private SteppingAway() {}

    /** The creature's turn is over but for the movement it has left. */
    static void afterTheAction(TurnApi api, MovementTactics moves) {
        Combatant self = api.self();
        TurnResources left = api.resources();
        if (left.action() || left.movementFt() < api.grid().cellFt() || !Conditions.canAct(self) || Conditions.effectiveSpeedFt(self) == 0) {
            return;
        }
        boolean slipsAway = left.bonus() && self.features().stream().anyMatch(Feature::disengagesForABonusAction);
        if (!(slipsAway && left.hasStruck()) && !givesGround(self)) {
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

    private static boolean givesGround(Combatant self) {
        if (!TacticalPolicy.fightsFromAfar(self)) {
            return false;
        }
        double afar = Math.max(TacticalPolicy.bestCastFromAfar(self), attacks(self, SteppingAway::carriesFar));
        return afar >= WORTH_THE_GROUND * attacks(self, weapon -> weapon.kind() == AttackKind.MELEE);
    }

    private static boolean carriesFar(AttackProfile weapon) {
        return weapon.kind() == AttackKind.RANGED && TacticalPolicy.weaponRangeFt(weapon) >= TacticalPolicy.AFAR_FT;
    }

    /**
     * What a turn of the creature's attacks deals with {@code some} of its weapons alone, on the scale of {@link TacticalPolicy#threatOf}. The
     * surest of its attacks hits at the assumed chance and the others less often, by as much as their bonus is lower: an archer shoots
     * surer than it strikes, and a knight strikes surer than it shoots.
     */
    private static double attacks(Combatant self, Predicate<AttackProfile> some) {
        int surest = self.activeAttacks().stream().mapToInt(AttackProfile::attackBonus).max().orElse(0);
        ToDoubleFunction<List<AttackProfile>> best = weapons -> weapons.stream().filter(some)
                .mapToDouble(weapon -> weapon.averageDamage() * (1 - (surest - weapon.attackBonus()) / (20 * TacticalPolicy.ASSUMED_HIT)))
                .max().orElse(0);
        List<AttackRoutine> routines = self.statBlock().routines();
        if (routines.isEmpty()) {
            return best.applyAsDouble(self.activeAttacks()) * (1 + self.extraAttacks());
        }
        return routines.stream().mapToDouble(routine -> routine.slots().stream().mapToDouble(slot -> best.applyAsDouble(slot.options())).sum())
                .max().orElse(0);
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

    /** Whether no opponent could walk up to a creature on this cell with a plain move and come to blows with it. */
    static boolean nobodyComesToBlowsAt(Cell cell, TurnApi api) {
        return api.enemies().stream().noneMatch(enemy ->
                api.grid().distanceFt(cell, enemy.position()) <= MovementTactics.strikesWithinFt(enemy) && comesToBlows(enemy));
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
