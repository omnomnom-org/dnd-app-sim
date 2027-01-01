package org.omnomnom.dnd.sim.domain.scenario;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.omnomnom.dnd.sim.adapter.out.content.SqliteContentSource;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.CombatantSpec;
import org.omnomnom.dnd.sim.domain.content.build.Fillers;
import org.omnomnom.dnd.sim.domain.content.build.Role;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterCatalog;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterTemplate;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.opt.genome.MartialCatalog;

/**
 * The maps, the libraries as they are loaded for a level and a party size, the day's fights and party assembly. What
 * the rule chooses is held by {@code EncounterRuleTest} and, scenario by scenario, by {@code LibraryGoldenTest}.
 */
class ScenarioTest {

    static SqliteContentSource source;
    static MonsterCatalog monsters;
    static Map<Integer, List<Scenario>> library;

    private static final List<Difficulty> EASY_TO_MODERATE = List.of(Difficulty.EASY, Difficulty.LOW, Difficulty.MODERATE);
    private static final List<Difficulty> EASY_TO_HIGH = List.of(Difficulty.EASY, Difficulty.LOW, Difficulty.MODERATE, Difficulty.HIGH);
    private static final List<Difficulty> LOW_TO_HIGH = List.of(Difficulty.LOW, Difficulty.MODERATE, Difficulty.HIGH);
    private static final List<Difficulty> MODERATE_AND_HIGH = List.of(Difficulty.MODERATE, Difficulty.HIGH);

    @BeforeAll
    static void open() {
        source = SqliteContentSource.open();
        monsters = MonsterCatalog.load(source);
        library = Map.of(
                3, ScenarioLibrary.load(monsters, source.xpByChallengeRating(), 3),
                5, ScenarioLibrary.load(monsters, source.xpByChallengeRating(), 5),
                11, ScenarioLibrary.load(monsters, source.xpByChallengeRating(), 11),
                17, ScenarioLibrary.load(monsters, source.xpByChallengeRating(), 17));
    }

    @AfterAll
    static void close() {
        source.close();
    }

    // ---- maps ----------------------------------------------------------------------------------

    @Test
    void openFieldIsPassableWithDistinctStartZones() {
        MapLayout m = Maps.OPEN_FIELD;
        assertThat(m.grid().isPassable(m.heroStart())).isTrue();
        m.enemyStarts().forEach(e -> assertThat(m.grid().isPassable(e)).isTrue());
        assertThat(m.heroStart()).isNotEqualTo(m.enemyStarts().get(0));
        assertThat(m.grid().width()).isEqualTo(16);
        assertThat(m.grid().height()).isEqualTo(12);
    }

    @Test
    void corridorHasAWallWithAOneCellDoorway() {
        MapLayout m = Maps.CORRIDOR_CHOKEPOINT;
        for (int y = 0; y < 9; y++) {
            assertThat(m.grid().isWall(Cell.of(8, y))).as("wall at y=%d", y).isEqualTo(y != 4);
        }
        assertThat(m.grid().isPassable(m.heroStart())).isTrue();
        m.enemyStarts().forEach(e -> assertThat(m.grid().isPassable(e)).isTrue());
    }

    @Test
    void everyRegisteredMapIsLookedUpById() {
        for (MapLayout m : Maps.all()) {
            assertThat(Maps.byId(m.id())).isSameAs(m);
        }
    }

    // ---- scenario library ----------------------------------------------------------------------

    private static Scenario solo(int level, String id) {
        return library.get(level).stream().filter(s -> s.id().equals(id)).findFirst().orElseThrow();
    }

    private static List<String> slugs(List<MonsterTemplate> plan) {
        return plan.stream().map(MonsterTemplate::slug).toList();
    }

    /**
     * Whether the rule makes no scenario of this id for a party of two to six: above High at level 5 it makes no pack for two or
     * three characters.
     */
    private static boolean leftOutForAParty(int size, String id) {
        return size <= 3 && id.equals("party-l5-pack-above-high");
    }

