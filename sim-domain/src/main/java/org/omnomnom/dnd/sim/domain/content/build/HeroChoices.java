package org.omnomnom.dnd.sim.domain.content.build;

import org.omnomnom.dnd.sim.domain.core.AbilityScores;

/**
 * What a person chose for a hero that changes what its class is built from. Today: the ability scores of its sheet.
 *
 * @param sheetScores the final scores of a sheet, taken as they are (no background, no increase of a level and no
 *     capstone is added to them); null for a hero whose scores follow the rules
 */
public record HeroChoices(AbilityScores sheetScores) {}
