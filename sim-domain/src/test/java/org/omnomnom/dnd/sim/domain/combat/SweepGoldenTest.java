package org.omnomnom.dnd.sim.domain.combat;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/**
 * 360 seeded small fights (sweep.json.gz), every combatant on both sides driven by the real tactical AI, with
 * varied levels, spell loadouts, slot counts, wounds, positions and starting conditions. Because the AI is a pure
 * function of state, hundreds of varied states exercise its decision boundaries (spell versus weapon, which slot to
 * upcast into, who to heal) far better than a few hand-written fights.
 *
 * <p>Each fight is compared with the golden file {@code golden/sweep.json} by its number of events, its rounds and a
 * SHA-256 of the canonical JSON of its events and final states. On a mismatch the full log of each differing fight is
 * written to {@code build/golden/<name>.json}; {@code ./gradlew :sim-domain:recordGoldenFiles --args='--fight <name>'}
 * writes the same file from whichever commit is checked out, to compare the two.
 */
class SweepGoldenTest {

    @Test
    void everySweepFightMatchesTheGoldenFile() throws Exception {
        JsonNode fights = FightGoldens.sweepFights();
        assertThat(fights.size()).isGreaterThanOrEqualTo(300);

        int totalEvents = FightGoldens.assertSweepMatches(FightGoldens.SWEEP, fights, null);

        assertThat(totalEvents).as("sweep should exercise a large number of events").isGreaterThan(5000);
    }
}
