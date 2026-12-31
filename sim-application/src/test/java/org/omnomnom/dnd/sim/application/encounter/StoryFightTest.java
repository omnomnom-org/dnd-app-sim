package org.omnomnom.dnd.sim.application.encounter;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;
import java.util.function.ToIntFunction;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.omnomnom.dnd.sim.adapter.out.content.SqliteContentSource;
import org.omnomnom.dnd.sim.application.content.ContentCatalogs;
import org.omnomnom.dnd.sim.application.error.UnprocessableException;
import org.omnomnom.dnd.sim.application.evaluation.GenomeInput;
import org.omnomnom.dnd.sim.application.execution.SimulationExecutor;
import org.omnomnom.dnd.sim.domain.content.build.Role;
import org.omnomnom.dnd.sim.domain.opt.genome.BuildClass;

/** The stories of fights as the service plays them: what has to hold for any of them. */
class StoryFightTest {

    private static final int RUNS = 200;

    static SimulationExecutor executor;
    static EncounterService service;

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

    /** Three parties: one that is beaten, one whose fights go either way, and a big one against many. */
    enum Matchup {
        LOST(List.of(hero(BuildClass.RANGER, Role.SUSTAINED_DPS), hero(BuildClass.WIZARD, Role.CONTROLLER),
                hero(BuildClass.PALADIN, Role.TANK)),
                List.of(group("ancient-gold-dragon", 1), group("balor", 4))),
        CLOSE(List.of(hero(BuildClass.FIGHTER, Role.TANK), hero(BuildClass.CLERIC, Role.HEALER),
                hero(BuildClass.WIZARD, Role.CONTROLLER), hero(BuildClass.ROGUE, Role.BURST)),
                List.of(group("young-black-dragon", 1), group("wyvern", 1))),
        BIG(List.of(hero(BuildClass.BARBARIAN, Role.TANK), hero(BuildClass.BARD, Role.BUFFER), hero(BuildClass.CLERIC, Role.HEALER),
                hero(BuildClass.WARLOCK, Role.SUSTAINED_DPS), hero(BuildClass.SORCERER, Role.BURST),
                hero(BuildClass.MONK, Role.CONTROLLER)),
                List.of(group("hill-giant", 3), group("ogre", 4), group("worg", 6)));

        private final List<PartyMemberSpec> party;
        private final List<EncounterCommand.EnemyGroup> enemies;

        Matchup(List<PartyMemberSpec> party, List<EncounterCommand.EnemyGroup> enemies) {
            this.party = party;
            this.enemies = enemies;
        }
    }

    private static PartyMemberSpec hero(BuildClass c, Role role) {
        return new PartyMemberSpec.Hero(null, null, 5, role, null, GenomeInput.of(c));
    }

    private static EncounterCommand.EnemyGroup group(String slug, int count) {
        return new EncounterCommand.EnemyGroup(slug, count);
    }

    private static EncounterResult simulate(Matchup matchup, int runs, boolean story) {
        return service.simulate(new EncounterCommand(null, matchup.party, matchup.enemies, null, null, runs, 1L, 30, false, 0,
                null, story));
    }

    private static int sum(Map<Integer, Integer> byRound) {
        return byRound.values().stream().mapToInt(Integer::intValue).sum();
    }

    @ParameterizedTest
    @EnumSource(Matchup.class)
    void theNumbersOfAStoryFitTogether(Matchup matchup) {
        EncounterResult result = simulate(matchup, RUNS, true);
        Story story = result.story();
        List<Integer> ladder = story.ladder();
        int won = ladder.get(0) + ladder.get(1) + ladder.get(2);
        assertThat(ladder.stream().mapToInt(Integer::intValue).sum()).isEqualTo(RUNS);
        assertThat(won).isEqualTo((int) Math.round(result.winRate().point() * RUNS));
        assertThat(List.of(sum(story.endedIn().won()), sum(story.endedIn().lost()), sum(story.endedIn().undecided())))
                .containsExactly(won, ladder.get(4) + ladder.get(5), ladder.get(3));
        assertThat(story.rounds().sum()).isEqualTo((int) Math.round(result.avgRounds() * RUNS));
        assertThat(story.nodes()).hasSize(matchup.party.size() + matchup.enemies.size());
        assertThat(story.nodes().values()).isNotEmpty().allSatisfy(node -> {
            assertThat(node.attacked() + node.helpedOnly() + node.other() + node.lost() + node.down() + node.dead())
                    .isEqualTo(node.came())
                    .isPositive();
            assertThat(node.attacked() + node.helpedOnly() + node.other()).isEqualTo(node.acted());
            assertThat(node.struckBack()).isBetween(0, node.attacked());
            assertThat(node.helped()).isBetween(node.helpedOnly(), node.acted());
            assertThat(node.downBeforeFirstTurnFights()).isBetween(0, node.wentDownFights());
            assertThat(node.wentDownFights()).isBetween(0, Math.min(RUNS, node.fallen()));
            assertThat(node.firstTurn()).hasSize(6);
        });
    }

    /** What the three parties are there for: the counters move in fights of every kind. */
    @Test
    void theFightsOfAStoryReachItsCounters() {
        Story close = simulate(Matchup.CLOSE, RUNS, true).story();
        Story big = simulate(Matchup.BIG, RUNS, true).story();
        assertThat(total(close, Story.Node::struckBack)).isPositive();
        assertThat(total(close, Story.Node::lost)).isPositive();
        assertThat(total(close, Story.Node::down)).isPositive();
        assertThat(total(big, Story.Node::helped)).isPositive();
        assertThat(total(big, Story.Node::helpedOnly)).isPositive();
        assertThat(total(big, Story.Node::broughtDown)).isPositive();
    }

    private static int total(Story story, ToIntFunction<Story.Node> number) {
        return story.nodes().values().stream().mapToInt(number).sum();
    }

    @ParameterizedTest
    @EnumSource(Matchup.class)
    void aStoryChangesNothingElseOfTheAnswer(Matchup matchup) {
        EncounterResult plain = simulate(matchup, 50, false);
        EncounterResult told = simulate(matchup, 50, true);
        assertThat(plain.story()).isNull();
        assertThat(told.story()).isNotNull();
        assertThat(told).usingRecursiveComparison().ignoringFields("story").isEqualTo(plain);
    }

    @Test
    void aMemberNamedLikeAMonsterOfTheFightHasNoStory() {
        List<PartyMemberSpec> party = List.of(new PartyMemberSpec.Filler("ogre", Role.TANK));
        EncounterCommand command = new EncounterCommand(3, party, List.of(group("ogre", 1)), null, null, 1, 1L, 30, false, 0, null, true);
        assertThatThrownBy(() -> service.simulate(command))
                .isInstanceOf(UnprocessableException.class)
                .hasMessageContaining("slug of a monster");
    }
}