    /**
     * The shapes and difficulties that the rule makes no scenario of for a lone hero: nothing to buy, or nothing that the step
     * below would not have bought. Whether one is left out does not hang on the other difficulties of the set.
     */
    private static final Set<String> SOLO_LEFT_OUT = Set.of("solo-l3-single-high", "solo-l3-pack-above-high", "solo-l3-swarm-easy",
            "solo-l3-mixed-easy", "solo-l5-single-above-high", "solo-l5-swarm-moderate", "solo-l5-swarm-above-high",
            "solo-l5-mixed-moderate", "solo-l5-mixed-above-high");

    @Test
    void everyLevelHasItsOwnLibraryInAllFourShapes() {
        for (int level : new int[] {3, 5, 11, 17}) {
            List<Scenario> set = library.get(level);
            String prefix = "solo-l" + level + "-";
            assertThat(set).extracting(Scenario::id).containsExactlyInAnyOrderElementsOf(Stream.of(Shape.values())
                    .flatMap(shape -> ScenarioLibrary.difficulties(level).stream().map(d -> prefix + shape.code() + "-" + d.code()))
                    .filter(id -> !SOLO_LEFT_OUT.contains(id))
                    .toList());
            // No level plays another level's encounters: level 5 used to play the level 3 list.
            assertThat(set).isNotEmpty().allSatisfy(s -> {
                assertThat(s.id()).isEqualTo("solo-l" + level + "-" + s.shape().code() + "-" + s.difficulty().code());
                assertThat(s.level()).isEqualTo(level);
                assertThat(s.difficulty()).isIn(ScenarioLibrary.difficulties(level));
                assertThat(s.budget()).isEqualTo(XpBudget.perCharacter(level, s.difficulty()));
                assertThat(s.xp()).isPositive().isLessThanOrEqualTo(s.budget());
                assertThat(s.mapId()).isEqualTo(s.shape() == Shape.SINGLE || s.shape() == Shape.SWARM ? "open-field" : "corridor-chokepoint");
            });
            assertThat(set).extracting(Scenario::id).doesNotHaveDuplicates();
            assertThat(set.stream().map(Scenario::shape).collect(Collectors.toSet()))
                    .containsExactlyInAnyOrder(Shape.SINGLE, Shape.PACK, Shape.SWARM, Shape.MIXED);
        }
    }

    @Test
    void aScenariosXpIsThatOfItsMonstersAndItsLabelIsHonest() {
        Map<Double, Integer> xpByCr = source.xpByChallengeRating();
        for (List<Scenario> set : library.values()) {
            for (Scenario s : set) {
                assertThat(s.xp()).as(s.id()).isEqualTo(s.plan().stream().mapToInt(t -> xpByCr.get(t.cr())).sum());
                // More than the budget of the step below, or it would be that step's fight under a harder name.
                s.difficulty().below().ifPresent(below -> assertThat(s.xp()).as(s.id()).isGreaterThan(XpBudget.perCharacter(s.level(), below)));
            }
        }
        // Three of them written out: 150 XP at level 3 are three goblin warriors, 125 of it five minions; 700 of 750 an owlbear.
        assertThat(slugs(solo(3, "solo-l3-pack-low").plan())).containsExactly("goblin-warrior", "goblin-warrior", "goblin-warrior");
        assertThat(solo(3, "solo-l3-swarm-low").xp()).isEqualTo(125);
        assertThat(slugs(solo(3, "solo-l3-swarm-low").plan())).hasSize(5).containsOnly("goblin-minion");
        assertThat(slugs(solo(5, "solo-l5-single-moderate").plan())).containsExactly("owlbear");
        assertThat(slugs(solo(17, "solo-l17-mixed-moderate").plan())).containsExactly("giant-ape", "werebear-human", "werebear-human");
    }

