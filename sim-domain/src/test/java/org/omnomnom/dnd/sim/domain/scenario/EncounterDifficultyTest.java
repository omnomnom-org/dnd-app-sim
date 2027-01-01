package org.omnomnom.dnd.sim.domain.scenario;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.omnomnom.dnd.sim.adapter.out.content.SqliteContentSource;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterCatalog;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterTemplate;
import org.omnomnom.dnd.sim.domain.scenario.EncounterDifficulty.Budget;
import org.omnomnom.dnd.sim.domain.scenario.EncounterDifficulty.Rating;
import org.omnomnom.dnd.sim.domain.scenario.EncounterDifficulty.Warning;

/** The measure of the rules, against figures worked out by hand from the table of page 202. */
class EncounterDifficultyTest {

    static SqliteContentSource source;
    static MonsterCatalog monsters;
    static Map<Double, Integer> xpByCr;

    @BeforeAll
    static void open() {
        source = SqliteContentSource.open();
        monsters = MonsterCatalog.load(source);
        xpByCr = source.xpByChallengeRating();
    }

    @AfterAll
    static void close() {
        source.close();
    }

    private static List<Integer> party(int size, int level) {
        return Collections.nCopies(size, level);
    }

    private static List<MonsterTemplate> some(int count, String slug) {
        return Collections.nCopies(count, monsters.require(slug));
    }

    private static List<String> codes(List<Integer> levels, List<MonsterTemplate> enemies) {
        return EncounterDifficulty.of(levels, enemies, xpByCr).warnings().stream().map(Warning::code).toList();
    }

    private static Rating rating(List<Integer> levels, List<MonsterTemplate> enemies) {
        return EncounterDifficulty.of(levels, enemies, xpByCr).rating();
    }

    @Test
    void theBudgetIsTheSumOfEveryCharactersOwn() {
        // Six characters of level 15 at High, five of level 3 at Moderate.
        assertThat(Budget.of(party(6, 15)).high()).isEqualTo(46_800);
        assertThat(Budget.of(party(5, 3)).moderate()).isEqualTo(1_125);
        // Levels 1, 5 and 20: 50 + 500 + 6,400; 75 + 750 + 13,200; 100 + 1,100 + 22,000.
        assertThat(Budget.of(List.of(1, 5, 20))).isEqualTo(new Budget(6_950, 14_025, 23_200));
    }

    /** A party's budget has the three figures of the rules; the simulator's own steps are not asked of it. */
    @ParameterizedTest
    @EnumSource(value = Difficulty.class, names = {"EASY", "ABOVE_HIGH"})
    void aStepOfTheSimulatorsOwnIsNoBudgetOfTheRules(Difficulty own) {
        Budget budget = Budget.of(party(4, 5));

        assertThatThrownBy(() -> budget.at(own)).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("the rules have no " + own.code() + " budget");
    }

    @Test
    void theRatingIsTheLowestBudgetThatHoldsTheXp() {
        // One character of level 3: Low 150, Moderate 225, High 400; easy is at most 75. A goblin minion gives 25.
        List<Integer> one = party(1, 3);
        assertThat(rating(one, some(3, "goblin-minion"))).isEqualTo(Rating.EASY);
        assertThat(rating(one, some(4, "goblin-minion"))).isEqualTo(Rating.LOW);
        assertThat(rating(one, some(6, "goblin-minion"))).isEqualTo(Rating.LOW);
        assertThat(rating(one, some(7, "goblin-minion"))).isEqualTo(Rating.MODERATE);
        assertThat(rating(one, some(9, "goblin-minion"))).isEqualTo(Rating.MODERATE);
        assertThat(rating(one, some(10, "goblin-minion"))).isEqualTo(Rating.HIGH);
        assertThat(rating(one, some(16, "goblin-minion"))).isEqualTo(Rating.HIGH);
        assertThat(rating(one, some(17, "goblin-minion"))).isEqualTo(Rating.ABOVE_HIGH);
    }

