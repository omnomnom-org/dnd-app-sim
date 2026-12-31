package org.omnomnom.dnd.sim.domain.content.feature;

import java.util.Optional;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.Feature;
import org.omnomnom.dnd.sim.domain.combat.ResourceIds;

/**
 * Adrenaline Rush (orc). The SRD 5.2.1: "You can take the Dash action as a Bonus Action. When you do so, you gain a number of
 * Temporary Hit Points equal to your Proficiency Bonus. You can use this trait a number of times equal to your Proficiency
 * Bonus, and you regain all expended uses when you finish a Short or Long Rest." Every Dash of the orc for a Bonus Action is
 * one of these while it has a use left, one that another feature gives included. Not in the form of a Beast.
 *
 * @param temporaryHp how many Temporary Hit Points a use gives
 */
public record AdrenalineRushFeature(int temporaryHp) implements Feature {

    /** What the log calls it. */
    public static final String NAME = "Adrenaline Rush";

    @Override
    public String id() {
        return ResourceIds.ADRENALINE_RUSH;
    }

    @Override
    public boolean dashesForABonusAction(Combatant self) {
        return hasAUse(self);
    }

    @Override
    public boolean gainsByADash(Combatant self) {
        return hasAUse(self);
    }

    @Override
    public Optional<String> onDashForABonusAction(Combatant self) {
        if (self.activeForm() != null || !self.spendResource(ResourceIds.ADRENALINE_RUSH, 1)) {
            return Optional.empty();
        }
        self.grantTempHp(temporaryHp);
        return Optional.of(NAME);
    }

    private static boolean hasAUse(Combatant self) {
        return self.activeForm() == null && self.resourceCount(ResourceIds.ADRENALINE_RUSH) > 0;
    }
}
