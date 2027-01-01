package org.omnomnom.dnd.sim.application.encounter;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.BiPredicate;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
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
import org.omnomnom.dnd.sim.domain.content.build.Role;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.opt.genome.BuildClass;

/**
 * The fights of a request told round by round, every one of them, against what the {@link Story} of the same request counts
 * and against the log and the examples of it.
 */
class ToldFightAgreementTest {

    private static final int RUNS = 60;
    private static final long SEED = 11;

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

    /** Parties and their enemies, each with the thing that it is there to show, and how a deed of a turn shows it. */
    enum Matchup {
        /** Knights, who parry. */
        REACTIONS(5, List.of(group("knight", 3)), (turn, d) -> d.outOfTurn() && "Parry".equals(d.name()), BuildClass.FIGHTER,
                BuildClass.ROGUE, BuildClass.CLERIC, BuildClass.MONK),
        /** A dragon with legendary actions. */
        LEGENDARY(13, List.of(group("adult-red-dragon", 1)), (turn, d) -> d.outOfTurn() && "Command".equals(d.name()),
                BuildClass.FIGHTER, BuildClass.CLERIC, BuildClass.WIZARD, BuildClass.PALADIN),
        /** The poison of a pit fiend's bite, which goes on in the turns of the bitten. */
        LASTING(13, List.of(group("pit-fiend", 1)),
                (turn, d) -> "Bite".equals(d.name()) && d.hits().stream().anyMatch(h -> h.on().equals(turn.id())), BuildClass.FIGHTER,
                BuildClass.CLERIC, BuildClass.WIZARD, BuildClass.PALADIN),
        /** A party that goes down and is brought up again. */
        RAISED(5, List.of(group("young-black-dragon", 1), group("wyvern", 1)),
                (turn, d) -> d.healed().stream().anyMatch(ToldFight.Healed::raised), BuildClass.CLERIC, BuildClass.PALADIN,
                BuildClass.DRUID, BuildClass.BARD),
        /** Breaths that catch the dragons' own side. */
        FRIENDS(9, List.of(group("young-red-dragon", 2)),
                (turn, d) -> "Fire Breath".equals(d.name()) && d.hits().stream().anyMatch(h -> h.on().startsWith("enemy")),
                BuildClass.BARBARIAN, BuildClass.MONK, BuildClass.WIZARD, BuildClass.CLERIC),
        /** A monk whose strike takes turns. */
        STUNNING(11, List.of(group("young-red-dragon", 2)),
                (turn, d) -> d.conditions().stream().anyMatch(h -> h.what() == Condition.STUNNED), BuildClass.MONK,
                BuildClass.BARBARIAN, BuildClass.PALADIN),
        /** Six against twenty. */
        CROWD(5, List.of(group("goblin-warrior", 12), group("worg", 8)), (turn, d) -> d.hits().stream().anyMatch(ToldFight.Hit::kill),
                BuildClass.BARBARIAN, BuildClass.BARD, BuildClass.CLERIC, BuildClass.WARLOCK, BuildClass.SORCERER, BuildClass.RANGER);

        private final List<PartyMemberSpec> party;
        private final List<EncounterCommand.EnemyGroup> enemies;
        private final BiPredicate<ToldFight.Turn, ToldFight.Deed> shows;

        Matchup(int level, List<EncounterCommand.EnemyGroup> enemies, BiPredicate<ToldFight.Turn, ToldFight.Deed> shows,
                BuildClass... classes) {
            this.party = Stream.of(classes)
                    .<PartyMemberSpec>map(c -> new PartyMemberSpec.Hero(null, null, level, roleOf(c), null, GenomeInput.of(c)))
                    .toList();
            this.enemies = enemies;
            this.shows = shows;
        }
    }

    private static Role roleOf(BuildClass c) {
        return switch (c) {
            case BARBARIAN, FIGHTER, PALADIN -> Role.TANK;
            case BARD -> Role.BUFFER;
            case CLERIC, DRUID -> Role.HEALER;
            case WIZARD, MONK -> Role.CONTROLLER;
            case ROGUE, SORCERER -> Role.BURST;
            case RANGER, WARLOCK -> Role.SUSTAINED_DPS;
        };
    }

    private static EncounterCommand.EnemyGroup group(String slug, int count) {
        return new EncounterCommand.EnemyGroup(slug, count);
    }

    private static EncounterResult simulate(Matchup matchup, int runs, boolean log, int logRun, boolean story, List<FightPick> picks) {
        return service.simulate(new EncounterCommand(null, matchup.party, matchup.enemies, null, null, runs, SEED, 30, log, logRun,
                null, story, picks));
    }

