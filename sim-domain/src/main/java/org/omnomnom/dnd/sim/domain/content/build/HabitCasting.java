package org.omnomnom.dnd.sim.domain.content.build;

import java.util.List;
import org.omnomnom.dnd.sim.domain.combat.HeroHabits;
import org.omnomnom.dnd.sim.domain.combat.spell.CastingWays;
import org.omnomnom.dnd.sim.domain.combat.spell.Spell;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellcastingSpec;
import org.omnomnom.dnd.sim.domain.content.spell.SpellCatalog;

/** What a hero's habits make of its spellcasting, at the moment it is compiled. */
final class HabitCasting {

    private HabitCasting() {}

    /** The very same spellcasting for a hero whose habits change nothing about it. */
    static SpellcastingSpec of(SpellcastingSpec casting, HeroHabits habits) {
        CastingWays ways = new CastingWays(habits.higherSlots(),
                habits.rangerSlots() && casting.spells().contains(SpellCatalog.HUNTERS_MARK));
        if (ways.equals(CastingWays.NONE)) {
            return casting;
        }
        List<Spell> spells = habits.higherSlots()
                ? casting.spells().stream().map(SpellCatalog::fromHigherSlots).toList()
                : casting.spells();
        return new SpellcastingSpec(casting.ability(), casting.slots(), casting.cantrips(), spells,
                casting.shortRestSlots(), ways);
    }
}
