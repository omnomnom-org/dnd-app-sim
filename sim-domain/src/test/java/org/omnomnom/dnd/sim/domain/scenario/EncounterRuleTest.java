package org.omnomnom.dnd.sim.domain.scenario;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.omnomnom.dnd.sim.adapter.out.content.SqliteContentSource;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterCatalog;
import org.omnomnom.dnd.sim.domain.scenario.EncounterRule.Ask;
import org.omnomnom.dnd.sim.domain.scenario.EncounterRule.Pick;
import org.omnomnom.dnd.sim.domain.scenario.EncounterRule.Plan;
import org.omnomnom.dnd.sim.domain.scenario.MonsterRoster.Kind;

/**
 * The rule on a small roster whose XP values are easy to add up: goblin minion 25 (ranged); goblin warrior and
 * skeleton 50 (ranged), wolf 50 (melee); black bear 100 (melee); bugbear warrior 200 (ranged); ogre 450 (ranged),
 * berserker 450 (melee), black dragon wyrmling 450 (area); remorhaz 7,200 (melee); adult white dragon 10,000 (area,
 * legendary).
 */
class EncounterRuleTest {

    private static final List<Kind> MELEE_FIRST = List.of(Kind.MELEE, Kind.RANGED, Kind.AREA);
    private static final List<Kind> RANGED_FIRST = List.of(Kind.RANGED, Kind.MELEE, Kind.AREA);
    private static final List<Kind> AREA_FIRST = List.of(Kind.AREA, Kind.RANGED, Kind.MELEE);
    private static final int NO_CEILING = Integer.MAX_VALUE;
    private static final List<Difficulty> EASY_TO_MODERATE = List.of(Difficulty.EASY, Difficulty.LOW, Difficulty.MODERATE);
    private static final List<Difficulty> MODERATE_AND_HIGH = List.of(Difficulty.MODERATE, Difficulty.HIGH);

    static SqliteContentSource source;
    static MonsterRoster small;
    static MonsterRoster full;

    @BeforeAll
    static void open() {
        source = SqliteContentSource.open();
        MonsterCatalog monsters = MonsterCatalog.load(source);
        Map<Double, Integer> xpByCr = source.xpByChallengeRating();
        small = MonsterRoster.of(List.of("goblin-minion", "goblin-warrior", "skeleton", "wolf", "black-bear", "bugbear-warrior", "ogre", "berserker",
                "black-dragon-wyrmling", "remorhaz", "adult-white-dragon").stream().map(monsters::require).toList(), xpByCr);
        full = MonsterRoster.load(monsters, xpByCr);
    }

    @AfterAll
    static void close() {
        source.close();
    }

    private static String describe(Optional<Pick> pick) {
        return pick.map(p -> p.count() + " " + p.entry().monster().slug()).orElse("nothing");
    }

    private static String describe(List<Pick> picks) {
        return picks.stream().map(p -> p.count() + " " + p.entry().monster().slug()).toList().toString();
    }

    private static List<String> ids(List<Plan> library) {
        return library.stream().map(Plan::id).toList();
    }

    @Test
    void theMostXpWithinTheBudgetAndTheCountRangeWins() {
        // 2 or 3 of one monster within 150: three goblin warriors spend it all; two black bears would be 200.
        assertThat(describe(EncounterRule.choose(small, 150, new Ask(2, 3, RANGED_FIRST, false), 0, NO_CEILING))).isEqualTo("3 goblin-warrior");
        // Within 1,000 the count stays in its range: two ogres (900), not four bugbears (800) and not one of anything.
        assertThat(describe(EncounterRule.choose(small, 1000, new Ask(2, 3, RANGED_FIRST, false), 0, NO_CEILING))).isEqualTo("2 ogre");
        // One XP short of two ogres: three bugbear warriors (600).
        assertThat(describe(EncounterRule.choose(small, 899, new Ask(2, 3, RANGED_FIRST, false), 0, NO_CEILING))).isEqualTo("3 bugbear-warrior");
        // The budget is a limit that may be met exactly and never passed.
        assertThat(describe(EncounterRule.choose(small, 900, new Ask(2, 2, RANGED_FIRST, false), 0, NO_CEILING))).isEqualTo("2 ogre");
    }

