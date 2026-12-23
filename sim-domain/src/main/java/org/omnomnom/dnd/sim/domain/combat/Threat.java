package org.omnomnom.dnd.sim.domain.combat;

import org.omnomnom.dnd.sim.domain.grid.Zone;

/**
 * An opponent that would strike at a creature walking out of its reach, and the weapon it would strike with.
 *
 * @param creature the opponent: conscious, able to react, its reaction unspent
 * @param weapon its strongest melee attack, whose reach is the reach that counts
 */
public record Threat(Combatant creature, AttackProfile weapon) {

    /** The cells the threat reaches from where it stands now: a walk that leaves them provokes it. */
    public Zone zone() {
        return new Zone(creature.position(), weapon.reachFtOrDefault());
    }
}
