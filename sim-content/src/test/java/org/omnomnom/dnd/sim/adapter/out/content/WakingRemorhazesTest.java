package org.omnomnom.dnd.sim.adapter.out.content;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.omnomnom.dnd.sim.domain.ai.TacticalPolicy;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.CombatantSpec;
import org.omnomnom.dnd.sim.domain.combat.Encounter;
import org.omnomnom.dnd.sim.domain.combat.TurnPolicy;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent.ConditionChange;
import org.omnomnom.dnd.sim.domain.combat.event.EventLog;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellcastingSpec;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterCatalog;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterCompiler;
import org.omnomnom.dnd.sim.domain.content.spell.SpellCatalog;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.grid.Grid;
import org.omnomnom.dnd.sim.domain.rng.LabeledRandom;

/**
 * Remorhazes under a Hypnotic Pattern. They are few and strong, so a wizard that is made to cast its pattern again catches the free
 * ones with it: the last that it holds they leave while it has a slot for that, though the sleeper would act before the wizard does.
 */
class WakingRemorhazesTest {

    private static final String FREE = "free";
    private static final String HELD = "held";
    private static final String ALSO_HELD = "also held";
    private static final int ALWAYS = 1000;

    private static MonsterCatalog catalog;

    @BeforeAll
    static void load() {
        try (SqliteContentSource source = SqliteContentSource.open()) {
            catalog = MonsterCatalog.load(source);
        }
    }

    /** @param dexterity which gives its place in the order of initiative */
    private static Combatant remorhaz(String id, Cell at, int dexterity, int onWisdomSaves) {
        Combatant spawned = MonsterCompiler.spawn(catalog.require("remorhaz"), new MonsterCompiler.Placement(id, Side.ENEMY, at));
        return new Combatant(spawned.spec().toBuilder().abilities(AbilityScores.of(10, dexterity, 10, 10, 10, 10))
                .saveBonuses(Map.of(Ability.WIS, onWisdomSaves)).build());
    }

    /**
     * One round: a wizard casts its pattern on them and has nothing else to do, then comes the one that made its save, and after it
     * those that did not.
     *
     * @param slots how many the wizard has before it casts
     */
    private static EventLog afterAPattern(int slots, Combatant... held) {
        SpellcastingSpec casting = new SpellcastingSpec(
                Ability.INT, List.of(new SpellcastingSpec.Slot(3, slots)), List.of(), List.of(SpellCatalog.HYPNOTIC_PATTERN), false);
        Combatant wizard = new Combatant(CombatantSpec.builder("wizard", "wizard", Side.PARTY, 17, AbilityScores.of(10, 9000, 10, 10, 10, 10), 15, 5000)
                .spellcasting(casting).position(new Cell(5, 10)).build());
        List<Combatant> all = new ArrayList<>(List.of(wizard, remorhaz(FREE, new Cell(20, 10), 5000, ALWAYS)));
        all.addAll(List.of(held));
        TurnPolicy castsIt = turn -> assertThat(turn.castSpell(SpellCatalog.HYPNOTIC_PATTERN, held[0])).isPresent();
        EventLog log = new EventLog();
        Encounter.builder(Grid.open(40, 20), all, new LabeledRandom(5))
                .policyFor(c -> c == wizard ? castsIt : TacticalPolicy.DEFAULT).sink(log).build().runRound();
        return log;
    }

    private static Combatant held(String id, int y, int dexterity) {
        return remorhaz(id, new Cell(23, y), dexterity, -ALWAYS);
    }

    private static List<String> woken(EventLog log) {
        return log.of(ConditionChange.class).stream().filter(c -> ConditionChange.WOKEN.equals(c.cause())).map(ConditionChange::target).toList();
    }

    private static List<String> asleepOnTheirTurn(EventLog log) {
        return log.of(CombatEvent.ControlDenied.class).stream().map(CombatEvent.ControlDenied::victim).toList();
    }

    /** With a slot left the free one goes for the wizard; without one it wakes the other, which has its turn then. */
    @ParameterizedTest
    @CsvSource({"2, false", "1, true"})
    void theLastOneIsWokenOnlyWhenTheWizardHasNoSlotLeft(int slots, boolean wakes) {
        EventLog log = afterAPattern(slots, held(HELD, 10, 3000));

        assertThat(log.of(CombatEvent.SpellCast.class)).hasSize(1);
        assertThat(woken(log)).isEqualTo(wakes ? List.of(HELD) : List.of());
        assertThat(asleepOnTheirTurn(log)).isEqualTo(wakes ? List.of() : List.of(HELD));
        assertThat(log.of(CombatEvent.Move.class)).extracting(CombatEvent.Move::id).contains(wakes ? HELD : FREE);
    }

    /** Of two that are held the first is woken: the wizard still concentrates on the other. */
    @Test
    void oneOfTwoIsWokenThoughTheWizardHasSlotsLeft() {
        EventLog log = afterAPattern(4, held(HELD, 10, 3000), held(ALSO_HELD, 13, 1000));

        assertThat(woken(log)).containsExactly(HELD);
        assertThat(asleepOnTheirTurn(log)).containsExactly(ALSO_HELD);
    }
}
