package org.omnomnom.dnd.sim.domain.combat;

import java.util.ArrayList;
import java.util.List;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.grid.Grid;

/** Per-turn resource budget. Mutated by the encounter as the policy acts. */
public final class TurnResources {

    boolean action = true;
    boolean bonus = true;
    int movementFt;
    /** Remaining attacks in the current Attack action (set when the action is spent). */
    int attacksRemaining;
    /** Extra single-attack actions from a buff (Haste), each good for one weapon attack. */
    int extraAttackActions;
    /**
     * Strikes a feature gives beside the action (Martial Arts), each good for one attack hand to hand. All of them together are
     * the Bonus Action: the first takes it, and there are none once it has gone to something else.
     */
    int bonusStrikes;
    /** One attack of this turn's Attack action has gone to something else ({@link TurnApi#breathe}). */
    boolean breathed;
    /** The action was spent on something, and not merely lost to the Bonus Action. */
    private boolean actionTaken;
    /** An Action Surge was used this turn: the action there is, if any, is the one it gave. */
    private boolean surged;
    /** A spell slot was expended this turn. */
    boolean slotSpent;
    /** A spell of level 1 or higher was cast this turn, with or without a slot. */
    boolean levelledSpellCast;
    /** A spell was Quickened this turn. */
    boolean quickened;
    /** The creature has had a Speed of 0 since the turn began, and so no movement to spend. */
    private boolean stuck;
    /** The creature it had marked was down already when the turn began ({@link Marks}). */
    boolean markWasLoose;
    /** A walk of this turn took a step, however short the walk was cut. */
    private boolean moved;
    /**
     * The cells of what the creature has walked since the last attack roll or spell of the turn, the one it started from
     * first: walks that go on where the one before ended are one. Empty when it has not walked since.
     */
    private final List<Cell> walked = new ArrayList<>();
    /** An attack of this turn has damaged a creature that was Bloodied before it. */
    private boolean hurtTheBloodied;
    /** The creature has taken the Disengage action this turn. */
    private boolean disengaged;
    /** The creature has run from what frightened it, and does not walk back on the same turn. */
    private boolean hasGoneAsFarAsItGoes;
    /** The creature has one of its action and its Bonus Action this turn, not both. */
    private final boolean actionOrBonus;

    TurnResources(int movementFt, int extraAttackActions) {
        this(movementFt, extraAttackActions, false);
    }

    /** @param actionOrBonus the first of the action and the Bonus Action to be spent takes the other with it */
    TurnResources(int movementFt, int extraAttackActions, boolean actionOrBonus) {
        this.movementFt = movementFt;
        this.stuck = movementFt == 0;
        this.extraAttackActions = extraAttackActions;
        this.actionOrBonus = actionOrBonus;
    }

    void spendAction() {
        action = false;
        actionTaken = true;
        bonus &= !actionOrBonus;
    }

    /**
     * Give back the action that has been taken, once on a turn, when all its attacks are made. A breath takes the place of an
     * attack of the Attack action, so the further action allows one again. Returns false, with nothing changed, otherwise.
     */
    boolean surge() {
        if (!actionTaken || action || attacksRemaining > 0 || surged) {
            return false;
        }
        action = true;
        surged = true;
        breathed = false;
        return true;
    }

    /** Whether the action is there for the Magic action: the one an Action Surge gives is not. */
    boolean allowsMagicAction() {
        return action && !surged;
    }

    void spendBonus() {
        bonus = false;
        bonusStrikes = 0;
        if (actionOrBonus) {
            action = false;
            extraAttackActions = 0; // what a Haste gives is an action too
        }
    }

    /** The creature has taken the Disengage action: its walks provoke nobody for the rest of the turn. */
    void disengages() {
        disengaged = true;
    }

    void spendMovement(int ft) {
        movementFt -= ft;
    }

    /** The creature has gone as far as it goes on this turn: a Dash for a Bonus Action would take it nowhere either. */
    void goesNoFarther() {
        movementFt = 0;
        hasGoneAsFarAsItGoes = true;
    }

    boolean mayGoFarther() {
        return !hasGoneAsFarAsItGoes;
    }

    /** The creature has gone from one cell to the next on a walk. Standing up is no step: it leaves the creature where it is. */
    void step(Cell from, Cell to, int costFt) {
        spendMovement(costFt);
        moved = true;
        if (walked.isEmpty() || !walked.getLast().equals(from)) {
            walked.clear();
            walked.add(from);
        }
        walked.add(to);
    }

    /** An attack is rolled, or a spell cast: what was walked before it is not "immediately before" the hit of a later one. */
    void strikes() {
        walked.clear();
    }

    /**
     * How far the creature, which is on {@code self}, has come straight toward {@code target} by the end of what it has walked:
     * the steps, counted back from the last, each of which brought it nearer. 0 when something has moved it since.
     */
    int chargedFt(Cell self, Cell target, Grid grid) {
        if (walked.isEmpty() || !walked.getLast().equals(self)) {
            return 0;
        }
        int first = walked.size() - 1;
        while (first > 0 && grid.distanceFt(walked.get(first), target) < grid.distanceFt(walked.get(first - 1), target)) {
            first--;
        }
        return (walked.size() - 1 - first) * grid.cellFt();
    }