    @Test
    void everyScenarioHasEnemiesOnPassableCells() {
        for (List<Scenario> set : library.values()) {
            for (Scenario s : set) {
                List<Combatant> enemies = s.spawnEnemies();
                assertThat(enemies).isNotEmpty().hasSizeLessThanOrEqualTo(5);
                for (Combatant e : enemies) {
                    assertThat(s.grid().isPassable(e.position())).isTrue();
                    assertThat(e.side()).isEqualTo(Side.ENEMY);
                }
                assertThat(enemies.stream().map(Combatant::id)).doesNotHaveDuplicates();
                assertThat(enemies.stream().map(Combatant::position)).isNotEmpty().hasSameSizeAs(enemies).doesNotHaveDuplicates()
                        .doesNotContain(s.heroStart());
            }
        }
    }

    @Test
    void spawnEnemiesProducesFreshFullHpCombatantsEachCall() {
        Scenario s = library.get(3).get(0);
        List<Combatant> a = s.spawnEnemies();
        a.get(0).takeDamage(1000);
        List<Combatant> b = s.spawnEnemies();
        assertThat(b.get(0).isConscious()).isTrue();
        assertThat(b.get(0).hp()).isEqualTo(b.get(0).maxHp());
    }

    @Test
    void highChallengeOpponentsKeepTheirMultiattack() {
        Combatant troll = solo(11, "solo-l11-single-low").spawnEnemies().get(0);
        assertThat(troll.name()).isEqualTo("Troll");
        assertThat(troll.attacks()).isNotEmpty();
        assertThat(troll.extraAttacks()).isEqualTo(2); // Rend x3
    }

    @Test
    void theSetOfDifficultiesGoesByTheLevel() {
        for (int level = 1; level <= 20; level++) {
            assertThat(ScenarioLibrary.difficulties(level)).as("solo, level %d", level).containsExactlyElementsOf(switch (level) {
                case 3, 5, 11 -> EASY_TO_HIGH;
                case 17 -> LOW_TO_HIGH;
                default -> EASY_TO_MODERATE;
            });
            assertThat(PartyScenarios.difficulties(level)).as("party, level %d", level).containsExactlyElementsOf(switch (level) {
                case 5, 11 -> List.of(Difficulty.HIGH, Difficulty.ABOVE_HIGH);
                case 17 -> List.of(Difficulty.HIGH);
                default -> MODERATE_AND_HIGH;
            });
        }
    }

    /**
     * A day goes by Easy, not by the set of the level's library: where that set reaches up to High, or starts above Easy
     * as at level 17, the day keeps the fights it had with Easy to Moderate.
     */
    @Test
    void theDayKeepsItsFightsAtEveryLevel() {
        MonsterRoster roster = MonsterRoster.load(monsters, source.xpByChallengeRating());
        for (int level = 1; level <= 20; level++) {
            List<EncounterRule.Plan> before = EncounterRule.soloLibrary(roster, level, EASY_TO_MODERATE);
            List<String> lowestOfEachShape = EncounterRule.SOLO_SHAPES.stream()
                    .flatMap(shape -> before.stream().filter(p -> p.shape() == shape).limit(1))
                    .map(EncounterRule.Plan::id)
                    .toList();
            assertThat(ScenarioLibrary.day(monsters, source.xpByChallengeRating(), level))
                    .as("level %d", level).extracting(Scenario::id).isNotEmpty().containsExactlyElementsOf(lowestOfEachShape);
        }
    }

