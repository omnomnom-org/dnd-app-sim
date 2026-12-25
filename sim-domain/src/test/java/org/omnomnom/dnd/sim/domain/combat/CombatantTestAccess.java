package org.omnomnom.dnd.sim.domain.combat;

/** Test-only access to package-private combatant state (for example a starting wound). */
public final class CombatantTestAccess {

    private CombatantTestAccess() {}

    public static void setHp(Combatant c, int hp) {
        c.setHp(hp);
    }

    /** A turn with its action, its Bonus Action and a move of 30 ft, as a creature has at the start of its own. */
    public static TurnResources freshTurn() {
        return new TurnResources(30, 0);
    }

    /** A spell slot was expended on this turn, as after a spell cast with the action. */
    public static void spendSlotOn(TurnResources turn) {
        turn.slotSpent = true;
        turn.levelledSpellCast = true;
    }

    /** The turn's Bonus Action is gone, as after Lay on Hands. */
    public static void spendBonusAction(TurnResources turn) {
        turn.bonus = false;
    }
}
