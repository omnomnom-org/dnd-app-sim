package org.omnomnom.dnd.sim.domain.content.build;

import org.omnomnom.dnd.sim.domain.content.equipment.WeaponInfo;

/**
 * The weapon a martial hero carries beside its main one: something to throw or a bow for a hero that fights hand to hand,
 * a blade for an archer. Which it is follows from the class and the main weapon ({@link SecondWeapons}).
 *
 * @param thrown it is a Melee weapon and the hero throws it; false for a bow, and for a blade that is drawn
 */
public record SecondWeapon(WeaponInfo weapon, boolean thrown) {}