    /**
     * What a library had and has no longer is retired, so a client is told so, and nothing that a library still has is.
     * The sets the libraries had before are written out here.
     */
    @Test
    void anIdThatALibraryHasNoLongerIsRetiredAndNoneThatItHasIs() {
        MonsterRoster roster = MonsterRoster.load(monsters, source.xpByChallengeRating());
        Set<String> had = new HashSet<>();
        Set<String> has = new HashSet<>();
        for (int level = 1; level <= 20; level++) {
            had.addAll(ids(EncounterRule.soloLibrary(roster, level, EASY_TO_MODERATE)));
            has.addAll(ids(EncounterRule.soloLibrary(roster, level, ScenarioLibrary.difficulties(level))));
            for (int size = 1; size <= 6; size++) {
                had.addAll(ids(EncounterRule.partyLibrary(roster, level, size, MODERATE_AND_HIGH)));
                has.addAll(ids(EncounterRule.partyLibrary(roster, level, size, PartyScenarios.difficulties(level))));
            }
        }
        assertThat(has).isNotEmpty().doesNotContainAnyElementsOf(RetiredScenarios.IDS);
        had.removeAll(has);
        assertThat(had).containsExactlyInAnyOrder("party-l5-pack-moderate", "party-l5-swarm-moderate", "party-l5-mixed-moderate",
                "party-l11-pack-moderate", "party-l11-swarm-moderate", "party-l11-mixed-moderate",
                "party-l17-pack-moderate", "party-l17-swarm-moderate", "party-l17-mixed-moderate",
                "solo-l17-single-easy", "solo-l17-pack-easy", "solo-l17-swarm-easy", "solo-l17-mixed-easy")
                .isSubsetOf(RetiredScenarios.IDS);
    }

    private static List<String> ids(List<EncounterRule.Plan> plans) {
        return plans.stream().map(EncounterRule.Plan::id).toList();
    }

    @Test
    void theDayIsOneFightOfEachShapeAtEasyOrTheLowestDifficultyThatMakesTheShape() {
        // 75 XP at level 3 buy no swarm and no leader with followers: those two shapes are met at Low.
        assertThat(day(3)).extracting(Scenario::id)
                .containsExactly("solo-l3-single-easy", "solo-l3-pack-easy", "solo-l3-swarm-low", "solo-l3-mixed-low");
        for (int level : new int[] {5, 11, 17}) {
            assertThat(day(level)).extracting(Scenario::id).containsExactly(
                    "solo-l" + level + "-single-easy", "solo-l" + level + "-pack-easy", "solo-l" + level + "-swarm-easy",
                    "solo-l" + level + "-mixed-easy");
        }
        // A library without a shape has a shorter day, and one without scenarios none.
        assertThat(ScenarioLibrary.lowestOfEachShape(library.get(5).subList(0, 3))).extracting(Scenario::id)
                .containsExactly("solo-l5-single-easy");
        assertThat(ScenarioLibrary.lowestOfEachShape(List.of())).isEmpty();
    }

    /** Level 17's library has no Easy: the day's four fights are in no library, and the optimizer's catalog plays them. */
    @Test
    void theDayOfLevelSeventeenKeepsTheEasyFightsThatItsLibraryHasNot() {
        assertThat(day(17)).extracting(s -> s.plan().stream().map(MonsterTemplate::slug).toList()).containsExactly(
                List.of("triceratops"),
                Collections.nCopies(2, "wereboar-human"),
                Collections.nCopies(5, "polar-bear"),
                List.of("red-dragon-wyrmling", "bandit-captain", "bandit-captain"));
        assertThat(library.get(17)).extracting(Scenario::id).isNotEmpty().doesNotContainAnyElementsOf(
                day(17).stream().map(Scenario::id).toList());
        assertThat(MartialCatalog.load(source, monsters, 17).dayScenarios()).extracting(Scenario::id)
                .containsExactlyElementsOf(day(17).stream().map(Scenario::id).toList());
    }

    private static List<Scenario> day(int level) {
        return ScenarioLibrary.day(monsters, source.xpByChallengeRating(), level);
    }

    // ---- party harness -------------------------------------------------------------------------

    private static Combatant hero() {
        return new Combatant(CombatantSpec.builder("hero", "Hero", Side.PARTY, 5, AbilityScores.of(16, 12, 14, 10, 10, 10), 18, 45)
                .position(Cell.of(0, 0)).build());
    }

    private static List<Cell> cells(PartyTemplate t) {
        return java.util.stream.IntStream.range(0, t.roles().size()).mapToObj(i -> Cell.of(0, i)).toList();
    }

