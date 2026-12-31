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

    TurnResources(int movementFt, int extraAttackActions) {
        this.movementFt = movementFt;
        this.extraAttackActions = extraAttackActions;
    }

    public boolean action() {
        return action;
    }

    public boolean bonus() {
        return bonus;
    }

    public int movementFt() {
        return movementFt;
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
        bonus = false;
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
