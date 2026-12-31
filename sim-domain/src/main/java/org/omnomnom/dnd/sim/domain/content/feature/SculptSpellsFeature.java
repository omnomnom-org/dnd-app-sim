package org.omnomnom.dnd.sim.domain.content.feature;

import java.util.Set;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.Feature;
import org.omnomnom.dnd.sim.domain.combat.spell.Spell;
import org.omnomnom.dnd.sim.domain.content.spell.SpellCatalog;

/**
 * Sculpt Spells (Evoker, level 6). The seed: "When you cast an Evocation spell that affects other creatures that you can see, you can
 * choose a number of them equal to 1 plus the spell's level. The chosen creatures automatically succeed on their saving throws
 * against the spell, and they take no damage if they would normally take half damage on a successful save." Every such spell of the
 * catalog has a success halve its damage, so the chosen take none at all. "The spell's level" is read as its own: that one cast with a
 * higher slot is of that slot's level is a general rule, which the seed does not hold.
 *
 * @param evocations the ids of the Evocation spells that catch others, as a sheet names them; those of
 *         {@link SpellCatalog#HIGHER_EVOCATIONS_WITH_AN_AREA} are sculpted besides
 */
public record SculptSpellsFeature(Set<String> evocations) implements Feature {

    public SculptSpellsFeature {
        evocations = Set.copyOf(evocations);
    }

    @Override
    public String id() {
        return "sculpt-spells";
    }

    @Override
    public int spares(Combatant owner, Spell spell) {
        boolean sculpted = evocations.contains(spell.id()) || SpellCatalog.HIGHER_EVOCATIONS_WITH_AN_AREA.contains(spell.id());
        return sculpted ? 1 + spell.level() : 0;
    }
}
