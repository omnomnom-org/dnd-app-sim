package org.omnomnom.dnd.sim.domain.combat;

/**
 * What the magic a creature wears adds to its rolls. None of it counts while the creature has the form of a Beast.
 *
 * @param saves added to every saving throw, death saves included
 * @param checks added to every ability check, Initiative included
 * @param spellAttack added to the attack rolls of its spells
 */
public record WornBonuses(int saves, int checks, int spellAttack) {

    public static final WornBonuses NONE = new WornBonuses(0, 0, 0);
}
