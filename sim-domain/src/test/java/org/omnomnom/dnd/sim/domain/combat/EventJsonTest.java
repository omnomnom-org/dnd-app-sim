package org.omnomnom.dnd.sim.domain.combat;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import tools.jackson.databind.ObjectMapper;

/**
 * The JSON of the two event kinds the TypeScript log does not have. Fights of the build sweep log them, but its golden
 * file holds only a hash of each fight, so their JSON is spelled out here. The service's own
 * mapper is held to the same two shapes in {@code OpenApiConformanceTest}.
 */
class EventJsonTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    @Test
    void anAbilityUse() {
        CombatEvent event = new CombatEvent.AbilityUse("dragon", "Fire Breath", "bonus-action", 2, 31);
        assertThat(EventJson.toJson(MAPPER, event)).isEqualTo(MAPPER.readTree(
                "{\"kind\":\"ability\",\"source\":\"dragon\",\"ability\":\"Fire Breath\",\"cost\":\"bonus-action\",\"targets\":2,\"damage\":31}"));
    }

    @Test
    void aRechargeRoll() {
        CombatEvent event = new CombatEvent.Recharge("dragon", "Fire Breath", 5, true);
        assertThat(EventJson.toJson(MAPPER, event)).isEqualTo(MAPPER.readTree(
                "{\"kind\":\"recharge\",\"id\":\"dragon\",\"ability\":\"Fire Breath\",\"d6\":5,\"recharged\":true}"));
    }
}
