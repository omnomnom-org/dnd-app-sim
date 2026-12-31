package org.omnomnom.dnd.sim.domain.content.build;

import static org.assertj.core.api.Assertions.assertThat;
import static org.omnomnom.dnd.sim.domain.content.FeatureFidelity.Weight.MAIN;
import static org.omnomnom.dnd.sim.domain.content.FeatureFidelity.Weight.SIDE;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.omnomnom.dnd.sim.adapter.out.content.SqliteContentSource;
import org.omnomnom.dnd.sim.domain.content.FeatureFidelity;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterFidelity.Tier;
import org.omnomnom.dnd.sim.domain.content.spell.SpellGrade;

/**
 * The rule that grades a hero, on rows made up for it, and what the rule says of every class with the table as it
 * stands. The second is a ratchet: a package that builds a feature changes these numbers on purpose.
 */
class HeroFidelityTest {

    private static final String FIGHTER = "fighter";
    private static final String CHAMPION = "champion";

    @Test
    void smallThingsPlayedCannotHideABigOneThatIsMissing() {
        List<FeatureFidelity> rows = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            rows.add(played("small-" + i, SIDE));
        }
        rows.add(missing("Big", 1, MAIN));

        assertThat(of(rows, 1).tier()).isEqualTo(Tier.MINIMAL);
    }

    @Test
    void asManyBigThingsPlayedAsMissingIsPartial() {
        List<FeatureFidelity> rows = List.of(played("one", MAIN), missing("Big", 1, MAIN));

        assertThat(of(rows, 1).tier()).isEqualTo(Tier.PARTIAL);
    }

    @Test
    void aSmallGapAloneIsPartialAndSaysThatOnlySmallThingsAreMissing() {
        HeroFidelity hero = of(List.of(missing("Small", 1, SIDE)), 1);

        assertThat(hero.tier()).isEqualTo(Tier.PARTIAL);
        assertThat(hero.text()).isEqualTo("A little weaker than at the table: only smaller things are missing.");
    }

    @Test
    void noGapIsFull() {
        HeroFidelity hero = of(List.of(played("one", MAIN), played("two", SIDE)), 1);

        assertThat(hero.tier()).isEqualTo(Tier.FULL);
        assertThat(hero.text()).isEqualTo("Every class feature that counts in a fight is played.");
        assertThat(hero.gaps()).isEmpty();
    }

    @Test
    void theRowThatHoldsFromTheHighestLevelReachedCounts() {
        FeatureFidelity early = row("spells", "Spellcasting", null, 1, 1, MAIN, null);
        FeatureFidelity late = row("spells", "Spells above level 3", null, 1, 7, SIDE, MAIN);
        List<FeatureFidelity> rows = List.of(early, late);

        assertThat(of(rows, 6).gaps()).isEmpty();
        assertThat(of(rows, 7).gaps()).containsExactly(late);
        assertThat(of(rows, 7).tier()).isEqualTo(Tier.MINIMAL);
    }

    @Test
    void theRowsOfAnotherClassOrSubclassAreNotTheHeros() {
        FeatureFidelity own = row("own", "Own", CHAMPION, 3, 3, null, SIDE);
        FeatureFidelity other = row("other", "Other", "another", 3, 3, null, MAIN);
        List<FeatureFidelity> rows = List.of(own, other);

        assertThat(HeroFidelity.of(rows, FIGHTER, CHAMPION, 3).gaps()).containsExactly(own);
        assertThat(HeroFidelity.of(rows, FIGHTER, null, 3).gaps()).isEmpty();
        assertThat(HeroFidelity.of(rows, "rogue", CHAMPION, 3).gaps()).isEmpty();
    }

    @Test
    void theBigGapsComeFirstAndThenTheLevel() {
        FeatureFidelity small = missing("Small", 1, SIDE);
        FeatureFidelity late = missing("Late", 5, MAIN);
        FeatureFidelity soon = missing("Soon", 2, MAIN);

        assertThat(of(List.of(small, late, soon), 5).gaps()).containsExactly(soon, late, small);
    }

    @Test
    void theLineNamesThreeOfTheBigGapsAndCountsTheRest() {
        List<FeatureFidelity> rows = new ArrayList<>();
        for (String name : List.of("One", "Two", "Three", "Four", "Five")) {
            rows.add(missing(name, 1, MAIN));
        }

        assertThat(of(rows, 1).text())
                .isEqualTo("Weaker than at the table. Missing most: One, Two, Three and 2 more.");
        assertThat(of(rows.subList(0, 3), 1).text())
                .isEqualTo("Weaker than at the table. Missing most: One, Two, Three.");
    }

    @Test
    void whatStandsInForRowsIsNamedFirstAndCountsLikeThem() {
        FeatureFidelity spells = row("spells", "Spellcasting", null, 1, 1, MAIN, MAIN);
        FeatureFidelity other = missing("Other", 2, MAIN);
        HeroFidelity hero = of(List.of(spells, other, played("one", MAIN)), 2);

        HeroFidelity without = hero.instead(spells::equals, new HeroFidelity.Instead("The chosen", false, 0));

        assertThat(without.gaps()).containsExactly(other);
        assertThat(without.text()).isEqualTo("Weaker than at the table. Missing most: The chosen, Other.");
        assertThat(without.tier()).isEqualTo(Tier.MINIMAL);
    }

    @Test
    void severalKindsOfThingStandInTogetherAndEachCounts() {
        HeroFidelity hero = of(List.of(missing("Big", 1, MAIN), played("one", MAIN)), 1);

        HeroFidelity both = hero.instead(row -> false,
                new HeroFidelity.Instead("The first", false, 1), new HeroFidelity.Instead("The second", false, 1));
        HeroFidelity small = of(List.of(), 1).instead(row -> false,
                new HeroFidelity.Instead(null, false, 0), new HeroFidelity.Instead(null, true, 0));

        assertThat(both.text()).isEqualTo("Weaker than at the table. Missing most: The first, The second, Big.");
        assertThat(both.tier()).isEqualTo(Tier.PARTIAL);
        assertThat(small.tier()).isEqualTo(Tier.PARTIAL);
    }

    /** A row taken away takes with it what it played, unless what stands in says that it is played. */
    @Test
    void aRowTakenAwayIsPlayedOnlyIfWhatStandsInSaysSo() {
        FeatureFidelity spells = row("spells", "Spellcasting", null, 1, 1, MAIN, SIDE);
        HeroFidelity hero = of(List.of(spells, missing("Big", 1, MAIN)), 1);

        assertThat(hero.instead(spells::equals, new HeroFidelity.Instead(null, false, 1)).tier()).isEqualTo(Tier.PARTIAL);
        assertThat(hero.instead(spells::equals, new HeroFidelity.Instead(null, false, 0)).tier()).isEqualTo(Tier.MINIMAL);
    }

    @Test
    void aSmallThingThatStandsInIsAGapAndNothingIsNone() {
        FeatureFidelity spells = missing("Spellcasting", 1, SIDE);
        HeroFidelity hero = of(List.of(spells), 1);

        HeroFidelity small = hero.instead(spells::equals, new HeroFidelity.Instead(null, true, 0));
        HeroFidelity nothing = hero.instead(spells::equals, new HeroFidelity.Instead(null, false, 0));

        assertThat(small.tier()).isEqualTo(Tier.PARTIAL);
        assertThat(small.text()).isEqualTo("A little weaker than at the table: only smaller things are missing.");
        assertThat(nothing.tier()).isEqualTo(Tier.FULL);
        assertThat(nothing.text()).isEqualTo("Every class feature that counts in a fight is played.");
    }

    /**
     * An answer about chosen spells has an entry for each spell always prepared, so a subclass's table of them is left
     * out of it. A new feature of this kind has to be named here: as such a table, or as one that says more than its
     * spells (the Steed is a mount) or is a class feature (Words of Creation).
     */
    @Test
    void everyMissingFeatureThatGivesSpellsIsKnownAsATableOrNot() {
        Set<String> missing = table().stream()
                .filter(row -> row.gap() != null)
                .map(FeatureFidelity::slug)
                .collect(Collectors.toSet());
        Set<String> known = new HashSet<>(HeroFidelity.SUBCLASS_SPELLS);
        known.add("paladin-faithful-steed");
        known.add("bard-words-of-creation");

        assertThat(AlwaysPrepared.ROWS.stream().map(AlwaysPrepared.Row::feature).filter(missing::contains).distinct())
                .containsExactlyInAnyOrderElementsOf(known);
    }

    // ---- the table as it stands ----------------------------------------------------------------

    @Test
    void theTableGradesSoManyFeaturesEachWay() {
        List<FeatureFidelity> rows = table();
        List<FeatureFidelity> features = rows.stream().filter(row -> row.from() == row.level()).toList();

        assertThat(features.stream().collect(Collectors.groupingBy(FeatureFidelity::grade, Collectors.counting())))
                .isEqualTo(Map.of(SpellGrade.FULL, 64L, SpellGrade.PARTIAL, 37L, SpellGrade.NOT_PLAYED, 93L,
                        SpellGrade.NO_EFFECT, 38L));
        assertThat(rows).hasSize(features.size() + 14);
    }

    /** Of each class at levels 1, 5, 11, 17 and 20: the tier, the big gaps over the big things played, the small gaps. */
    @Test
    void eachClassIsGradedAsItStands() {
        Map<String, String> expected = Map.ofEntries(
                Map.entry("barbarian", "partial 1/2,1 | partial 1/5,1 | partial 3/6,2 | partial 3/6,6 | partial 3/7,8"),
                Map.entry("bard", "partial 1/1,1 | minimal 2/1,2 | minimal 3/0,3 | minimal 3/0,4 | minimal 3/0,7"),
                Map.entry("cleric", "partial 0/1,2 | minimal 3/1,4 | minimal 5/0,5 | minimal 6/0,6 | minimal 6/0,8"),
                Map.entry("druid", "partial 0/1,2 | minimal 2/1,5 | minimal 4/0,6 | minimal 4/0,8 | minimal 4/0,11"),
                Map.entry(FIGHTER, "minimal 2/0,0 | minimal 3/1,3 | minimal 4/2,4 | minimal 4/2,4 | minimal 5/3,5"),
                Map.entry("monk", "full 0/2,0 | partial 1/6,2 | partial 1/6,5 | partial 2/6,5 | partial 3/7,6"),
                Map.entry("paladin", "partial 1/2,2 | partial 2/4,4 | partial 3/5,4 | partial 3/5,6 | partial 4/5,8"),
                Map.entry("ranger", "minimal 2/1,0 | partial 2/3,1 | minimal 4/3,2 | minimal 5/4,3 | minimal 5/4,6"),
                Map.entry("rogue", "partial 1/1,0 | partial 2/3,1 | partial 2/3,3 | partial 3/3,4 | minimal 4/3,6"),
                Map.entry("sorcerer", "partial 1/1,1 | partial 1/3,4 | minimal 3/2,4 | minimal 3/2,5 | minimal 3/2,8"),
                Map.entry("warlock", "partial 0/1,2 | partial 0/4,4 | partial 3/4,4 | partial 4/4,4 | partial 4/4,5"),
                Map.entry("wizard", "partial 0/1,1 | partial 0/1,2 | minimal 1/0,3 | minimal 2/0,3 | minimal 3/0,5"));

        List<FeatureFidelity> rows = table();
        try (SqliteContentSource source = SqliteContentSource.open()) {
            Map<String, String> found = expected.keySet().stream()
                    .collect(Collectors.toMap(c -> c, c -> graded(rows, c, ClassKit.load(source, c, 3).subclass())));

            assertThat(found).isEqualTo(expected);
        }
    }

    private static String graded(List<FeatureFidelity> rows, String classSlug, String subclass) {
        return List.of(1, 5, 11, 17, 20).stream()
                .map(level -> graded(rows, classSlug, level < 3 ? null : subclass, level))
                .collect(Collectors.joining(" | "));
    }

    private static String graded(List<FeatureFidelity> rows, String classSlug, String subclass, int level) {
        HeroFidelity hero = HeroFidelity.of(rows, classSlug, subclass, level);
        long bigGaps = hero.gaps().stream().filter(row -> row.gap() == MAIN).count();
        long bigPlayed = rows.stream()
                .filter(row -> row.classSlug().equals(classSlug))
                .filter(row -> row.subclass() == null || row.subclass().equals(subclass))
                .filter(row -> row.from() <= level)
                .collect(Collectors.toMap(FeatureFidelity::slug, row -> row, (earlier, later) -> later))
                .values().stream()
                .filter(row -> row.plays() == MAIN)
                .count();
        return hero.tier().code() + " " + bigGaps + "/" + bigPlayed + "," + (hero.gaps().size() - bigGaps);
    }

    private static List<FeatureFidelity> table() {
        try (SqliteContentSource source = SqliteContentSource.open()) {
            return source.featureFidelity();
        }
    }

    // ---- made-up rows --------------------------------------------------------------------------

    private static HeroFidelity of(List<FeatureFidelity> rows, int level) {
        return HeroFidelity.of(rows, FIGHTER, CHAMPION, level);
    }

    private static FeatureFidelity played(String slug, FeatureFidelity.Weight plays) {
        return row(slug, slug, null, 1, 1, plays, null);
    }

    private static FeatureFidelity missing(String name, int level, FeatureFidelity.Weight gap) {
        return row(name, name, null, level, level, null, gap);
    }

    private static FeatureFidelity row(String slug, String name, String subclass, int level, Integer from,
            FeatureFidelity.Weight plays, FeatureFidelity.Weight gap) {
        SpellGrade grade = gap == null ? SpellGrade.FULL : SpellGrade.NOT_PLAYED;
        return new FeatureFidelity(FIGHTER, subclass, slug, name, level, from == null ? level : from, grade, plays, gap,
                null, null, null, null);
    }
}
