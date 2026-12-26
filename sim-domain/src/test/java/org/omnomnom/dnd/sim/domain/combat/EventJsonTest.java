package org.omnomnom.dnd.sim.domain.combat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import tools.jackson.databind.ObjectMapper;

/**
 * The JSON of the five event kinds the TypeScript log does not have, and of a move, whose path that log does not have
 * either. Fights of the build sweep log them, but its golden file holds only a hash of each fight, so their JSON is
 * spelled out here. The service's own mapper is held to the same shapes in {@code OpenApiConformanceTest}.
 */
class EventJsonTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    @Test
    void anAbilityUse() {
        CombatEvent event = new CombatEvent.AbilityUse("dragon", "Fire Breath", "bonus-action", 2, 31, 24);
        assertThat(EventJson.toJson(MAPPER, event)).isEqualTo(MAPPER.readTree(
                "{\"kind\":\"ability\",\"source\":\"dragon\",\"ability\":\"Fire Breath\",\"cost\":\"bonus-action\",\"targets\":2,\"damage\":31,\"taken\":24}"));
    }

    @Test
    void friendsCaughtInAnArea() {
        CombatEvent event = new CombatEvent.CaughtFriends("dragon", "Fire Breath", 2, 31, 24);
        assertThat(EventJson.toJson(MAPPER, event)).isEqualTo(MAPPER.readTree(
                "{\"kind\":\"caughtFriends\",\"source\":\"dragon\",\"what\":\"Fire Breath\",\"friends\":2,\"damage\":31,\"taken\":24}"));
    }

    @Test
    void aMoveWithThePathItWalked() {
        CombatEvent event = new CombatEvent.Move(
                "goblin", new Cell(1, 2), new Cell(3, 3), 15, List.of(new Cell(1, 2), new Cell(2, 3), new Cell(3, 3)));
        assertThat(EventJson.toJson(MAPPER, event)).isEqualTo(MAPPER.readTree(
                "{\"kind\":\"move\",\"id\":\"goblin\",\"from\":{\"x\":1,\"y\":2},\"to\":{\"x\":3,\"y\":3},\"costFt\":15,"
                        + "\"path\":[{\"x\":1,\"y\":2},{\"x\":2,\"y\":3},{\"x\":3,\"y\":3}]}"));
    }

    @Test
    void aMovesPathIsItsOwnAndCannotBeChanged() {
        List<Cell> walked = new ArrayList<>(List.of(new Cell(0, 0), new Cell(1, 0)));
        CombatEvent.Move move = new CombatEvent.Move("goblin", new Cell(0, 0), new Cell(1, 0), 5, walked);

        walked.add(new Cell(2, 0));

        List<Cell> kept = move.path();
        Cell another = new Cell(2, 0);
        assertThat(kept).containsExactly(new Cell(0, 0), new Cell(1, 0));
        assertThatThrownBy(() -> kept.add(another)).isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void aDash() {
        CombatEvent event = new CombatEvent.Dash("goblin");
        assertThat(EventJson.toJson(MAPPER, event)).isEqualTo(MAPPER.readTree("{\"kind\":\"dash\",\"id\":\"goblin\"}"));
    }

    @Test
    void aConditionGainedAndOneLost() {
        CombatEvent gained = CombatEvent.ConditionChange.gained("hero", Condition.PRONE, "wolf", "Bite");
        assertThat(EventJson.toJson(MAPPER, gained)).isEqualTo(MAPPER.readTree("{\"kind\":\"condition\",\"target\":\"hero\","
                + "\"condition\":\"prone\",\"source\":\"wolf\",\"cause\":\"Bite\",\"applied\":true}"));
        CombatEvent lost = CombatEvent.ConditionChange.lost("hero", Condition.PRONE, "wolf", CombatEvent.ConditionChange.STOOD_UP);
        assertThat(EventJson.toJson(MAPPER, lost)).isEqualTo(MAPPER.readTree("{\"kind\":\"condition\",\"target\":\"hero\","
                + "\"condition\":\"prone\",\"source\":\"wolf\",\"cause\":\"stood-up\",\"applied\":false}"));
    }

    @Test
    void aRechargeRoll() {
        CombatEvent event = new CombatEvent.Recharge("dragon", "Fire Breath", 5, true);
        assertThat(EventJson.toJson(MAPPER, event)).isEqualTo(MAPPER.readTree(
                "{\"kind\":\"recharge\",\"id\":\"dragon\",\"ability\":\"Fire Breath\",\"d6\":5,\"recharged\":true}"));
    }
}
