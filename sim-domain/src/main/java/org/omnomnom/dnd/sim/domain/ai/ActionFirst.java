package org.omnomnom.dnd.sim.domain.ai;

import java.util.List;
import java.util.Map;
import java.util.OptionalInt;
import org.omnomnom.dnd.sim.domain.combat.AttackProfile;
import org.omnomnom.dnd.sim.domain.combat.Caught;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.MoveOutcome;
import org.omnomnom.dnd.sim.domain.combat.SaveAction;
import org.omnomnom.dnd.sim.domain.combat.SavingThrow;
import org.omnomnom.dnd.sim.domain.combat.SelfSpell;
import org.omnomnom.dnd.sim.domain.combat.SpecialMove;
import org.omnomnom.dnd.sim.domain.combat.Threat;
import org.omnomnom.dnd.sim.domain.combat.TurnApi;
import org.omnomnom.dnd.sim.domain.combat.TurnResources;
import org.omnomnom.dnd.sim.domain.combat.spell.Spell;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellKind;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.grid.Grid;
import org.omnomnom.dnd.sim.domain.grid.Passage;
import org.omnomnom.dnd.sim.domain.grid.Route;

/**
 * The turn of a creature that "can take either an action or a Bonus Action on its turn, not both" (the dretch's Fetid
 * Cloud), as the policy's steps up to the action see it: while the action is there, every Bonus Action is refused, as
 * the engine refuses one that is not legal. The action is worth more, and the first of the two to be spent takes the
 * other with it. One thing is worth the action: a heal for an ally at 0 Hit Points.
 *
 * <p>Every step before the action goes through here, so a step that spends a Bonus Action keeps the rule without knowing
 * of it, and a new way to spend one has to be written here to compile. The steps after the action are given the
 * {@link #turn} itself: an action still there by then has no use.
 *
 * @param turn the turn as the engine gives it
 */
record ActionFirst(TurnApi turn) implements TurnApi {

    /** The turn as the steps up to the action are to see it: the turn itself for a creature without that limit. */
    static TurnApi of(TurnApi turn) {
        return turn.resources().actionOrBonus() ? new ActionFirst(turn) : turn;
    }

    private boolean keepsItsAction() {
        return turn.resources().action();
    }

    // ---- what may cost a Bonus Action ----------------------------------------------------------

    /** Hunter's Mark and Hex are among the spells this refuses. */
    @Override
    public OptionalInt castSpell(Spell spell, Combatant target, Integer slotLevel, boolean quickened, List<Combatant> thenAt) {
        boolean raisesTheFallen = spell.kind() instanceof SpellKind.Heal && target.isDying();
        return isABonusAction(spell, quickened) && keepsItsAction() && !raisesTheFallen
                ? OptionalInt.empty()
                : turn.castSpell(spell, target, slotLevel, quickened, thenAt);
    }

    @Override
    public OptionalInt castSpellAt(Spell spell, Cell point, Integer slotLevel, boolean quickened) {
        return isABonusAction(spell, quickened) && keepsItsAction() ? OptionalInt.empty() : turn.castSpellAt(spell, point, slotLevel, quickened);
    }

    private static boolean isABonusAction(Spell spell, boolean quickened) {
        return quickened || spell.action() == Spell.CastingTime.BONUS;
    }

    @Override
    public OptionalInt layOnHands(Combatant target) {
        return keepsItsAction() && !target.isDying() ? OptionalInt.empty() : turn.layOnHands(target);
    }

    @Override
    public OptionalInt secondWind() {
        return keepsItsAction() ? OptionalInt.empty() : turn.secondWind();
    }

    @Override
    public boolean startLastingFeature() {
        return !keepsItsAction() && turn.startLastingFeature();
    }

    @Override
    public boolean takeForm() {
        return !keepsItsAction() && turn.takeForm();
    }

    @Override
    public boolean leaveForm() {
        return !keepsItsAction() && turn.leaveForm();
    }

    @Override
    public boolean moveMark(Combatant target) {
        return !keepsItsAction() && turn.moveMark(target);
    }

    @Override
    public boolean hasSomewhereToRun(Combatant runner) {
        return turn.hasSomewhereToRun(runner);
    }

    @Override
    public boolean steadyAim() {
        return !keepsItsAction() && turn.steadyAim();
    }