    @Test
    void theRatingOfOneMonsterIsTheHighestWhoseXpTheFightHolds() {
        // 1,800 XP is Challenge Rating 5; 1,775 is not yet, and stays at 4 (1,100).
        assertThat(EncounterDifficulty.of(party(4, 5), some(9, "bugbear-warrior"), xpByCr).crOfOneMonster()).isEqualTo(5);
        assertThat(EncounterDifficulty.of(party(4, 5), some(71, "goblin-minion"), xpByCr).crOfOneMonster()).isEqualTo(4);
        assertThat(EncounterDifficulty.of(party(4, 5), some(1, "goblin-minion"), xpByCr).crOfOneMonster()).isEqualTo(0.125);
        assertThat(EncounterDifficulty.of(party(4, 5), some(9, "bugbear-warrior"), xpByCr).xp()).isEqualTo(1_800);
    }

    @Test
    void moreThanTwoCreaturesForEachCharacterIsWarnedOf() {
        assertThat(codes(party(4, 5), some(8, "goblin-minion"))).isEmpty();
        assertThat(codes(party(4, 5), some(9, "goblin-minion"))).containsExactly("many-creatures");
    }

    @Test
    void aCreatureAboveTheLowestLevelIsWarnedOf() {
        // A troll has Challenge Rating 5.
        assertThat(codes(List.of(5, 9), some(1, "troll"))).isEmpty();
        assertThat(codes(List.of(9, 4), some(1, "troll"))).containsExactly("creature-above-party-level");
        assertThat(codes(party(1, 4), some(9, "troll"))).containsExactly("many-creatures", "creature-above-party-level");
    }

    @Test
    void theWarningsAreSentencesForAPerson() {
        List<Warning> warnings = EncounterDifficulty.of(party(1, 4), some(9, "troll"), xpByCr).warnings();
        assertThat(warnings).isNotEmpty().hasSize(2).allSatisfy(warning -> assertThat(warning.text())
                .isNotEmpty()
                .matches("[A-Z].*\\.")
                .doesNotContain(warning.code())
                .doesNotContain("chance of winning"));
    }

    @Test
    void eachWarningSaysWhatItIsAbout() {
        List<Warning> warnings = EncounterDifficulty.of(party(1, 4), some(9, "troll"), xpByCr).warnings();

        assertThat(warnings).extracting(Warning::text).satisfiesExactly(
                many -> assertThat(many).startsWith("There are more than two creatures for each character."),
                above -> assertThat(above).startsWith("A creature has a Challenge Rating above the lowest level in the party."));
    }

    @Test
    void everyMonsterOfTheContentHasXpForItsRating() {
        assertThat(monsters.all()).isNotEmpty().allSatisfy(monster -> assertThat(xpByCr).containsKey(monster.cr()));
    }

    @Test
    void everyScenarioOfTheLibrariesRatesAsItsIdSays() {
        List<String> wrong = new ArrayList<>();
        List<String> seen = new ArrayList<>();
        MonsterRoster roster = MonsterRoster.load(monsters, xpByCr);
        int planned = 0;
        for (int level : IntStream.of(3, 5, 11, 17).toArray()) {
            planned += EncounterRule.soloLibrary(roster, level, ScenarioLibrary.difficulties(level)).size();
            for (Scenario scenario : ScenarioLibrary.load(monsters, xpByCr, level)) {
                rate(scenario.id(), scenario.shape(), party(1, level), scenario.plan(), seen, wrong);
            }
            for (int size = 1; size <= 6; size++) {
                planned += EncounterRule.partyLibrary(roster, level, size, PartyScenarios.difficulties(level)).size();
                for (PartyScenario scenario : PartyScenarios.load(monsters, xpByCr, size, level)) {
                    rate(scenario.id(), scenario.shape(), party(size, level), scenario.plan(), seen, wrong);
                }
            }
        }
        assertThat(seen).isNotEmpty().hasSize(planned);
        assertThat(wrong).isEmpty();
    }

    /** The id ends in its shape and its whole difficulty: "-pack-above-high" ends in "-high" as well. */
    private static void rate(String id, Shape shape, List<Integer> levels, List<MonsterTemplate> enemies, List<String> seen,
            List<String> wrong) {
        String code = rating(levels, enemies).code();
        seen.add(id);
        if (!id.endsWith("-" + shape.code() + "-" + code)) {
            wrong.add(id + " for " + levels.size() + " rates " + code);
        }
    }
}
