package org.omnomnom.dnd.sim.domain.content.build;

import java.util.Set;
import org.omnomnom.dnd.sim.domain.combat.AttackKind;
import org.omnomnom.dnd.sim.domain.combat.CombatantSpec;
import org.omnomnom.dnd.sim.domain.combat.HeroHabits;
import org.omnomnom.dnd.sim.domain.content.equipment.WeaponInfo;
import org.omnomnom.dnd.sim.domain.content.species.Species;
import org.omnomnom.dnd.sim.domain.content.species.SpeciesChoice;
import org.omnomnom.dnd.sim.domain.content.species.SpeciesOption;
import org.omnomnom.dnd.sim.domain.core.DamageType;

/** For tests of the engine outside this package: a creature built by hand, with a species laid over it as a kit lays one. */
public final class SpeciesSheets {

    private SpeciesSheets() {}

    public static CombatantSpec of(CombatantSpec.Builder hero, Species species) {
        return lay(hero, new SpeciesChoice(species, null));
    }

    public static CombatantSpec of(CombatantSpec.Builder hero, SpeciesOption option) {
        return lay(hero, new SpeciesChoice(option.species(), option));
    }

    private static CombatantSpec lay(CombatantSpec.Builder hero, SpeciesChoice choice) {
        WeaponInfo fist = new WeaponInfo(WeaponInfo.UNARMED_STRIKE, WeaponInfo.Category.SIMPLE, AttackKind.MELEE, 1, 4,
                DamageType.BLUDGEONING, Set.of(), null, null, null, null);
        return SpeciesLayer.lay(hero.build(), choice, HeroHabits.RULES_25, new HabitCasting.Carried("fighter", fist, false));
    }
}
