package org.omnomnom.dnd.sim.domain.content.feature;

import org.omnomnom.dnd.sim.domain.combat.Feature;

/**
 * Actions that a creature can take as a Bonus Action to get about: always Disengage, and for most of them Dash. The seed has it
 * under these names:
 *
 * <ul>
 *   <li>Cunning Action (Rogue): "you can take one of the following actions as a Bonus Action: Dash, Disengage, or Hide";
 *   <li>Monk's Focus: "You can take the Disengage action as a Bonus Action" (Patient Defense) and "You can take the Dash action as
 *       a Bonus Action" (Step of the Wind), both without a Focus Point; what they do for one is not played;
 *   <li>Cunning Action, Deathless Agility and Nimble Escape of monsters: "takes the Dash, Disengage, or Hide action", "takes the
 *       Dash or Disengage action", "takes the Disengage or Hide action".
 * </ul>
 *
 * <p>Nobody hides in this simulator. The engine plays the two actions ({@code TurnApi.dashForBonusAction} and
 * {@code disengageForBonusAction}); when to take them is the policy's.
 *
 * @param dashes whether Dash is one of them
 */
public record CunningActionFeature(boolean dashes) implements Feature {

    @Override
    public String id() {
        return "cunning-action";
    }

    @Override
    public boolean disengagesForABonusAction() {
        return true;
    }

    @Override
    public boolean dashesForABonusAction() {
        return dashes;
    }
}
