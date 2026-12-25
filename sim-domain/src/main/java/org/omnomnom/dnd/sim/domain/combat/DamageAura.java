package org.omnomnom.dnd.sim.domain.combat;

import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.dice.Dice;

/**
 * What burns around a creature: "At the end of each of the balor's turns, each creature in a 5-foot Emanation originating from the
 * balor takes 13 (3d8) Fire damage." There is no save against it. Only opponents take it, as with every area.
 *
 * @param name what it is called in the stat block and in the log
 */
public record DamageAura(String name, int radiusFt, Dice damage, DamageType type) {}