    @Test
    void ofEqualSpendTheBiggerMonsterWins() {
        // 100 XP as four minions, two goblin warriors or one black bear: the bear.
        assertThat(describe(EncounterRule.choose(small, 100, new Ask(1, 4, MELEE_FIRST, false), 0, NO_CEILING))).isEqualTo("1 black-bear");
        // With at least two, the bear is out: two of the 50s, not four of the 25s.
        assertThat(describe(EncounterRule.choose(small, 100, new Ask(2, 4, MELEE_FIRST, false), 0, NO_CEILING))).isEqualTo("2 wolf");
    }

    @Test
    void theKindWantedAndTheRotationChooseAmongMonstersOfOneXp() {
        assertThat(describe(EncounterRule.choose(small, 450, new Ask(1, 1, MELEE_FIRST, false), 0, NO_CEILING))).isEqualTo("1 berserker");
        assertThat(describe(EncounterRule.choose(small, 450, new Ask(1, 1, RANGED_FIRST, false), 0, NO_CEILING))).isEqualTo("1 ogre");
        assertThat(describe(EncounterRule.choose(small, 450, new Ask(1, 1, AREA_FIRST, false), 0, NO_CEILING))).isEqualTo("1 black-dragon-wyrmling");
        // No area monster at 50 XP: the next kind wanted. Two ranged ones there: the rotation takes them in turn.
        assertThat(describe(EncounterRule.choose(small, 50, new Ask(1, 1, AREA_FIRST, false), 0, NO_CEILING))).isEqualTo("1 goblin-warrior");
        assertThat(describe(EncounterRule.choose(small, 50, new Ask(1, 1, AREA_FIRST, false), 1, NO_CEILING))).isEqualTo("1 skeleton");
        assertThat(describe(EncounterRule.choose(small, 50, new Ask(1, 1, AREA_FIRST, false), 2, NO_CEILING))).isEqualTo("1 goblin-warrior");
        assertThat(describe(EncounterRule.choose(small, 50, new Ask(1, 1, MELEE_FIRST, false), 3, NO_CEILING))).isEqualTo("1 wolf");
    }

    @Test
    void aLegendaryMonsterStandsAloneOrLeadsAndNeverFillsAPack() {
        assertThat(describe(EncounterRule.choose(small, 30_000, new Ask(2, 3, MELEE_FIRST, false), 0, NO_CEILING))).isEqualTo("3 remorhaz");
        assertThat(describe(EncounterRule.choose(small, 30_000, new Ask(2, 3, MELEE_FIRST, true), 0, NO_CEILING))).isEqualTo("3 adult-white-dragon");
        assertThat(describe(EncounterRule.picks(small, Shape.SINGLE, 12_000, true, 1, 0))).isEqualTo("[1 adult-white-dragon]");
        assertThat(describe(EncounterRule.picks(small, Shape.PACK, 30_000, true, 1, 0))).isEqualTo("[3 remorhaz]");
        assertThat(describe(EncounterRule.picks(small, Shape.SWARM, 60_000, true, 1, 0))).isEqualTo("[5 remorhaz]");
        assertThat(describe(EncounterRule.picks(small, Shape.MIXED, 30_000, true, 1, 0))).isEqualTo("[1 adult-white-dragon, 2 remorhaz]");
    }

