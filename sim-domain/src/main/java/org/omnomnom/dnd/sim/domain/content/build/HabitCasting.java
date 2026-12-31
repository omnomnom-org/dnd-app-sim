package org.omnomnom.dnd.sim.domain.content.build;

import org.omnomnom.dnd.sim.domain.combat.HeroHabits;
import org.omnomnom.dnd.sim.domain.combat.spell.CastingWays;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellcastingSpec;
import org.omnomnom.dnd.sim.domain.content.spell.SpellCatalog;

/** What a hero's habits make of its spellcasting, at the moment it is compiled. */
final class HabitCasting {

    private HabitCasting() {}

    /** The very same spellcasting for a hero whose habits change nothing about it. */
    static SpellcastingSpec of(SpellcastingSpec casting, HeroHabits habits) {
        if (!habits.higherSlots()) {
            return casting;
        }
        return new SpellcastingSpec(casting.ability(), casting.slots(), casting.cantrips(),
                casting.spells().stream().map(SpellCatalog::fromHigherSlots).toList(), casting.shortRestSlots(),
                new CastingWays(true));
    }
}
