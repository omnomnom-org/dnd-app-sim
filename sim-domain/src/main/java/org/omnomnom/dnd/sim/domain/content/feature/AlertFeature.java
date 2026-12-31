package org.omnomnom.dnd.sim.domain.content.feature;

import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.Feature;

/**
 * The feat Alert. The seed: "When you roll Initiative, you can add your Proficiency Bonus to the roll." and "Immediately after
 * you roll Initiative, you can swap your Initiative with the Initiative of one willing ally in the same combat. You can't make
 * this swap if you or the ally has the Incapacitated condition." Whom the owner swaps with is a fixed rule of the engine.
 *
 * @param swaps whether the owner trades places when that helps
 */
public record AlertFeature(boolean swaps) implements Feature {

    @Override
    public String id() {
        return "alert";
    }

    @Override
    public int initiativeBonus(Combatant self) {
        return self.proficiencyBonus();
    }

    @Override
    public boolean swapsInitiative() {
        return swaps;
    }
}
