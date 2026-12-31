package org.omnomnom.dnd.sim.domain.content.build;

import org.omnomnom.dnd.sim.domain.core.AbilityScores;

/**
 * What a person chose for a hero that changes what its class is built from: the ability scores of its sheet or those it
 * was created with, the spells it casts, its background and its feats.
 *
 * @param sheetScores the final scores of a sheet, taken as they are (no background, no increase of a level and no
 *     capstone is added to them); null for a hero whose scores follow the rules
 * @param spells the spells chosen for the hero's class; null for the standard ones
 * @param feats the background and feats named; {@link FeatChoices#NONE} for neither
 * @param baseScores the scores the hero was created with (rolled, or bought with points), before its background and the
 *     increases of its levels; null for the array of its build. Equal ones are served by the class's ability and then
 *     Constitution ({@link AbilityProgression#walk})
 */
public record HeroChoices(AbilityScores sheetScores, SpellPicks spells, FeatChoices feats, AbilityScores baseScores) {

    public HeroChoices {
        feats = feats == null ? FeatChoices.NONE : feats;
    }

    /** The choices of a hero whose scores at creation are those of its build. */
    public HeroChoices(AbilityScores sheetScores, SpellPicks spells, FeatChoices feats) {
        this(sheetScores, spells, feats, null);
    }

    public HeroChoices(AbilityScores sheetScores, SpellPicks spells) {
        this(sheetScores, spells, FeatChoices.NONE);
    }

    /** The choices of a hero who casts the standard spells. */
    public HeroChoices(AbilityScores sheetScores) {
        this(sheetScores, null);
    }

    /** The scores the hero starts from: its own, else those of its build. */
    public AbilityScores startingFrom(AbilityScores build) {
        return baseScores != null ? baseScores : build;
    }
}