    @Test
    void assemblePutsTheHeroInItsRoleSlotAndFillsTheRest() {
        Map<Role, Fillers.Filler> fillers = Fillers.load(source, 5);
        List<Combatant> party = PartyScenarios.assemble(fillers, PartyTemplate.R4, hero(), Role.TANK, cells(PartyTemplate.R4));
        assertThat(party).hasSize(4);
        assertThat(party.stream().filter(c -> c.id().equals("hero"))).hasSize(1);
        assertThat(party.get(0).id()).isEqualTo("hero");
        assertThat(party.get(1).id()).isEqualTo("ally-burst-1");
    }

    @Test
    void assemblesTheFullSixWithUniqueIds() {
        Map<Role, Fillers.Filler> fillers = Fillers.load(source, 5);
        List<Combatant> party = PartyScenarios.assemble(fillers, PartyTemplate.R6, hero(), Role.BUFFER, cells(PartyTemplate.R6));
        assertThat(party).hasSize(6);
        assertThat(party.stream().map(Combatant::id).collect(Collectors.toSet())).hasSize(6);
        assertThat(party.get(PartyTemplate.R6.roles().indexOf(Role.BUFFER)).id()).isEqualTo("hero");
        for (int i = 0; i < 6; i++) {
            assertThat(party.get(i).position()).isEqualTo(Cell.of(0, i));
        }
    }

    @Test
    void aHeroWithoutAMatchingRoleTakesTheFlexSlot() {
        Map<Role, Fillers.Filler> fillers = Fillers.load(source, 5);
        // R3 has no burst role; the hero goes to the flex (controller) slot.
        List<Combatant> party = PartyScenarios.assemble(fillers, PartyTemplate.R3, hero(), Role.BURST, cells(PartyTemplate.R3));
        assertThat(party.stream().filter(c -> c.id().equals("hero"))).hasSize(1);
        assertThat(party.get(PartyTemplate.R3.roles().indexOf(PartyTemplate.R3.flex())).id()).isEqualTo("hero");
    }

    @Test
    void templatesAreWeightedTwoTwoOne() {
        assertThat(PartyTemplate.ALL.stream().map(PartyTemplate::weight)).containsExactly(2, 2, 1);
        assertThat(PartyTemplate.ALL.stream().map(t -> t.roles().size())).containsExactly(6, 4, 3);
    }

    private static List<PartyScenario> party(int size, int level) {
        return PartyScenarios.load(monsters, source.xpByChallengeRating(), size, level);
    }

    private static PartyScenario party(int size, int level, String id) {
        return party(size, level).stream().filter(s -> s.id().equals(id)).findFirst().orElseThrow();
    }

    @Test
    void aPartyEncounterIsSizedForThePartysOwnBudget() {
        // Level 5 at High is 1,100 XP a member; a swarm is two to three a member.
        assertThat(slugs(party(3, 5, "party-l5-swarm-high").plan())).hasSize(7).containsOnly("ogre");
        assertThat(slugs(party(4, 5, "party-l5-swarm-high").plan())).hasSize(9).containsOnly("ogre");
        assertThat(slugs(party(6, 5, "party-l5-swarm-high").plan())).hasSize(14).containsOnly("ogre");
        for (int size = 1; size <= 6; size++) {
            for (int level : new int[] {3, 5, 11, 17}) {
                int members = size;
                assertThat(party(size, level)).isNotEmpty().allSatisfy(s -> {
                    assertThat(s.id()).isEqualTo("party-l" + level + "-" + s.shape().code() + "-" + s.difficulty().code());
                    assertThat(s.level()).isEqualTo(level);
                    assertThat(s.partySize()).isEqualTo(members);
                    assertThat(s.difficulty()).isIn(PartyScenarios.difficulties(level));
                    assertThat(s.budget()).isEqualTo(members * XpBudget.perCharacter(level, s.difficulty()));
                    assertThat(s.xp()).isPositive().isLessThanOrEqualTo(s.budget());
                    assertThat(s.plan()).hasSizeLessThanOrEqualTo(18).hasSameSizeAs(s.enemyCells());
                });
            }
        }
        // Every party of two to six has every shape at every difficulty of the level, with the one exception above; a party of one
        // lacks those a leader and one follower cannot make.
        for (int size = 2; size <= 6; size++) {
            for (int level : new int[] {3, 5, 11, 17}) {
                int members = size;
                String prefix = "party-l" + level + "-";
                assertThat(party(size, level)).as("party of %d, level %d", size, level).extracting(PartyScenario::id)
                        .containsExactlyInAnyOrderElementsOf(EncounterRule.PARTY_SHAPES.stream()
                                .flatMap(shape -> PartyScenarios.difficulties(level).stream()
                                        .map(d -> prefix + shape.code() + "-" + d.code()))
                                .filter(id -> !leftOutForAParty(members, id))
                                .toList());
            }
        }
    }

