package org.omnomnom.dnd.sim.application.encounter;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Predicate;
import java.util.function.ToIntFunction;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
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
import org.omnomnom.dnd.sim.domain.core.Side;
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
        return simulate(matchup, runs, 30, story);
    }

    private static EncounterResult simulate(Matchup matchup, int runs, int roundCap, boolean story) {
        return service.simulate(new EncounterCommand(null, matchup.party, matchup.enemies, null, null, runs, 1L, roundCap,
                false, 0, null, story));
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
        assertThat(linked(close, link -> true, Story.Link::turnsTaken)).isPositive();
        assertThat(linked(close, link -> true, Story.Link::kills)).isPositive();
        assertThat(linked(big, link -> true, Story.Link::healing)).isPositive();
        assertThat(linked(big, link -> true, Story.Link::raised)).isPositive();
        assertThat(big.deeds()).extracting(Story.Deed::big).contains(true, false);
    }

    private static int linked(Story story, Predicate<Story.Link> which, ToIntFunction<Story.Link> number) {
        return story.links().stream().filter(which).mapToInt(number).sum();
    }

    @ParameterizedTest
    @EnumSource(Matchup.class)
    void theLinksAndDeedsAddUpToWhatTheNodesSay(Matchup matchup) {
        Story story = simulate(matchup, RUNS, true).story();
        Set<String> monsters = matchup.enemies.stream().map(EncounterCommand.EnemyGroup::monsterSlug).collect(Collectors.toSet());
        story.nodes().forEach((id, node) -> {
            Predicate<Story.Link> from = link -> link.from().equals(id);
            Predicate<Story.Link> into = link -> link.to().equals(id);
            Predicate<Story.Link> across = link -> monsters.contains(link.from()) != monsters.contains(link.to());
            int deeds = story.deeds().stream().filter(deed -> deed.by().equals(id)).mapToInt(Story.Deed::damage).sum();
            assertThat(linked(story, into, Story.Link::damage)).as("damage into %s", id).isEqualTo(node.hpLost());
            assertThat(linked(story, from, Story.Link::damage)).as("damage from %s", id).isEqualTo(deeds);
            assertThat(linked(story, from.and(across), Story.Link::toZero)).as("brought down by %s", id).isEqualTo(node.broughtDown());
            assertThat(linked(story, into, Story.Link::toZero)).as("falls of %s", id).isEqualTo(node.fallen());
            assertThat(linked(story, into, Story.Link::turnsTaken)).as("turns taken from %s", id).isBetween(0, node.lost());
        });
        assertThat(story.links()).isNotEmpty().allSatisfy(link -> {
            assertThat(story.nodes()).containsKeys(link.from(), link.to());
            assertThat(IntStream.of(link.damage(), link.toZero(), link.kills(), link.healing(), link.raised(), link.turnsTaken())
                            .sum())
                    .isPositive();
        });
        assertThat(story.links()).extracting(link -> link.from() + ">" + link.to()).isNotEmpty().doesNotHaveDuplicates();
        assertThat(story.deeds()).extracting(deed -> deed.by() + ":" + deed.name()).isNotEmpty().doesNotHaveDuplicates();
        assertThat(story.deeds()).extracting(Story.Deed::name).isNotEmpty().doesNotContain(StoryWatch.UNNAMED);
    }

    /** With a cap of 12 rounds, the last entry of each array is the end of every fight in it. */
    @ParameterizedTest
    @EnumSource(Matchup.class)
    void theHitPointsEndAtWhatTheLinksLeave(Matchup matchup) {
        Story story = simulate(matchup, RUNS, 12, true).story();
        Set<String> monsters = matchup.enemies.stream().map(EncounterCommand.EnemyGroup::monsterSlug).collect(Collectors.toSet());
        Story.Hp hp = story.hp();
        List<Story.Course> courses = List.of(hp.won(), hp.lost(), hp.undecided());
        List<Integer> ladder = story.ladder();
        assertThat(courses).extracting(Story.Course::fights)
                .containsExactly(ladder.get(0) + ladder.get(1) + ladder.get(2), ladder.get(4) + ladder.get(5), ladder.get(3));
        for (Story.Course course : courses) {
            assertThat(course.party()).hasSameSizeAs(course.monsters()).hasSizeLessThanOrEqualTo(StoryCourse.LENGTH);
            if (course.fights() > 0) {
                assertThat(course.party()).startsWith(course.fights() * hp.hpMax().party());
                assertThat(course.monsters()).startsWith(course.fights() * hp.hpMax().monsters());
            }
        }
        Predicate<Story.Link> party = link -> !monsters.contains(link.to());
        Predicate<Story.Link> foes = party.negate();
        assertThat(courses.stream().mapToInt(course -> last(course.party())).sum())
                .isEqualTo(RUNS * hp.hpMax().party() - linked(story, party, Story.Link::damage)
                        + linked(story, party, Story.Link::healing));
        assertThat(courses.stream().mapToInt(course -> last(course.monsters())).sum())
                .isEqualTo(RUNS * hp.hpMax().monsters() - linked(story, foes, Story.Link::damage)
                        + linked(story, foes, Story.Link::healing));
    }

    private static int last(List<Integer> values) {
        return values.isEmpty() ? 0 : values.getLast();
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

    @ParameterizedTest
    @EnumSource(Matchup.class)
    void theFactsNeverPassWhatTheyAreDividedBy(Matchup matchup) {
        Story story = simulate(matchup, RUNS, true).story();
        Map<String, Map<List<String>, List<Integer>>> facts = story.facts().stream()
                .collect(Collectors.groupingBy(Story.Fact::kind, Collectors.toMap(f -> List.of(f.a(), f.b()), Story.Fact::n)));
        assertThat(facts).containsKeys("before", "open", "landed");
        assertThat(story.facts()).hasSizeLessThanOrEqualTo(StoryFacts.MOST);
        story.nodes().forEach((name, node) -> {
            List<Integer> opened = story.facts().stream()
                    .filter(f -> f.kind().equals("open") && f.a().equals(name))
                    .map(Story.Fact::n)
                    .reduce(NONE, StoryFightTest::added);
            assertWithin(opened, node.firstTurn(), "openings of " + name);
        });
        facts.get("landed").forEach((pair, n) -> assertWithin(n, facts.get("open").get(pair), "landed " + pair));
        facts.getOrDefault("caught2", Map.of())
                .forEach((pair, n) -> assertWithin(n, facts.get("landed").get(pair), "caught2 " + pair));
        facts.get("before").forEach((pair, n) -> assertWithin(n, story.ladder(), "before " + pair));
    }

    private static final List<Integer> NONE = List.of(0, 0, 0, 0, 0, 0);

    private static List<Integer> added(List<Integer> a, List<Integer> b) {
        return IntStream.range(0, a.size()).mapToObj(i -> a.get(i) + b.get(i)).toList();
    }

    private static void assertWithin(List<Integer> n, List<Integer> limit, String what) {
        assertThat(limit).as(what).hasSize(6);
        assertThat(IntStream.range(0, 6).filter(i -> n.get(i) > limit.get(i)).boxed().toList()).as(what).isEmpty();
    }

    @ParameterizedTest
    @EnumSource(Matchup.class)
    void theCourseFitsTheRoundsInWhichTheFightsEnded(Matchup matchup) {
        Story story = simulate(matchup, RUNS, true).story();
        int enough = RUNS / 20;
        Map<Integer, Integer> ended = new TreeMap<>();
        for (Map<Integer, Integer> part : List.of(story.endedIn().won(), story.endedIn().lost(), story.endedIn().undecided())) {
            part.forEach((round, fights) -> ended.merge(round, fights, Integer::sum));
        }
        ended.entrySet().removeIf(e -> e.getKey() > 12 || e.getValue() < enough);
        assertThat(story.course().stream()
                        .filter(m -> m.what().equals("ended"))
                        .collect(Collectors.toMap(Story.Moment::round, Story.Moment::fights)))
                .isNotEmpty()
                .isEqualTo(ended);
        assertThat(story.course().stream()
                        .filter(m -> m.what().equals("firstTurn"))
                        .mapToInt(Story.Moment::fights)
                        .sum())
                .isBetween(1, RUNS);
        assertThat(story.course()).isNotEmpty().hasSizeLessThanOrEqualTo(StoryHappenings.MOST).allSatisfy(m -> {
            assertThat(m.fights()).isBetween(enough, RUNS);
            assertThat(m.round()).isBetween(1, 12);
        });
        assertThat(story.course()).extracting(m -> m.what() + ":" + m.who() + ":" + m.deed() + ":" + m.round())
                .isNotEmpty()
                .doesNotHaveDuplicates();
        assertThat(story.course()).extracting(Story.Moment::round).isNotEmpty().isSorted();
    }

    @ParameterizedTest
    @EnumSource(Matchup.class)
    void anExampleFightPlayedOnItsOwnEndsAsItWasTold(Matchup matchup) {
        Story story = simulate(matchup, RUNS, true).story();
        assertThat(story.examples()).extracting(Story.Example::step)
                .containsExactlyElementsOf(IntStream.range(0, 6).filter(i -> story.ladder().get(i) > 0).boxed().toList());
        for (Story.Example example : story.examples()) {
            EncounterResult.CombatLog log = service.simulate(new EncounterCommand(null, matchup.party, matchup.enemies, null, null,
                            RUNS, example.seed(), 30, true, example.run(), null, false))
                    .log();
            assertThat(log.runIndex()).isEqualTo(example.run());
            assertThat(log.rounds()).isEqualTo(example.rounds());
            assertThat(log.winner()).isEqualTo(example.step() < 3 ? Side.PARTY : example.step() > 3 ? Side.ENEMY : null);
        }
    }

    /** Studied Attacks leaves something on whatever a fighter of level 13 misses, and a miss has not landed all the same. */
    @Test
    void theOpeningsOfAFighterOfLevelThirteenDoNotAllLand() {
        List<PartyMemberSpec> party = List.of(new PartyMemberSpec.Hero(null, null, 13, null, null, GenomeInput.of(BuildClass.FIGHTER)),
                new PartyMemberSpec.Hero(null, null, 13, null, null, GenomeInput.of(BuildClass.CLERIC)));
        List<EncounterCommand.EnemyGroup> enemies = List.of(group("adult-black-dragon", 1), group("ogre", 3));
        Story story = service.simulate(new EncounterCommand(null, party, enemies, null, null, 100, 5L, 30, false, 0, null, true))
                .story();
        assertThat(openingsOfTheFirstHero(story, "landed")).isPositive().isLessThan(openingsOfTheFirstHero(story, "open"));
    }

    private static int openingsOfTheFirstHero(Story story, String kind) {
        return story.facts().stream()
                .filter(f -> f.kind().equals(kind) && f.a().equals("hero"))
                .flatMap(f -> f.n().stream())
                .mapToInt(Integer::intValue)
                .sum();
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
