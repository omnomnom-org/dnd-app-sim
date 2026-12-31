package org.omnomnom.dnd.sim.domain.combat;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Cell;

/**
 * Ground that a creature has changed with something it concentrates on: its cells are Difficult Terrain, hurt whoever travels
 * into them or within them, or both, for as long as that concentration lasts.
 *
 * @param owner the id of the creature that concentrates on it: any creature, a hero or a monster
 * @param name what it came with, as the log says it; two grounds of one name do not hurt the same step twice
 * @param cells the cells of the area, in the order they were worked out; walls among them stay as they are
 * @param difficult whether they are Difficult Terrain
 * @param damagePer5Ft what each 5 feet travelled into or within the area does; null where it hurts nobody
 */
record Ground(String owner, String name, Set<Cell> cells, boolean difficult, Harm damagePer5Ft) {

    /** The distance one roll of {@link #damagePer5Ft} is for. */
    static final int FEET_A_ROLL = 5;

    Ground {
        cells = Collections.unmodifiableSet(new LinkedHashSet<>(cells));
    }

    /** Damage of one type, rolled from these dice. */
    record Harm(Dice dice, DamageType type) {}
}
