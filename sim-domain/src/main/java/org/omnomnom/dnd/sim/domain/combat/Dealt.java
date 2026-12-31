package org.omnomnom.dnd.sim.domain.combat;

/**
 * What an attack, a spell or a save action did to the creatures it hurt.
 *
 * @param damage the damage after their defenses, whether they had that many Hit Points left or not
 * @param taken the Hit Points it took away, temporary ones included: 4 of a creature that had 4, whatever the damage
 */
record Dealt(int damage, int taken) {

    static final Dealt NOTHING = new Dealt(0, 0);

    Dealt plus(Dealt other) {
        return new Dealt(damage + other.damage, taken + other.taken);
    }
}
