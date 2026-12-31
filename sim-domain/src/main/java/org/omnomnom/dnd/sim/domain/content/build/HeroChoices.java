package org.omnomnom.dnd.sim.domain.content.build;

import org.omnomnom.dnd.sim.domain.core.AbilityScores;

/**
 * What a person chose for a hero that changes what its class is built from: the ability scores of its sheet, the spells
 * it casts, its background and its feats.
 *
 * @param sheetScores the final scores of a sheet, taken as they are (no background, no increase of a level and no
 *     capstone is added to them); null for a hero whose scores follow the rules
 * @param spells the spells chosen for the hero's class; null for the standard ones
 * @param feats the background and feats named; {@link FeatChoices#NONE} for neither
 */
public record HeroChoices(AbilityScores sheetScores, SpellPicks spells, FeatChoices feats) {

    public HeroChoices {
        feats = feats == null ? FeatChoices.NONE : feats;
    }

    public HeroChoices(AbilityScores sheetScores, SpellPicks spells) {
        this(sheetScores, spells, FeatChoices.NONE);
    }

    /** The choices of a hero who casts the standard spells. */
    public HeroChoices(AbilityScores sheetScores) {
        this(sheetScores, null);
    }
}
