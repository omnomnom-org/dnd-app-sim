package org.omnomnom.dnd.sim.domain.combat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.omnomnom.dnd.sim.domain.combat.Skirmish.at;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.event.EventLog;
import org.omnomnom.dnd.sim.domain.content.feature.AdvantageOnInitiativeFeature;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.dice.Advantage;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Grid;
import org.omnomnom.dnd.sim.domain.rng.LabeledRandom;

/** Feral Instinct and Remarkable Athlete: Advantage on Initiative. Each roll is compared with the stream it has to come from. */
class InitiativeAdvantageTest {

    private static final String KEEN = "keen";
    private static final String OTHER = "other";

    private static Combatant keen(Condition... conditions) {
        Combatant c = new Combatant(Skirmish.spec(KEEN, Side.PARTY, 50, at(1, 1))
                .features(List.of(() -> new AdvantageOnInitiativeFeature("feral-instinct"))).build());
        for (Condition condition : conditions) {
            c.addCondition(condition);
        }
        return c;
    }

    /** The Initiative of everybody in the fight, by id. */
    private static Map<String, Integer> rolled(long seed, Combatant keen) {
        EventLog log = new EventLog();
        Encounter.builder(Grid.open(12, 12), List.of(keen, Skirmish.hero(OTHER, 50, at(2, 1)), Skirmish.foe("foe", at(9, 9))), new LabeledRandom(seed))
                .policyFor(c -> TurnPolicy.IDLE).sink(log).build().rollInitiative();
        return ((CombatEvent.Initiative) log.events().getFirst()).order().stream()
                .collect(Collectors.toMap(CombatEvent.Initiative.Entry::id, CombatEvent.Initiative.Entry::total));
    }

    private static int d20(long seed, String id, Advantage advantage) {
        return Dice.rollD20(new LabeledRandom(seed).stream("initiative:" + id), advantage);
    }

    @Test
    void whoeverHasItRollsWithAdvantageAndNobodyElseDoes() {
        int higher = 0;
        for (long seed = 0; seed < 50; seed++) {
            int plain = d20(seed, KEEN, Advantage.NORMAL);
            int best = d20(seed, KEEN, Advantage.ADVANTAGE);
            assertThat(rolled(seed, keen())).containsEntry(KEEN, best).containsEntry(OTHER, d20(seed, OTHER, Advantage.NORMAL));
            higher += best > plain ? 1 : 0;
        }
        assertThat(higher).isPositive();
    }

    /** Two reasons for Advantage are one; and a Disadvantage, from being Incapacitated, cancels it. */
    @ParameterizedTest
    @CsvSource({"INVISIBLE, ADVANTAGE", "INCAPACITATED, NORMAL"})
    void itMeetsWhatAConditionBrings(Condition condition, Advantage expected) {
        for (long seed = 0; seed < 20; seed++) {
            assertThat(rolled(seed, keen(condition))).containsEntry(KEEN, d20(seed, KEEN, expected));
        }
    }
}