    /**
     * The creature's Speed is this now. One that was 0 when the turn began gives the creature its movement when it no
     * longer is. (One that becomes 0 during the turn takes no movement away, it keeps the creature from spending it: what
     * is left is there again when that ends.)
     */
    void speedIs(int speedFt) {
        if (stuck && speedFt > 0) {
            stuck = false;
            movementFt += speedFt;
        }
    }

    /** The creature has a form of another Speed from now on: what it has moved this turn counts against the new one. */
    void speedChanges(int fromFt, int toFt) {
        movementFt = Math.max(0, movementFt + toFt - fromFt);
    }

    /** Whether the creature has taken the Disengage action this turn, with its action or for a Bonus Action. */
    public boolean hasDisengaged() {
        return disengaged;
    }

    /** An attack of the creature's has just damaged one that was Bloodied already. */
    void hasHurtTheBloodied() {
        hurtTheBloodied = true;
    }

    /** Whether an attack of this turn has damaged a creature that was Bloodied before it: what lets a gnoll go on a Rampage. */
    public boolean hurtTheBloodied() {
        return hurtTheBloodied;
    }

    public boolean action() {
        return action;
    }

    public boolean bonus() {
        return bonus;
    }

    /** Whether the creature has one of its action and its Bonus Action this turn, not both: to spend one is to lose the other. */
    public boolean actionOrBonus() {
        return actionOrBonus;
    }

    public int movementFt() {
        return movementFt;
    }

    /** Whether the creature has moved this turn: a walk took it at least one step. */
    public boolean moved() {
        return moved;
    }

    public int attacksRemaining() {
        return attacksRemaining;
    }

    public int extraAttackActions() {
        return extraAttackActions;
    }

    /**
     * Whether the turn has an attack left that can be made with this weapon: the Attack action or what is left of it, an
     * extra action that is good for one attack, or, hand to hand, a strike that Martial Arts gives ("You can make an Unarmed
     * Strike as a Bonus Action"): nobody throws a dagger with that.
     */
    public boolean pays(AttackProfile weapon) {
        return action || attacksRemaining > 0 || extraAttackActions > 0 || bonusStrikes > 0 && weapon.kind() == AttackKind.MELEE;
    }

    /**
     * Whether the turn has an attack left beside the one now being resolved, which is not paid for yet: of the Attack action with
     * its Extra Attacks, of a buff, a strike that a feature gives, or of the further action that an Action Surge has still to give.
     *
     * @param self the creature whose turn it is
     */
    public boolean hasAnotherAttack(Combatant self) {
        int ofOneAction = 1 + self.extraAttacks();
        int ofTheAction = action ? ofOneAction : attacksRemaining;
        boolean surgeToCome = !surged && self.resourceCount(ResourceIds.ACTION_SURGE) > 0;
        int ofASurge = surgeToCome ? ofOneAction : 0;
        return ofTheAction + extraAttackActions + bonusStrikes + ofASurge > 1;
    }

    /** One of the strikes that a feature of {@code self} gave is made, and the feature is told so: it may take back the others. */
    void payBonusStrike(Combatant self) {
        int left = bonusStrikes - 1;
        spendBonus();
        bonusStrikes = left;
        for (Feature f : self.features()) {
            bonusStrikes -= f.onBonusStrike(self);
        }
    }

    /**
     * Take the Bonus Action for a spell of level 1 or higher that is cast on a hit (Divine Smite), by the same rules
     * of the turn as any other cast: the Bonus Action must be left, a second spell slot cannot be expended, and no
     * levelled spell follows a Quickened one. Returns false, with nothing changed, if the turn does not allow it. It is
     * for a feature that casts on a hit, which only has the turn; a policy casts through {@link TurnApi#castSpell}.
     *
     * <p>A creature with one of its action and its Bonus Action has no such spell: the hit is one of an action that has begun, though
     * the turn counts it as spent only when the attack is resolved.
     *
     * @param expendsSlot the cast expends a spell slot; false for one that a feature makes free
     */
    public boolean castLevelledSpellAsBonusAction(boolean expendsSlot) {
        if (!bonus || actionOrBonus || quickened || expendsSlot && slotSpent) {
            return false;
        }
        spendBonus();
        levelledSpellCast = true;
        slotSpent |= expendsSlot;
        return true;
    }

    /**
     * Whether the creature casts a spell with a slot as a Reaction on this turn of its own (Shield, against an opportunity attack).
     * The rules of the turn let it when no slot is spent yet and nothing Quickened. A caster that still has its action keeps the
     * turn's one slot for the spell it means to cast; that is a choice of this simulator.
     */
    boolean sparesASlot() {
        return !action && !slotSpent && !quickened;
    }

    /** Such a spell is cast. */
    void castLevelledSpellAsReaction() {
        slotSpent = true;
        levelledSpellCast = true;
    }

    /** Whether a spell slot was expended this turn: no second one can be. */
    public boolean slotSpent() {
        return slotSpent;
    }

    /** Whether a spell of level 1 or higher was cast this turn, with or without a slot. */
    public boolean levelledSpellCast() {
        return levelledSpellCast;
    }

    /** Whether a spell was Quickened this turn. */
    public boolean quickened() {
        return quickened;
    }
}
