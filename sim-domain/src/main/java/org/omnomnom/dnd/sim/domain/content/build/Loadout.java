package org.omnomnom.dnd.sim.domain.content.build;

import org.omnomnom.dnd.sim.domain.content.equipment.ArmorInfo;
import org.omnomnom.dnd.sim.domain.content.equipment.WeaponInfo;

/**
 * What a martial hero carries and how: the choices a build makes beyond its class and scores.
 *
 * @param twoHanded hold a versatile weapon in two hands
 * @param armor null when unarmored
 * @param style the Fighting Style feat chosen; null for none
 */
public record Loadout(WeaponInfo weapon, boolean twoHanded, ArmorInfo armor, boolean shield, FightingStyle style) {}