    @Test
    void nothingFitsABudgetBelowTheCheapestMonsterOrBelowTheCeiling() {
        assertThat(EncounterRule.choose(small, 24, new Ask(1, 5, MELEE_FIRST, true), 0, NO_CEILING)).isEmpty();
        assertThat(EncounterRule.choose(small, 99, new Ask(4, 5, MELEE_FIRST, true), 0, NO_CEILING)).isEmpty();
        // Under a ceiling of 50 only the 25s count; under 25, nothing.
        assertThat(describe(EncounterRule.choose(small, 1000, new Ask(1, 3, MELEE_FIRST, true), 0, 50))).isEqualTo("3 goblin-minion");
        assertThat(EncounterRule.choose(small, 1000, new Ask(1, 3, MELEE_FIRST, true), 0, 25)).isEmpty();
        assertThat(EncounterRule.picks(small, Shape.SWARM, 99, true, 1, 0)).isEmpty();
    }

    @Test
    void aMixedEncounterHasALeaderOfAtMostHalfTheBudgetAndLesserFollowers() {
        // 900: the leader may take 450 (the wyrmling, an area monster first); 450 are left for two or three lesser: two bugbears.
        assertThat(describe(EncounterRule.picks(small, Shape.MIXED, 900, true, 1, 0))).isEqualTo("[1 black-dragon-wyrmling, 2 bugbear-warrior]");
        // 899: half is 449, so the leader is a bugbear warrior (200), and its followers are lesser than it: three black bears.
        assertThat(describe(EncounterRule.picks(small, Shape.MIXED, 899, true, 1, 0))).isEqualTo("[1 bugbear-warrior, 3 black-bear]");
        // 100: a leader of 50 and two of 25. 75: the leader would be a minion, and nothing is lesser than a minion.
        assertThat(describe(EncounterRule.picks(small, Shape.MIXED, 100, true, 1, 0))).isEqualTo("[1 goblin-warrior, 2 goblin-minion]");
        assertThat(EncounterRule.picks(small, Shape.MIXED, 75, true, 1, 0)).isEmpty();
    }

    @Test
    void aPartysCountsGrowWithItsSize() {
        // A pack is one to one and a half a member, a swarm two to three a member, a mixed encounter a leader and a pack's count.
        assertThat(describe(EncounterRule.picks(small, Shape.PACK, 100_000, false, 4, 0))).isEqualTo("[6 remorhaz]");
        assertThat(describe(EncounterRule.picks(small, Shape.PACK, 100_000, false, 3, 0))).isEqualTo("[4 remorhaz]");
        assertThat(describe(EncounterRule.picks(small, Shape.PACK, 1800, false, 4, 0))).isEqualTo("[4 berserker]");
        assertThat(describe(EncounterRule.picks(small, Shape.PACK, 1799, false, 4, 0))).isEqualTo("[6 bugbear-warrior]");
        assertThat(describe(EncounterRule.picks(small, Shape.SWARM, 100_000, false, 4, 0))).isEqualTo("[12 remorhaz]");
        assertThat(describe(EncounterRule.picks(small, Shape.SWARM, 1600, false, 4, 0))).isEqualTo("[8 bugbear-warrior]");
        assertThat(describe(EncounterRule.picks(small, Shape.SWARM, 1599, false, 4, 0))).isEqualTo("[12 black-bear]");
        assertThat(describe(EncounterRule.picks(small, Shape.MIXED, 30_000, false, 4, 0))).isEqualTo("[1 adult-white-dragon, 6 berserker]");
    }

    @Test
    void aLabelIsHonestOnlyAboveTheBudgetOfTheStepBelow() {
        // Level 5, one character: Easy 250, Low 500, Moderate 750.
        assertThat(EncounterRule.honest(5, Difficulty.MODERATE, 1, 500)).isFalse();
        assertThat(EncounterRule.honest(5, Difficulty.MODERATE, 1, 501)).isTrue();
        assertThat(EncounterRule.honest(5, Difficulty.LOW, 1, 250)).isFalse();
        assertThat(EncounterRule.honest(5, Difficulty.LOW, 1, 251)).isTrue();
        assertThat(EncounterRule.honest(5, Difficulty.EASY, 1, 1)).isTrue();
        // For a party the floor is the party's: four characters, Moderate 3,000.
        assertThat(EncounterRule.honest(5, Difficulty.HIGH, 4, 3000)).isFalse();
        assertThat(EncounterRule.honest(5, Difficulty.HIGH, 4, 3001)).isTrue();
    }

