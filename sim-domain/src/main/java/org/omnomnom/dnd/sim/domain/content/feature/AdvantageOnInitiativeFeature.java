package org.omnomnom.dnd.sim.domain.content.feature;

import org.omnomnom.dnd.sim.domain.combat.Feature;

/**
 * Advantage on Initiative. The seed, Feral Instinct (barbarian, level 7): "Your instincts are so honed that you have Advantage on
 * Initiative rolls." Remarkable Athlete (Champion, level 3): "you have Advantage on Initiative rolls and Strength (Athletics) checks."
 * What the latter does besides, a walk of half the Speed after a Critical Hit, is not played, and no fight asks for the check.
 *
 * @param id which of the two it is
 */
public record AdvantageOnInitiativeFeature(String id) implements Feature {

    @Override
    public boolean advantageOnInitiative() {
        return true;
    }
}
