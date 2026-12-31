package org.omnomnom.dnd.sim.domain.content.build;

import org.omnomnom.dnd.sim.domain.combat.CombatantSpec;
import org.omnomnom.dnd.sim.domain.content.species.Species;
import org.omnomnom.dnd.sim.domain.content.species.SpeciesChoice;
import org.omnomnom.dnd.sim.domain.content.species.SpeciesOption;

/** For tests of the engine outside this package: a creature built by hand, with a species laid over it as a kit lays one. */
public final class SpeciesSheets {

    private SpeciesSheets() {}

    public static CombatantSpec of(CombatantSpec.Builder hero, Species species) {
        return SpeciesLayer.lay(hero.build(), new SpeciesChoice(species, null));
    }

    public static CombatantSpec of(CombatantSpec.Builder hero, SpeciesOption option) {
        return SpeciesLayer.lay(hero.build(), new SpeciesChoice(option.species(), option));
    }
}