    @Test
    void aLibraryLeavesOutWhatTheBudgetCannotAffordAndWhatWouldBeMislabelled() {
        List<Plan> three = EncounterRule.soloLibrary(full, 3, EASY_TO_MODERATE);
        // 75 XP buys no four monsters and no leader with lesser followers.
        assertThat(ids(three)).hasSize(10).doesNotContain("solo-l3-swarm-easy", "solo-l3-mixed-easy")
                .contains("solo-l3-single-easy", "solo-l3-pack-easy", "solo-l3-swarm-low", "solo-l3-mixed-low");
        List<Plan> five = EncounterRule.soloLibrary(full, 5, EASY_TO_MODERATE);
        // At 750 a swarm and a mixed encounter cannot spend more than Low's 500: they would be Low fights called Moderate.
        assertThat(ids(five)).hasSize(10).doesNotContain("solo-l5-swarm-moderate", "solo-l5-mixed-moderate")
                .contains("solo-l5-swarm-low", "solo-l5-mixed-low", "solo-l5-single-moderate", "solo-l5-pack-moderate");
        assertThat(EncounterRule.soloLibrary(full, 11, EASY_TO_MODERATE)).hasSize(12);
        assertThat(EncounterRule.soloLibrary(full, 17, EASY_TO_MODERATE)).hasSize(12);
    }

    @Test
    void aLoneHeroOfLevelsThreeFiveAndElevenMeetsHighAsWell() {
        // The library as it is built: what High adds comes on top of the fights of the lower difficulties, and takes none away.
        for (int level : new int[] {3, 5, 11}) {
            List<String> without = ids(EncounterRule.soloLibrary(full, level, EASY_TO_MODERATE));
            List<String> with = ids(EncounterRule.soloLibrary(full, level, ScenarioLibrary.difficulties(level)));
            assertThat(with).containsAll(without).contains("solo-l" + level + "-pack-high", "solo-l" + level + "-swarm-high",
                    "solo-l" + level + "-mixed-high");
        }
        assertThat(ids(EncounterRule.soloLibrary(full, 13, ScenarioLibrary.difficulties(13)))).isNotEmpty()
                .noneMatch(id -> id.endsWith("-high"));
    }

    @Test
    void aLoneHeroOfLevelSeventeenMeetsHighInThePlaceOfEasy() {
        List<String> with = ids(EncounterRule.soloLibrary(full, 17, ScenarioLibrary.difficulties(17)));
        assertThat(with).isNotEmpty()
                .contains("solo-l17-single-low", "solo-l17-pack-high", "solo-l17-swarm-high", "solo-l17-mixed-high")
                .noneMatch(id -> id.endsWith("-easy"));
    }

    private static List<List<Difficulty>> everySetOfDifficulties() {
        List<List<Difficulty>> sets = new ArrayList<>();
        Difficulty[] all = Difficulty.values();
        for (int mask = 1; mask < 1 << all.length; mask++) {
            List<Difficulty> set = new ArrayList<>();
            for (int i = 0; i < all.length; i++) {
                if ((mask & 1 << i) != 0) {
                    set.add(all[i]);
                }
            }
            sets.add(set);
        }
        return sets;
    }

