package org.omnomnom.dnd.sim.domain.opt.campaign;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.omnomnom.dnd.sim.adapter.out.content.SqliteContentSource;
import org.omnomnom.dnd.sim.domain.ai.TacticalPolicy;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.Encounter;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.event.EventLog;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterCatalog;
import org.omnomnom.dnd.sim.domain.opt.genome.Genomes;
import org.omnomnom.dnd.sim.domain.opt.genome.MartialCatalog;
import org.omnomnom.dnd.sim.domain.rng.LabeledRandom;
import org.omnomnom.dnd.sim.domain.rng.Seeds;
import org.omnomnom.dnd.sim.domain.scenario.Scenario;
import org.omnomnom.dnd.sim.testsupport.ReferenceBuilds;

/**
 * Nothing of one fight is left in the next: a hero that has fought, has left the fight and has everything back that it can
 * spend is as one that has never fought, and plays the next fight event by event as that one. This holds what no other test
 * does: a feature that remembers something ({@code RageFeature}, {@code RecklessAttackFeature}) and is not told that the fight
 * is over. A new one that keeps anything ends it with the fight, or is named here.
 */
class RestedHeroTest {

    /** What a feature remembers for a turn and sets anew when the next turn begins, before anybody asks. */
    private static final String OF_THE_TURN = ".*\\.(usedThisTurn|strikesThisTurn|flurryToPay)";

    @ParameterizedTest
    @ValueSource(ints = {3, 5, 11, 17})
    void aRestedHeroFightsAsOneThatHasNeverFought(int level) {
        try (SqliteContentSource source = SqliteContentSource.open()) {
            MartialCatalog catalog = MartialCatalog.load(source, MonsterCatalog.load(source), level);
            for (ReferenceBuilds.Build build : ReferenceBuilds.ALL) {
                int compared = 0;
                for (Scenario fight : catalog.dayScenarios()) {
                    for (int rounds = 1; rounds <= 3; rounds++) {
                        Combatant rested = Genomes.build(build.genome(), catalog, "hero");
                        play(rested, fight, rounds, "first");
                        if (rested.isInTheFight()) {
                            rest(rested);
                            Combatant fresh = Genomes.build(build.genome(), catalog, "hero");
                            fresh.grantTempHp(rested.tempHp());
                            rest(fresh);
                            rested.setPosition(fresh.position());

                            assertThat(rested).as("%s, level %d, after round %d of %s", build.name(), level, rounds, fight.id())
                                    .usingRecursiveComparison().ignoringFieldsMatchingRegexes(OF_THE_TURN).isEqualTo(fresh);
                            assertThat(play(rested, fight, 50, "second")).as("%s, level %d, %s cut off in round %d", build.name(), level, fight.id(), rounds)
                                    .isEqualTo(play(fresh, fight, 50, "second"));
                            compared++;
                        }
                    }
                }
                assertThat(compared).as("fights %s is still in when they are cut off", build.name()).isPositive();
            }
        }
    }

    /** The end of the fight as {@link Campaign} makes it, and then all there is to spend and all Hit Points back. */
    private static void rest(Combatant hero) {
        hero.leaveTheFight();
        hero.clearForm();
        hero.longRest();
        hero.heal(hero.maxHp());
    }

    /** What happens in the fight until it is over or this many rounds are. */
    private static List<CombatEvent> play(Combatant hero, Scenario fight, int rounds, String which) {
        hero.setPosition(fight.heroStart());
        List<Combatant> all = new ArrayList<>(List.of(hero));
        all.addAll(fight.spawnEnemies());
        EventLog log = new EventLog();
        Encounter.builder(fight.grid(), all, new LabeledRandom(Seeds.seedFrom("rested", which, fight.id(), rounds)))
                .policyFor(c -> TacticalPolicy.DEFAULT).sink(log).build().run(rounds);
        return log.events();
    }
}