    @Override
    public boolean dashForBonusAction() {
        return !keepsItsAction() && turn.dashForBonusAction();
    }

    @Override
    public boolean disengageForBonusAction() {
        return !keepsItsAction() && turn.disengageForBonusAction();
    }

    @Override
    public OptionalInt useSaveAction(SaveAction action, List<Cell> aims) {
        return action.cost() == SaveAction.Cost.BONUS_ACTION && keepsItsAction() ? OptionalInt.empty() : turn.useSaveAction(action, aims);
    }

    @Override
    public boolean charge(SpecialMove.Charge charge) {
        return !keepsItsAction() && turn.charge(charge);
    }

    @Override
    public boolean rampage(SpecialMove.Rampage rampage, Combatant target, Route walk) {
        return !keepsItsAction() && turn.rampage(rampage, target, walk);
    }

    @Override
    public boolean teleport(SpecialMove.Teleport teleport, Cell cell) {
        boolean asABonusAction = teleport.cost() == SaveAction.Cost.BONUS_ACTION;
        return !(asABonusAction && keepsItsAction()) && turn.teleport(teleport, cell);
    }

    // ---- the rest is the turn's ----------------------------------------------------------------

    @Override
    public boolean actionSurge() {
        return turn.actionSurge();
    }

    @Override
    public OptionalInt useInRoutine(SaveAction action, List<Cell> aims) {
        return turn.useInRoutine(action, aims);
    }

    @Override
    public List<SaveAction> breaths() {
        return turn.breaths();
    }

    @Override
    public OptionalInt breathe(SaveAction action, List<Cell> aims) {
        return turn.breathe(action, aims);
    }

    @Override
    public Combatant self() {
        return turn.self();
    }

    @Override
    public TurnResources resources() {
        return turn.resources();
    }

    @Override
    public List<Combatant> enemies() {
        return turn.enemies();
    }

    @Override
    public List<Combatant> allies() {
        return turn.allies();
    }

    @Override
    public List<Combatant> allAllies() {
        return turn.allAllies();
    }

    @Override
    public boolean isBeset() {
        return turn.isBeset();
    }

    @Override
    public Grid grid() {
        return turn.grid();
    }

    @Override
    public Passage passage() {
        return turn.passage();
    }

    @Override
    public Map<Cell, Double> hurtfulGround() {
        return turn.hurtfulGround();
    }

    @Override
    public List<Threat> threats() {
        return turn.threats();
    }

    @Override
    public MoveOutcome move(Route route) {
        return turn.move(route);
    }

    @Override
    public boolean standUp() {
        return turn.standUp();
    }

    @Override
    public boolean escape() {
        return turn.escape();
    }

    @Override
    public boolean wake(Combatant ally) {
        return turn.wake(ally);
    }

    @Override
    public boolean actsBefore(Combatant first, Combatant second) {
        return turn.actsBefore(first, second);
    }

    @Override
    public boolean dash() {
        return turn.dash();
    }

    @Override
    public boolean disengage() {
        return turn.disengage();
    }

    @Override
    public OptionalInt attack(Combatant target, AttackProfile profile, List<Combatant> thenAt) {
        return turn.attack(target, profile, thenAt);
    }

    @Override
    public List<SpecialMove> availableMoves() {
        return turn.availableMoves();
    }

    @Override
    public boolean castOnItself(SelfSpell spell) {
        return turn.castOnItself(spell);
    }

    @Override
    public List<SaveAction> availableSaveActions() {
        return turn.availableSaveActions();
    }

    @Override
    public boolean isReady(Combatant creature, SaveAction action) {
        return turn.isReady(creature, action);
    }

    @Override
    public Caught caught(SaveAction action, List<Cell> aims) {
        return turn.caught(action, aims);
    }

    @Override
    public Caught caught(Spell spell, Cell aim) {
        return turn.caught(spell, aim);
    }

    @Override
    public double chanceToFail(Combatant victim, SavingThrow save) {
        return turn.chanceToFail(victim, save);
    }

    @Override
    public Caught openTo(SaveAction action) {
        return turn.openTo(action);
    }

    @Override
    public Caught openTo(Spell spell) {
        return turn.openTo(spell);
    }
}
