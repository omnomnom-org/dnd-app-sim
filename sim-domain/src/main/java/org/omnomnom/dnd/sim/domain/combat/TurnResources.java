package org.omnomnom.dnd.sim.domain.combat;

/** Per-turn resource budget. Mutated by the encounter as the policy acts. */
public final class TurnResources {

    boolean action = true;
    boolean bonus = true;
    int movementFt;
    /** Remaining attacks in the current Attack action (set when the action is spent). */
    int attacksRemaining;
    /** Extra single-attack actions from a buff (Haste) or feature, each good for one weapon attack. */
    int extraAttackActions;
    /** A spell slot was expended this turn. */
    boolean slotSpent;
    /** A spell of level 1 or higher was cast this turn, with or without a slot. */
    boolean levelledSpellCast;
    /** A spell was Quickened this turn. */
    boolean quickened;
    /** The creature it had marked was down already when the turn began ({@link Marks}). */
    boolean markWasLoose;
    /** A walk of this turn took a step, however short the walk was cut. */
    private boolean moved;
    /** What of the movement was spent this turn, in whatever way. */
    private int spentFt;
    /** The creature has one of its action and its Bonus Action this turn, not both. */
    private final boolean actionOrBonus;

    TurnResources(int movementFt, int extraAttackActions) {
        this(movementFt, extraAttackActions, false);
    }

    /** @param actionOrBonus the first of the action and the Bonus Action to be spent takes the other with it */
    TurnResources(int movementFt, int extraAttackActions, boolean actionOrBonus) {
        this.movementFt = movementFt;
        this.extraAttackActions = extraAttackActions;
        this.actionOrBonus = actionOrBonus;
    }

    void spendAction() {
        action = false;
        bonus &= !actionOrBonus;
    }

    void spendBonus() {
        bonus = false;
        action &= !actionOrBonus;
    }

    void spendMovement(int ft) {
        movementFt -= ft;
        spentFt += ft;
    }

    /** The creature has gone from one cell to the next on a walk. Standing up is no step: it leaves the creature where it is. */
    void step(int costFt) {
        spendMovement(costFt);
        moved = true;
    }

    /** The creature's Speed has changed for the rest of the turn: it has that much movement, less what it has spent. */
    void workOutMovementAfresh(int speedFt) {
        movementFt = Math.max(0, speedFt - spentFt);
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
     * Take the Bonus Action for a spell of level 1 or higher that is cast on a hit (Divine Smite), by the same rules
     * of the turn as any other cast: the Bonus Action must be left, a second spell slot cannot be expended, and no
     * levelled spell follows a Quickened one. Returns false, with nothing changed, if the turn does not allow it. It is
     * for a feature that casts on a hit, which only has the turn; a policy casts through {@link TurnApi#castSpell}.
     *
     * @param expendsSlot the cast expends a spell slot; false for one that a feature makes free
     */
    public boolean castLevelledSpellAsBonusAction(boolean expendsSlot) {
        if (!bonus || quickened || expendsSlot && slotSpent) {
            return false;
        }
        spendBonus();
        levelledSpellCast = true;
        slotSpent |= expendsSlot;
        return true;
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
