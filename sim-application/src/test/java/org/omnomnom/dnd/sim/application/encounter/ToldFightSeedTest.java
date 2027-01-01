package org.omnomnom.dnd.sim.application.encounter;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.stream.LongStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.omnomnom.dnd.sim.adapter.out.content.SqliteContentSource;
import org.omnomnom.dnd.sim.application.content.ContentCatalogs;
import org.omnomnom.dnd.sim.application.evaluation.GenomeInput;
import org.omnomnom.dnd.sim.application.execution.SimulationExecutor;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.opt.genome.BuildClass;
import org.omnomnom.dnd.sim.domain.scenario.Difficulty;
import org.omnomnom.dnd.sim.domain.scenario.Shape;

/**
 * A fight that is asked for by its seed and run is the fight that the whole request plays with that seed, whatever seed the
 * asking request has: what the seed builds of the party is built again for it.
 */
class ToldFightSeedTest {

    private static final int RUN = 5;
    private static final long[] SEEDS = {3, 99, 12_345};
    /** A party that is left to the seed in all but its classes. */
    private static final List<PartyMemberSpec> BUILDS = Stream.of(BuildClass.FIGHTER, BuildClass.CLERIC, BuildClass.WIZARD,
            BuildClass.ROGUE).<PartyMemberSpec>map(c -> new PartyMemberSpec.Build(null, GenomeInput.of(c))).toList();

    private static SimulationExecutor executor;
    private static EncounterService service;

    @BeforeAll
    static void load() {
        ContentCatalogs catalogs;
        try (SqliteContentSource source = SqliteContentSource.open()) {
            catalogs = ContentCatalogs.load(source);
        }
        executor = new SimulationExecutor(1, 4);
        service = new EncounterService(catalogs, executor);
    }

    @AfterAll
    static void close() {
        executor.close();
    }

    /** The three ways in which a request says who the party meets. */
    enum Enemies {
        NAMED(List.of(new EncounterCommand.EnemyGroup("ogre", 2), new EncounterCommand.EnemyGroup("worg", 3)), null, null),
        SCENARIO(null, "party-l5-swarm-high", null),
        CHALLENGE(null, null, new ChallengeSpec(null, Difficulty.MODERATE, null, 0, Shape.PACK, 0));

        private final List<EncounterCommand.EnemyGroup> named;
        private final String scenario;
        private final ChallengeSpec challenge;

        Enemies(List<EncounterCommand.EnemyGroup> named, String scenario, ChallengeSpec challenge) {
            this.named = named;
            this.scenario = scenario;
            this.challenge = challenge;
        }
    }

    private static EncounterResult simulate(Enemies enemies, long seed, int runs, boolean log, List<FightPick> picks) {
        return service.simulate(new EncounterCommand(5, BUILDS, enemies.named, enemies.scenario, null, runs, seed, 30, log,
                log ? RUN : 0, enemies.challenge, false, picks));
    }

    @ParameterizedTest
    @EnumSource
    void aStoryFightIsTheFightOfTheRequestWithItsSeed(Enemies enemies) {
        List<FightPick> picks = LongStream.of(SEEDS).mapToObj(seed -> new FightPick(seed, RUN)).toList();
        List<ToldFight> asked = simulate(enemies, 1, 1, false, picks).storyFights();
        assertThat(asked).hasSize(SEEDS.length);
        for (int i = 0; i < SEEDS.length; i++) {
            EncounterResult own = simulate(enemies, SEEDS[i], RUN + 1, true, List.of(picks.get(i)));
            ToldFight fight = asked.get(i);
            assertThat(own.storyFights()).containsExactly(fight);
            assertThat(fight).extracting(ToldFight::winner, ToldFight::roundCount)
                    .containsExactly(own.log().winner(), own.log().rounds());
            assertThat(fight.order()).isEqualTo(own.log().events().stream()
                    .filter(CombatEvent.Initiative.class::isInstance)
                    .map(CombatEvent.Initiative.class::cast)
                    .flatMap(initiative -> initiative.order().stream().map(CombatEvent.Initiative.Entry::id))
                    .toList());
            assertThat(fight.rounds().stream()
                    .flatMap(r -> r.turns().stream())
                    .flatMap(t -> t.deeds().stream())
                    .flatMap(d -> d.hits().stream())
                    .filter(ToldFight.Hit::toZero)
                    .map(ToldFight.Hit::on))
                    .isNotEmpty()
                    .containsExactlyInAnyOrderElementsOf(own.log().events().stream()
                            .filter(CombatEvent.Down.class::isInstance)
                            .map(e -> ((CombatEvent.Down) e).id())
                            .toList());
        }
    }

    /** Without this the test above would also pass where every fight took the party of the asking request. */
    @Test
    void theSeedsBuildDifferentParties() {
        List<FightPick> picks = LongStream.of(SEEDS).mapToObj(seed -> new FightPick(seed, RUN)).toList();
        assertThat(simulate(Enemies.NAMED, 1, 1, false, picks).storyFights().stream()
                .map(f -> f.maxHp().entrySet().stream().filter(e -> e.getKey().startsWith("hero")).toList())
                .distinct()).hasSizeGreaterThan(1);
    }

    @Test
    void whatAChallengePicksDoesNotHangOnTheSeed() {
        List<Object> picked = LongStream.of(SEEDS)
                .mapToObj(seed -> (Object) simulate(Enemies.CHALLENGE, seed, 1, false, List.of()).challenge())
                .distinct()
                .toList();
        assertThat(picked).hasSize(1);
    }
}
