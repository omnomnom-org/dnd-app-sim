package org.omnomnom.dnd.sim.domain.content.species;

import org.omnomnom.dnd.sim.domain.content.spell.SpellGrade;

/**
 * One trait of a species, as far as the simulator plays it.
 *
 * @param name its name in the SRD, with the option where it has one
 * @param fromLevel the character level from which a hero has it
 * @param text whole sentences about the hero
 */
public record SpeciesTrait(String name, int fromLevel, SpellGrade grade, String text) {}