    @Test
    void aPartyOfOneHasTheScenariosItsBudgetCanMake() {
        // Typed here and not asked of the rule: nothing else but the recorded libraries would notice if the rule lost one.
        Map<Integer, List<String>> byLevel = Map.of(
                3, List.of("party-l3-pack-moderate", "party-l3-swarm-moderate", "party-l3-swarm-high", "party-l3-mixed-high"),
                5, List.of("party-l5-pack-high", "party-l5-swarm-high", "party-l5-swarm-above-high"),
                11, List.of("party-l11-pack-high", "party-l11-pack-above-high", "party-l11-swarm-high", "party-l11-swarm-above-high"),
                17, List.of("party-l17-swarm-high", "party-l17-mixed-high"));
        byLevel.forEach((level, ids) -> assertThat(party(1, level)).as("party of one, level %d", level)
                .extracting(PartyScenario::id).containsExactlyInAnyOrderElementsOf(ids));
    }

    @Test
    void aPlanThatDoesNotFitTheMapIsRefusedAndNotCut() {
        // Sixteen members would call for a swarm of 32 at least, and the party field has 30 enemy cells.
        Map<Double, Integer> xpByCr = source.xpByChallengeRating();
        assertThatThrownBy(() -> PartyScenarios.load(monsters, xpByCr, 16, 5)).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("30 start cells");
    }

    @Test
    void partyScenariosSpawnFreshEnemiesOnPassableCells() {
        PartyScenario s = party(4, 5).get(0);
        for (Combatant e : s.spawnEnemies()) {
            assertThat(s.grid().isPassable(e.position())).isTrue();
            assertThat(e.isConscious()).isTrue();
        }
    }

    @Test
    void aMixedEncounterPlacesItsLeaderFirstAndOnlyALeaderIsLegendary() {
        // Six level-11 characters at High: an adult white dragon leads eight trolls.
        PartyScenario mixed = party(6, 11, "party-l11-mixed-high");
        assertThat(slugs(mixed.plan())).hasSize(9).startsWith("adult-white-dragon").endsWith("troll");
        Combatant dragon = mixed.spawnEnemies().get(0);
        assertThat(dragon.id()).isEqualTo("enemy-0");
        assertThat(dragon.name()).isEqualTo("Adult White Dragon");
        assertThat(dragon.legendaryMax()).isEqualTo(3);
        assertThat(dragon.extraAttacks()).isEqualTo(2); // Rend x3 via Multiattack
        for (int size = 1; size <= 6; size++) {
            for (int level : new int[] {3, 5, 11, 17}) {
                for (PartyScenario s : party(size, level)) {
                    List<MonsterTemplate> followers = s.plan().subList(1, s.plan().size());
                    assertThat(followers.stream().filter(t -> t.legendaryActions() > 0)).as(s.id() + " for " + size).isEmpty();
                    assertThat(s.plan().get(0).legendaryActions() == 0 || s.shape() == Shape.MIXED).as(s.id() + " for " + size).isTrue();
                }
            }
        }
    }
}
