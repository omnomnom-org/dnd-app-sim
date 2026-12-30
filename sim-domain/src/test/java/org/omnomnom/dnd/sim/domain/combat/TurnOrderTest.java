package org.omnomnom.dnd.sim.domain.combat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.omnomnom.dnd.sim.domain.combat.Skirmish.at;

import java.util.List;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.omnomnom.dnd.sim.domain.grid.Grid;

/** Whose next turn comes first, as {@link Outlook#actsBefore} tells whoever weighs what it does now against what follows. */
class TurnOrderTest {

    private static final int SPEED = 30;

    private final Combatant early = Skirmish.foe("early", at(20, 1));
    private final Combatant active = Skirmish.foe("active", at(11, 5));
    private final Combatant between = Skirmish.foe("between", at(20, 3));
    private final Combatant other = Skirmish.foe("other", at(12, 5));
    private final Combatant later = Skirmish.foe("later", at(20, 5));

    /** The one between them comes before the other, the later and the early one do not, and whose turn it is comes last of all. */
    @ParameterizedTest
    @CsvSource({"between, true", "later, false", "early, false", "active, false", "other, false"})
    void whoseNextTurnComesFirst(String id, boolean before) {
        List<Combatant> order = List.of(early, active, between, other, later);
        Skirmish skirmish = Skirmish.on(Grid.open(30, 12), order.toArray(Combatant[]::new));
        skirmish.ctx().turns().is(order);
        skirmish.effects().turnStarts(active);
        TurnApi turn = skirmish.turnOf(active, SPEED);

        Combatant one = order.stream().filter(c -> c.id().equals(id)).findFirst().orElseThrow();
        assertThat(turn.actsBefore(one, other)).isEqualTo(before);
        assertThat(turn.actsBefore(other, one)).isEqualTo(!before && one != other);
    }
}
