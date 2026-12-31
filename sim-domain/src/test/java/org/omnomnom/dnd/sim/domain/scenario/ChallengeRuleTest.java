package org.omnomnom.dnd.sim.domain.scenario;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.omnomnom.dnd.sim.adapter.out.content.SqliteContentSource;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterCatalog;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterTemplate;
import org.omnomnom.dnd.sim.domain.scenario.ChallengeRule.Fight;
import org.omnomnom.dnd.sim.domain.scenario.EncounterRule.Group;

class ChallengeRuleTest {

    private static final int[] PERCENTS = {-75, -50, -25, -10, 0, 10, 20, 25, 50, 100, 150, 200};
    private static final List<Difficulty> OF_THE_RULES = List.of(Difficulty.LOW, Difficulty.MODERATE, Difficulty.HIGH);

    static SqliteContentSource source;
    static MonsterCatalog monsters;
    static Map<Double, Integer> xpByCr;
    static MonsterRoster roster;

    @BeforeAll
    static void open() {
        source = SqliteContentSource.open();
        monsters = MonsterCatalog.load(source);
        xpByCr = source.xpByChallengeRating();
        roster = ChallengeRule.roster(monsters, xpByCr);
    }

    @AfterAll
    static void close() {
        source.close();
    }

    private static List<String> slugs() {
        return roster.entries().stream().map(entry -> entry.monster().slug()).toList();
    }

    @Test
    void theRosterHoldsEveryMonsterTheEnginePlaysFairlyOfMoreThanTenXp() {
        List<String> eligible = monsters.all().stream()
                .filter(monster -> MonsterRoster.ineligible(monster, xpByCr).isEmpty() && xpByCr.get(monster.cr()) > 10)
                .map(MonsterTemplate::slug)
                .toList();
        assertThat(slugs()).hasSize(210).containsExactlyInAnyOrderElementsOf(eligible);
    }

    @Test
    void withinARatingTheMonstersOfTheLibrariesComeFirstAndTheRestBySlug() {
        List<String> ofOneQuarter = roster.entries().stream()
                .filter(entry -> entry.monster().cr() == 0.25)
                .map(entry -> entry.monster().slug())
                .toList();
        List<String> ofTheLibraries = List.of("goblin-warrior", "skeleton", "wolf", "grimlock");
        assertThat(ofOneQuarter).startsWith(ofTheLibraries.toArray(String[]::new)).hasSizeGreaterThan(5);
        assertThat(ofOneQuarter.subList(ofTheLibraries.size(), ofOneQuarter.size())).isNotEmpty().isSorted()
                .doesNotContainAnyElementsOf(MonsterRoster.SLUGS);
    }

    @Test
    void theLibrariesKeepTheirOwnRoster() {
        assertThat(MonsterRoster.load(monsters, xpByCr).entries()).extracting(entry -> entry.monster().slug())
                .containsExactlyElementsOf(MonsterRoster.SLUGS);
    }

    @Test
    void noFightOfTheFourThousandThreeHundredAndTwentySpendsMoreThanItsBudget() {
        List<String> wrong = new ArrayList<>();
        int made = 0;
        int none = 0;
        for (int level = XpBudget.MIN_LEVEL; level <= XpBudget.MAX_LEVEL; level++) {
            for (int size = 1; size <= 6; size++) {
                for (Difficulty difficulty : OF_THE_RULES) {
                    for (int percent : PERCENTS) {
                        int budget = ChallengeRule.budgetAt(XpBudget.of(level, difficulty, size), percent);
                        Optional<Fight> fight = ChallengeRule.pick(roster, ChallengeRule.SHAPES_TRIED, budget, size, 0);
                        if (fight.isEmpty()) {
                            none++;
                        } else {
                            made++;
                            check(fight.get(), budget, size).ifPresent(wrong::add);
                        }
                    }
                }
            }
        }
        assertThat(made + none).isEqualTo(4_320);
        assertThat(made).isGreaterThan(4_200);
        assertThat(wrong).isEmpty();
    }

