package org.omnomnom.dnd.sim.domain.combat;

import java.util.List;

/**
 * A legendary action that makes one attack, optionally after a move ("The dragon moves up to half its Speed, and it
 * makes one Rend attack"). Legendary options that do anything else are not modelled.
 *
 * @param name the option's name in the stat block
 * @param attacks the profiles the attack may be made with
 * @param moveFt how far the creature may move before attacking, in feet (0 for none)
 * @param provokes whether that move provokes opportunity attacks (a teleport does not)
 */
public record LegendaryOption(String name, List<AttackProfile> attacks, int moveFt, boolean provokes) {

    public LegendaryOption {
        attacks = List.copyOf(attacks);
        if (attacks.isEmpty()) {
            throw new IllegalArgumentException("a legendary attack option needs at least one profile");
        }
    }
}
