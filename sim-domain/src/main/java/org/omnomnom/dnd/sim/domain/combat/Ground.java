package org.omnomnom.dnd.sim.domain.combat;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Cell;

/**
 * Ground that a creature has changed with something it concentrates on: its cells are Difficult Terrain, hurt whoever travels
 * into them or within them, or both, for as long as that concentration lasts, and no longer than it is good for.
 *
 * @param owner the id of the creature that concentrates on it: any creature, a hero or a monster
 * @param name what it came with, as the log says it; two grounds of one name do not hurt the same step twice
 * @param cells the cells of the area, in the order they were worked out; walls among them stay as they are
 * @param difficult whether they are Difficult Terrain
 * @param damagePer5Ft what each 5 feet travelled into or within the area does; null where it hurts nobody
 * @param endsInRound the round in which it is gone when the turn of its owner starts, though the owner still concentrates
 */
record Ground(String owner, String name, Set<Cell> cells, boolean difficult, Harm damagePer5Ft, int endsInRound) {

    /** The distance one roll of {@link #damagePer5Ft} is for. */
    private static final int FEET_A_ROLL = 5;

    Ground {
        cells = Collections.unmodifiableSet(new LinkedHashSet<>(cells));
    }

    /** Ground that lasts as long as its owner concentrates. */
    Ground(String owner, String name, Set<Cell> cells, boolean difficult, Harm damagePer5Ft) {
        this(owner, name, cells, difficult, damagePer5Ft, Integer.MAX_VALUE);
    }

    /** How often {@link #damagePer5Ft} is rolled for so many feet: once for every 5 feet, a part of them counted whole. */
    static int rollsFor(int ft) {
        return Math.ceilDiv(ft, FEET_A_ROLL);
    }

    /** Damage of one type, rolled from these dice. */
    record Harm(Dice dice, DamageType type) {}
}
