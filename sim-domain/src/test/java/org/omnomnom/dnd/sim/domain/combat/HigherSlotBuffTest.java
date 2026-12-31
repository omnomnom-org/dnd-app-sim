package org.omnomnom.dnd.sim.domain.combat;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.IntStream;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.event.EventLog;
import org.omnomnom.dnd.sim.domain.combat.spell.Spell;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellcastingSpec;
import org.omnomnom.dnd.sim.domain.content.spell.SpellCatalog;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.grid.Grid;
import org.omnomnom.dnd.sim.domain.rng.LabeledRandom;

/** How many Bless covers from each slot. */
class HigherSlotBuffTest {

    private static Combatant hero(String id, int row, List<SpellcastingSpec.Slot> slots, Spell spell) {
        return new Combatant(CombatantSpec.builder(id, id, Side.PARTY, 9, AbilityScores.allTens(), 15, 100)
                .position(new Cell(5, row))
                .spellcasting(new SpellcastingSpec(Ability.WIS, slots, List.of(), List.of(spell), false))
                .build());
    }

    @ParameterizedTest
    @CsvSource({"true, 1, 3", "true, 2, 4", "true, 4, 6", "false, 4, 3"})
    void blessCoversOneMoreForEachSlotLevelAboveTheFirst(boolean higher, int slot, int covered) {
        Spell bless = higher ? SpellCatalog.fromHigherSlots(SpellCatalog.BLESS) : SpellCatalog.BLESS;
        Combatant cleric = hero("cleric", 5, List.of(new SpellcastingSpec.Slot(slot, 1)), bless);
        List<Combatant> all = new ArrayList<>(List.of(cleric));
        all.addAll(IntStream.range(6, 14).mapToObj(row -> hero("friend" + row, row, List.of(), bless)).toList());
        all.add(new Combatant(CombatantSpec.builder("foe", "foe", Side.ENEMY, 1, AbilityScores.allTens(), 10, 10)
                .position(new Cell(19, 19))
                .build()));
        EventLog log = new EventLog();
        TurnPolicy blesses = api -> api.castSpell(bless, api.self(), slot, false);
        Encounter.builder(Grid.open(20, 20), all, new LabeledRandom(5))
                .policyFor(c -> c == cleric ? blesses : TurnPolicy.IDLE).sink(log).build().runRound();

        assertThat(log.of(CombatEvent.BuffApplied.class)).hasSize(covered);
    }
}