    /** What is wrong with a fight: over budget, a count outside its shape's range, or a legendary monster among many. */
    private static Optional<String> check(Fight fight, int budget, int size) {
        List<Group> groups = fight.groups();
        List<MonsterTemplate> all = groups.stream().flatMap(g -> Collections.nCopies(g.count(), g.monster()).stream()).toList();
        int followers = groups.getLast().count();
        boolean counts = switch (fight.shape()) {
            case SINGLE -> all.size() == 1;
            case PACK -> groups.size() == 1 && inPack(followers, size);
            case MIXED -> groups.size() == 2 && groups.getFirst().count() == 1 && inPack(followers, size);
            case SWARM -> false;
        };
        boolean legendaryInAPack = roster.entries().stream()
                .anyMatch(entry -> entry.legendary() && followers > 1 && entry.monster().equals(groups.getLast().monster()));
        int xp = EncounterDifficulty.xpOf(all, xpByCr);
        return counts && !legendaryInAPack && xp <= budget
                ? Optional.empty()
                : Optional.of(fight + " for " + size + " within " + budget + " spends " + xp);
    }

    private static boolean inPack(int count, int size) {
        return size == 1 ? count >= 2 && count <= 3 : count >= size && count <= size * 3 / 2;
    }

    @Test
    void theShapesAreTriedInTheirOrderAndTheOneThatFitsIsNamed() {
        // Four characters: a mixed group needs a leader and four followers, a pack four equals; 100 XP affords neither.
        assertThat(ChallengeRule.pick(roster, ChallengeRule.SHAPES_TRIED, 100, 4, 0)).map(Fight::shape).contains(Shape.PACK);
        assertThat(ChallengeRule.pick(roster, ChallengeRule.SHAPES_TRIED, 99, 4, 0)).map(Fight::shape).contains(Shape.SINGLE);
        assertThat(ChallengeRule.pick(roster, ChallengeRule.SHAPES_TRIED, 10_000, 4, 0)).map(Fight::shape).contains(Shape.MIXED);
        assertThat(ChallengeRule.pick(roster, ChallengeRule.SHAPES_TRIED, 24, 4, 0)).isEmpty();
        assertThat(ChallengeRule.pick(roster, List.of(Shape.MIXED), 100, 4, 0)).isEmpty();
    }

    @Test
    void aVariantTakesAnotherMonsterOfTheSameXp() {
        List<String> three = new ArrayList<>();
        for (int variant = 0; variant < 3; variant++) {
            Fight fight = ChallengeRule.pick(roster, List.of(Shape.SINGLE), 1_800, 4, variant).orElseThrow();
            assertThat(xpByCr.get(fight.groups().getFirst().monster().cr())).isEqualTo(1_800);
            three.add(fight.groups().getFirst().monster().slug());
        }
        assertThat(three).doesNotHaveDuplicates().hasSize(3);
    }

    @Test
    void theBudgetIsTakenInLongAndRoundedDown() {
        assertThat(ChallengeRule.budgetAt(1_125, 0)).isEqualTo(1_125);
        assertThat(ChallengeRule.budgetAt(1_125, 10)).isEqualTo(1_237);
        assertThat(ChallengeRule.budgetAt(1_125, -75)).isEqualTo(281);
        // The hundredfold of a budget of thirty million does not fit an int, and three of the largest budget do not either.
        assertThat(ChallengeRule.budgetAt(30_000_000, 0)).isEqualTo(30_000_000);
        assertThat(ChallengeRule.budgetAt(Integer.MAX_VALUE, 200)).isEqualTo(Integer.MAX_VALUE);
        assertThat(ChallengeRule.pick(roster, ChallengeRule.SHAPES_TRIED, Integer.MAX_VALUE, 6, 0)).isPresent();
    }

    @Test
    void whatWasReachedIsTheDifferenceToThePlainBudgetRoundedHalfAwayFromZero() {
        assertThat(ChallengeRule.reachedPercent(1_200, 1_000)).isEqualTo(20);
        assertThat(ChallengeRule.reachedPercent(960, 1_000)).isEqualTo(-4);
        assertThat(ChallengeRule.reachedPercent(1_000, 1_000)).isZero();
        // 12.5 % either way, and just under it.
        assertThat(ChallengeRule.reachedPercent(1_125, 1_000)).isEqualTo(13);
        assertThat(ChallengeRule.reachedPercent(875, 1_000)).isEqualTo(-13);
        assertThat(ChallengeRule.reachedPercent(1_124, 1_000)).isEqualTo(12);
        assertThat(ChallengeRule.reachedPercent(876, 1_000)).isEqualTo(-12);
        assertThat(ChallengeRule.reachedPercent(155_000, 25)).isEqualTo(619_900);
    }
}