    /**
     * The rule once had a second check, against an encounter with exactly the monsters of an earlier one. It could never
     * decide anything, so it is gone: two difficulties of one shape that take the same monsters spend the same XP, which
     * is within the lower budget, so the honest label already leaves the higher one out; and two shapes never take the
     * same monsters, their counts differ. Held here for every level, a lone hero and parties of one to six, every set
     * of difficulties, and two rosters.
     */
    @Test
    void noLibraryHoldsTwoEncountersOfTheSameMonsters() {
        List<List<Plan>> libraries = new ArrayList<>();
        for (MonsterRoster roster : List.of(full, small)) {
            for (int level = 1; level <= 20; level++) {
                for (List<Difficulty> set : everySetOfDifficulties()) {
                    libraries.add(EncounterRule.soloLibrary(roster, level, set));
                    for (int partySize = 1; partySize <= 6; partySize++) {
                        libraries.add(EncounterRule.partyLibrary(roster, level, partySize, set));
                    }
                }
            }
        }
        // Every choice of one difficulty or more, whatever their number is.
        int sets = (1 << Difficulty.values().length) - 1;
        assertThat(libraries).hasSize(2 * 20 * sets * 7);
        assertThat(libraries.stream().mapToInt(List::size).sum()).isGreaterThan(20_000);
        for (List<Plan> library : libraries) {
            assertThat(library.stream().map(plan -> plan.groups().stream().map(g -> g.count() + " " + g.monster().slug()).toList()))
                    .as(ids(library).toString()).doesNotHaveDuplicates();
        }
    }

    @Test
    void aLibraryIsOrderedByShapeThenDifficultyWhateverOrderTheDifficultiesAreGivenIn() {
        List<Plan> library = EncounterRule.soloLibrary(full, 11, List.of(Difficulty.MODERATE, Difficulty.EASY, Difficulty.LOW));
        assertThat(ids(library)).startsWith("solo-l11-single-easy", "solo-l11-single-low", "solo-l11-single-moderate", "solo-l11-pack-easy")
                .endsWith("solo-l11-mixed-moderate").isEqualTo(ids(EncounterRule.soloLibrary(full, 11, EASY_TO_MODERATE)));
        assertThat(ids(EncounterRule.partyLibrary(full, 11, 4, MODERATE_AND_HIGH))).containsExactly(
                "party-l11-pack-moderate", "party-l11-pack-high", "party-l11-swarm-moderate", "party-l11-swarm-high",
                "party-l11-mixed-moderate", "party-l11-mixed-high");
    }

    @Test
    void aPlanKnowsItsBudgetItsXpItsMapAndItsMonstersInPlacementOrder() {
        Plan mixed = EncounterRule.partyLibrary(full, 5, 4, MODERATE_AND_HIGH).stream()
                .filter(p -> p.id().equals("party-l5-mixed-moderate")).findFirst().orElseThrow();
        assertThat(mixed.budget()).isEqualTo(3000);
        assertThat(mixed.xp()).isEqualTo(1100 + 4 * 450);
        assertThat(mixed.mapId()).isEqualTo(Maps.PARTY_FIELD_ID);
        assertThat(mixed.partySize()).isEqualTo(4);
        assertThat(mixed.solo()).isFalse();
        assertThat(mixed.monsters()).extracting(m -> m.slug())
                .containsExactly("red-dragon-wyrmling", "polar-bear", "polar-bear", "polar-bear", "polar-bear");
        Plan single = EncounterRule.soloLibrary(full, 5, EASY_TO_MODERATE).get(0);
        assertThat(single.id()).isEqualTo("solo-l5-single-easy");
        assertThat(single.mapId()).isEqualTo(Maps.OPEN_FIELD_ID);
        assertThat(EncounterRule.soloMap(Shape.PACK)).isEqualTo(Maps.CORRIDOR_CHOKEPOINT_ID);
        assertThat(EncounterRule.soloMap(Shape.SWARM)).isEqualTo(Maps.OPEN_FIELD_ID);
        assertThat(EncounterRule.soloMap(Shape.MIXED)).isEqualTo(Maps.CORRIDOR_CHOKEPOINT_ID);
    }
}
