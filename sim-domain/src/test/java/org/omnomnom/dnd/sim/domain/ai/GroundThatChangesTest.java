package org.omnomnom.dnd.sim.domain.ai;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;
import org.junit.jupiter.api.Test;
import org.omnomnom.dnd.sim.domain.combat.AttackKind;
import org.omnomnom.dnd.sim.domain.combat.AttackProfile;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.CombatantSpec;
import org.omnomnom.dnd.sim.domain.combat.Encounter;
import org.omnomnom.dnd.sim.domain.combat.TurnApi;
import org.omnomnom.dnd.sim.domain.combat.TurnPolicy;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.event.EventLog;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.grid.Grid;
import org.omnomnom.dnd.sim.domain.rng.LabeledRandom;

/**
 * What was laid out before ground that hurts came or went is not walked on afterwards. The turn's answer about that ground is
 * changed by the test between the question and the walk, as a spell of the creature's own would change it.
 */
class GroundThatChangesTest {

    private static final Cell PREY = new Cell(8, 2);

    /** Column 4 down to row 3, with a way round below it. */
    private static final Map<Cell, Double> HEDGE = hedge();

    private static Map<Cell, Double> hedge() {
        Map<Cell, Double> cells = new LinkedHashMap<>();
        for (int y = 0; y < 4; y++) {
            cells.put(new Cell(4, y), 5.0);
        }
        return cells;
    }

    private static Combatant creature(String id, Side side, Cell at) {
        AttackProfile claw =
                AttackProfile.builder("Claw", AttackKind.MELEE, 20, Dice.of(0, 1, 4), DamageType.SLASHING).reachFt(5).build();
        return new Combatant(CombatantSpec.builder(id, id, side, 3, AbilityScores.allTens(), 1, 30)
                .attacks(List.of(claw))
                .position(at)
                .build());
    }

    /**
     * The cells walked by a creature that asks whether it gets to its prey while the ground is {@code asked}, and walks there
     * once it is {@code walked}.
     */
    private static List<Cell> walk(Map<Cell, Double> asked, Map<Cell, Double> walked) {
        Combatant mover = creature("mover", Side.ENEMY, new Cell(0, 2));
        Combatant prey = creature("prey", Side.PARTY, PREY);
        List<Map<Cell, Double>> now = new ArrayList<>(List.of(asked));
        BiConsumer<TurnApi, MovementTactics> turn = (api, moves) -> {
            moves.reachesThisTurn(prey, 5);
            now.set(0, walked);
            moves.closeIn(prey, 5);
        };
        TurnPolicy policy = api -> {
            TurnApi seen = (TurnApi) Proxy.newProxyInstance(TurnApi.class.getClassLoader(), new Class<?>[] {TurnApi.class},
                    (proxy, method, args) -> "hurtfulGround".equals(method.getName()) ? now.get(0) : method.invoke(api, args));
            api.dash();
            turn.accept(seen, new MovementTactics(seen, TacticsWeights.DEFAULT));
        };
        EventLog log = new EventLog();
        Encounter fight = Encounter.builder(Grid.open(12, 8), List.of(mover, prey), new LabeledRandom(7))
                .policyFor(c -> c == mover ? policy : TurnPolicy.IDLE)
                .sink(log)
                .build();
        fight.rollInitiative();
        fight.runRound();
        return log.of(CombatEvent.Move.class).stream().flatMap(move -> move.path().stream()).toList();
    }

    @Test
    void aWalkAskedAboutBeforeTheThornsWereLaidGoesRoundThem() {
        assertThat(walk(Map.of(), HEDGE)).isNotEmpty().doesNotContainAnyElementsOf(HEDGE.keySet());
    }

    @Test
    void aWalkAskedAboutBeforeTheThornsWereLiftedGoesStraight() {
        assertThat(walk(HEDGE, Map.of())).isNotEmpty().containsAnyElementsOf(HEDGE.keySet());
    }
}