    /** All runs of a request of {@link #RUNS}, asked for three at a time with one run, as a page would. */
    private static List<ToldFight> allToldOf(Matchup matchup) {
        List<ToldFight> fights = new ArrayList<>();
        for (int from = 0; from < RUNS; from += 3) {
            List<FightPick> picks = IntStream.range(from, from + 3).mapToObj(run -> new FightPick(SEED, run)).toList();
            fights.addAll(simulate(matchup, 1, false, 0, false, picks).storyFights());
        }
        return fights;
    }

    /** What the fights add up to, under the names that a story gives its nodes and links. */
    private static final class Sums {
        private final Map<String, int[]> links = new TreeMap<>();
        private final Map<String, int[]> turns = new TreeMap<>();

        /** damage, toZero, kills, healing, raised, turnsTaken */
        private int[] link(String from, String to) {
            return links.computeIfAbsent(from + " > " + to, k -> new int[6]);
        }

        private void add(ToldFight fight) {
            fight.rounds().stream().flatMap(r -> r.turns().stream()).forEach(turn -> add(fight, turn));
        }

        private void add(ToldFight fight, ToldFight.Turn turn) {
            String node = fight.creatures().get(turn.id()).node();
            turns.computeIfAbsent(node, k -> new int[ToldFight.TurnKind.values().length])[turn.kind().ordinal()]++;
            if (turn.lostTo() != null
                    && fight.creatures().get(turn.lostTo().by()).side() != fight.creatures().get(turn.id()).side()) {
                link(fight.creatures().get(turn.lostTo().by()).node(), node)[5]++;
            }
            for (ToldFight.Deed deed : turn.deeds()) {
                String by = fight.creatures().get(deed.by()).node();
                for (ToldFight.Hit hit : deed.hits()) {
                    int[] sums = link(by, fight.creatures().get(hit.on()).node());
                    sums[0] += hit.taken();
                    sums[1] += hit.toZero() ? 1 : 0;
                    sums[2] += hit.kill() ? 1 : 0;
                }
                for (ToldFight.Healed healed : deed.healed()) {
                    int[] sums = link(by, fight.creatures().get(healed.on()).node());
                    sums[3] += healed.amount();
                    sums[4] += healed.raised() ? 1 : 0;
                }
            }
        }
    }

    private static Map<String, List<Integer>> listed(Map<String, int[]> sums) {
        Map<String, List<Integer>> listed = new TreeMap<>();
        sums.forEach((key, n) -> {
            List<Integer> values = IntStream.of(n).boxed().toList();
            if (values.stream().anyMatch(v -> v != 0)) {
                listed.put(key, values);
            }
        });
        return listed;
    }

    @ParameterizedTest
    @EnumSource
    void eachMatchupShowsWhatItIsThereFor(Matchup matchup) {
        assertThat(allToldOf(matchup).stream().flatMap(f -> f.rounds().stream()).flatMap(r -> r.turns().stream()))
                .anyMatch(turn -> turn.deeds().stream().anyMatch(deed -> matchup.shows.test(turn, deed)));
    }

    @ParameterizedTest
    @EnumSource
    void theSumsOfTheToldFightsAreThoseOfTheStory(Matchup matchup) {
        EncounterResult whole = simulate(matchup, RUNS, false, 0, true, List.of());
        List<ToldFight> fights = allToldOf(matchup);
        Sums sums = new Sums();
        fights.forEach(sums::add);

        Map<String, int[]> links = new TreeMap<>();
        whole.story().links().forEach(l -> links.put(l.from() + " > " + l.to(),
                new int[] {l.damage(), l.toZero(), l.kills(), l.healing(), l.raised(), l.turnsTaken()}));
        assertThat(listed(sums.links)).isNotEmpty().isEqualTo(listed(links));

        Map<String, int[]> turns = new TreeMap<>();
        whole.story().nodes().forEach((id, n) -> turns.put(id,
                new int[] {n.attacked(), n.helpedOnly(), n.other(), n.lost(), n.down(), n.dead()}));
        assertThat(listed(sums.turns)).isNotEmpty().isEqualTo(listed(turns));
    }

    @ParameterizedTest
    @EnumSource
    void theHitPointsOfEveryRoundFollowFromTheHitsAndTheHealing(Matchup matchup) {
        List<ToldFight> fights = allToldOf(matchup);
        assertThat(fights).hasSize(RUNS);
        for (ToldFight fight : fights) {
            assertThat(fight.rounds()).hasSize(fight.roundCount()).isNotEmpty();
            Map<String, Integer> hp = new LinkedHashMap<>(fight.maxHp());
            for (ToldFight.Round round : fight.rounds()) {
                round.turns().stream().flatMap(t -> t.deeds().stream()).forEach(deed -> {
                    deed.hits().forEach(hit -> hp.merge(hit.on(), -hit.taken(), Integer::sum));
                    deed.healed().forEach(healed -> hp.merge(healed.on(), healed.amount(), Integer::sum));
                });
                assertThat(round.hpAtEnd()).as("%s round %d of run %d", matchup, round.round(), fight.run()).isEqualTo(hp);
            }
        }
    }

