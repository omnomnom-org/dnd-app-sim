package org.omnomnom.dnd.sim.domain.content.feature;

import java.util.Optional;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.Feature;
import org.omnomnom.dnd.sim.domain.combat.ResourceIds;
import org.omnomnom.dnd.sim.domain.combat.SaveReroll;

/**
 * Disciplined Survivor (monk, level 14). The seed: "Your physical and mental discipline grant you proficiency in all saving throws.
 * Additionally, whenever you make a saving throw and fail, you can expend 1 Focus Point to reroll it, and you must use the new roll."
 * The proficiency in the saves of the six abilities is the build's; a death save belongs to none of them and is one of "all". The monk spends its last point on it as well: a turn
 * without a Flurry of Blows is worth less than one lost to a condition.
 */
public record DisciplinedSurvivorFeature() implements Feature {

    private static final Optional<SaveReroll> AGAIN = Optional.of(new SaveReroll("Disciplined Survivor", 0));

    @Override
    public String id() {
        return "disciplined-survivor";
    }

    @Override
    public int deathSaveBonus(Combatant self) {
        return self.proficiencyBonus();
    }

    @Override
    public int rerollsLeft(Combatant self) {
        return self.resourceCount(ResourceIds.FOCUS);
    }

    @Override
    public Optional<SaveReroll> rerollFailedSave(Combatant self) {
        return self.spendResource(ResourceIds.FOCUS, 1) ? AGAIN : Optional.empty();
    }
}
