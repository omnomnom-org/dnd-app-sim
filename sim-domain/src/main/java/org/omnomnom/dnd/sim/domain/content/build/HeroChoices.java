package org.omnomnom.dnd.sim.domain.content.build;

import org.omnomnom.dnd.sim.domain.core.AbilityScores;

/**
 * What a person chose for a hero that changes what its class is built from: the ability scores of its sheet, the spells
 * it casts, its background, its feats and its magic items.
 *
 * @param sheetScores the final scores of a sheet, taken as they are (no background, no increase of a level and no
 *     capstone is added to them); null for a hero whose scores follow the rules
 * @param spells the spells chosen for the hero's class; null for the standard ones
 * @param feats the background and feats named; {@link FeatChoices#NONE} for neither
 * @param items the magic items named; {@link ItemChoices#NONE} for none
 */
public record HeroChoices(AbilityScores sheetScores, SpellPicks spells, FeatChoices feats, ItemChoices items) {

    public HeroChoices {
        feats = feats == null ? FeatChoices.NONE : feats;
        items = items == null ? ItemChoices.NONE : items;
    }

    /** The choices of a hero who has no magic item. */
    public HeroChoices(AbilityScores sheetScores, SpellPicks spells, FeatChoices feats) {
        this(sheetScores, spells, feats, ItemChoices.NONE);
    }

    public HeroChoices(AbilityScores sheetScores, SpellPicks spells) {
        this(sheetScores, spells, FeatChoices.NONE);
    }

    /** The choices of a hero who casts the standard spells. */
    public HeroChoices(AbilityScores sheetScores) {
        this(sheetScores, null);
    }
}