    /**
     * A creature that is dead or down does nothing in its turn but get up by its death saving throw. Once up, it may still
     * answer, out of turn, what another then does.
     */
    @ParameterizedTest
    @EnumSource
    void theFallenDoNothingInTheirTurns(Matchup matchup) {
        List<ToldFight.Turn> fallen = allToldOf(matchup).stream()
                .flatMap(f -> f.rounds().stream())
                .flatMap(r -> r.turns().stream())
                .filter(t -> t.kind() == ToldFight.TurnKind.DOWN || t.kind() == ToldFight.TurnKind.DEAD)
                .toList();
        assertThat(fallen).isNotEmpty();
        assertThat(fallen.stream().flatMap(ToldFightAgreementTest::barredToTheFallen)).isEmpty();
    }

    private static Stream<ToldFight.Deed> barredToTheFallen(ToldFight.Turn turn) {
        List<ToldFight.Deed> barred = new ArrayList<>();
        boolean up = false;
        boolean mayAnswer = false;
        for (ToldFight.Deed deed : turn.deeds()) {
            if (!deed.by().equals(turn.id())) {
                mayAnswer = up;
            } else if ("Death Saving Throw".equals(deed.name())) {
                up = true;
            } else if (!mayAnswer || !deed.outOfTurn()) {
                barred.add(deed);
            }
        }
        return barred.stream();
    }

    private static Stream<ToldFight.Turn> turnsOf(Matchup matchup) {
        return allToldOf(matchup).stream().flatMap(f -> f.rounds().stream()).flatMap(r -> r.turns().stream());
    }

    @ParameterizedTest
    @EnumSource
    void everyNameIsOneToShow(Matchup matchup) {
        List<String> names = turnsOf(matchup)
                .flatMap(turn -> Stream.concat(
                        Stream.ofNullable(turn.lostTo()).map(ToldFight.LostTo::with).filter(Objects::nonNull),
                        turn.deeds().stream().map(ToldFight.Deed::name)))
                .distinct()
                .toList();
        // A code is all in lower case; a name to show is not.
        assertThat(names).isNotEmpty().noneMatch(name -> name.equals(name.toLowerCase(Locale.ROOT)));
    }

    /** The engine puts this one on its target under the code of the feature. */
    @Test
    void theTurnThatAMonksStrikeTakesSaysSoByName() {
        assertThat(turnsOf(Matchup.STUNNING).map(ToldFight.Turn::lostTo).filter(Objects::nonNull).map(ToldFight.LostTo::with))
                .contains("Stunning Strike");
    }

    /** What a deed says was used is what the story counts a use of. */
    @ParameterizedTest
    @EnumSource
    void whatIsToldAsUsedIsWhatTheStoryCountsUsesOf(Matchup matchup) {
        Set<String> counted = simulate(matchup, RUNS, false, 0, true, List.of()).story().deeds().stream()
                .filter(d -> d.uses() > 0)
                .map(d -> d.by() + ": " + d.name())
                .collect(Collectors.toCollection(TreeSet::new));
        Set<String> told = new TreeSet<>();
        for (ToldFight fight : allToldOf(matchup)) {
            fight.rounds().stream()
                    .flatMap(r -> r.turns().stream())
                    .flatMap(t -> t.deeds().stream())
                    .filter(ToldFight.Deed::used)
                    .forEach(d -> told.add(fight.creatures().get(d.by()).node() + ": " + d.name()));
        }
        assertThat(told).isNotEmpty().isEqualTo(counted);
    }

    @ParameterizedTest
    @EnumSource
    void winnerRoundsAndEndingAreThoseOfTheExamplesAndOfTheLog(Matchup matchup) {
        Story story = simulate(matchup, RUNS, false, 0, true, List.of()).story();
        assertThat(story.examples()).isNotEmpty();
        Map<Integer, ToldFight> told = new HashMap<>();
        allToldOf(matchup).forEach(f -> told.put(f.run(), f));
        for (Story.Example example : story.examples()) {
            ToldFight fight = told.get(example.run());
            assertThat(fight).extracting(ToldFight::ending, ToldFight::roundCount).containsExactly(example.step(), example.rounds());
        }
        for (int run : List.of(0, 7, RUNS - 1)) {
            EncounterResult.CombatLog log = simulate(matchup, RUNS, true, run, false, List.of()).log();
            ToldFight fight = told.get(run);
            assertThat(fight).extracting(ToldFight::winner, ToldFight::roundCount).containsExactly(log.winner(), log.rounds());
            assertThat(fight.order()).isEqualTo(log.events().stream()
                    .filter(CombatEvent.Initiative.class::isInstance)
                    .map(CombatEvent.Initiative.class::cast)
                    .flatMap(i -> i.order().stream().map(CombatEvent.Initiative.Entry::id))
                    .toList());
        }
    }

}
