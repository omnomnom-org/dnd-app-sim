package org.omnomnom.dnd.sim.domain.opt.genome;

import java.util.List;
import org.omnomnom.dnd.sim.domain.content.build.FightingStyle;

/**
 * A single-class, standard-array build: plain choices that a {@link MartialCatalog} resolves to engine data, so the
 * genome stays serializable. Immutable.
 *
 * @param abilityAssignment a permutation of 0..5: which standard-array value each ability (str, dex, con, int, wis,
 *     cha) gets
 * @param armorName null when unarmored. Not a gene the optimizer varies: every genome an operator makes wears the
 *     armor that follows from its class, scores and level; a genome handed in from outside may name another its class
 *     may wear
 * @param fightingStyle null for a class without the Fighting Style feature; fighter, paladin and ranger keep one
 *     after repair
 */
public record Genome(
        BuildClass classSlug,
        List<Integer> abilityAssignment,
        String weaponName,
        String armorName,
        boolean shield,
        boolean twoHanded,
        FightingStyle fightingStyle) {

    public Genome {
        abilityAssignment = List.copyOf(abilityAssignment);
    }
}
