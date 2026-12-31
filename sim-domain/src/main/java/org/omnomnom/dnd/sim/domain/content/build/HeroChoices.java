package org.omnomnom.dnd.sim.domain.content.build;

import org.omnomnom.dnd.sim.domain.core.AbilityScores;

/**
 * What a person chose for a hero that changes what its class is built from: the ability scores of its sheet and the
 * spells it casts.
 *
 * @param sheetScores the final scores of a sheet, taken as they are (no background, no increase of a level and no
 *     capstone is added to them); null for a hero whose scores follow the rules
 * @param spells the spells chosen for the hero's class; null for the standard ones
 */
public record HeroChoices(AbilityScores sheetScores, SpellPicks spells) {

    /** The choices of a hero who casts the standard spells. */
    public HeroChoices(AbilityScores sheetScores) {
        this(sheetScores, null);
    }
}
