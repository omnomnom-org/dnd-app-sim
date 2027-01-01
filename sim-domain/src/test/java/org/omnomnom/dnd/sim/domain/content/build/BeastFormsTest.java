package org.omnomnom.dnd.sim.domain.content.build;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.omnomnom.dnd.sim.adapter.out.content.SqliteContentSource;
import org.omnomnom.dnd.sim.domain.combat.AttackProfile;
import org.omnomnom.dnd.sim.domain.combat.CombatantSpec;
import org.omnomnom.dnd.sim.domain.core.Size;
import org.omnomnom.dnd.sim.domain.content.MonsterSource;
import org.omnomnom.dnd.sim.domain.content.build.BeastForms.Limits;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterCompiler;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterTemplate;

/** Which Beast a druid takes the form of, and what its class table lets it choose from. */
class BeastFormsTest {

    private static final String HEADER = "Beast Shapes\nDruid Level / Known Forms / Max CR / Fly Speed\n";

    private static SqliteContentSource source;
    private static Map<String, MonsterSource> kinds;

    @BeforeAll
    static void open() {
        source = SqliteContentSource.open();
        kinds = source.monsterSources().stream().collect(Collectors.toMap(kind -> kind.monster().monsterSlug(), Function.identity()));
    }

    @AfterAll
    static void close() {
        source.close();
    }

    // ---- the table ------------------------------------------------------------------------------

    /** The seed's rows, and that a row counts until the next one is reached. */
    @ParameterizedTest
    @CsvSource({"2, 0.25, false", "3, 0.25, false", "4, 0.5, false", "5, 0.5, false", "7, 0.5, false", "8, 1, true", "11, 1, true", "20, 1, true"})
    void theSeedSaysWhichBeastsADruidOfALevelMayChoose(int level, double maxChallengeRating, boolean flySpeed) {
        assertThat(BeastForms.limitsAt(source.featureText(BeastForms.WILD_SHAPE), level)).isEqualTo(new Limits(maxChallengeRating, flySpeed));
    }

    @Test
    void theTableEndsAtAnEmptyLine() {
        assertThat(BeastForms.limitsAt("Words. " + HEADER + "2 / 4 / 1/8 / No\n\n9 / 9 / 9 / Yes", 20)).isEqualTo(new Limits(0.125, false));
    }

    @ParameterizedTest
    @ValueSource(strings = {"2 / 4 / 1/4", "2 / 4 / one / No", "2 / 4 / 1/0 / No", "2 / 4 / 1/4 / Maybe", "two / 4 / 1/4 / No", ""})
    void aRowInAnotherFormIsRefused(String row) {
        String text = HEADER + row;
        assertThatThrownBy(() -> BeastForms.limitsAt(text, 3)).isInstanceOf(IllegalStateException.class).hasMessageContaining("not a row");
    }

    @Test
    void textWithoutTheTableAndALevelBeforeItsFirstRowAreRefused() {
        assertThatThrownBy(() -> BeastForms.limitsAt("You shape-shift into a Beast form.", 3))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("no table of Beast Shapes");
        String table = HEADER + "2 / 4 / 1/4 / No";
        assertThatThrownBy(() -> BeastForms.limitsAt(table, 1))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("nothing for a druid of level 1");
    }

    // ---- who may be chosen ----------------------------------------------------------------------

    @ParameterizedTest
    @CsvSource({
        "wolf, 0.25, false, true",
        "ape, 0.25, false, false", // Challenge Rating 1/2
        "ape, 0.5, false, true",
        "giant-wasp, 0.5, false, false", // it flies
        "giant-wasp, 0.5, true, true",
        "goblin-warrior, 1, true, false", // no Beast
    })
    void onlyABeastWithinTheLimitsIsAllowed(String slug, double maxChallengeRating, boolean flySpeed, boolean allowed) {
        assertThat(kinds).containsKey(slug);
        assertThat(new Limits(maxChallengeRating, flySpeed).allow(kinds.get(slug))).isEqualTo(allowed);
    }

    // ---- who is chosen --------------------------------------------------------------------------

    /** At level 5 the ape and the black bear deal 11 as well, with +5 and +4 to hit against the snake's +6. */
    @ParameterizedTest
    @CsvSource({
        "3, Giant Venomous Snake, 14, 40, 6, 0",
        "5, Giant Venomous Snake, 14, 40, 6, 0",
        "11, Lion, 12, 50, 5, 1",
        "17, Lion, 12, 50, 5, 1",
    })
    void theFormIsTheAllowedBeastWhoseActionDealsTheMost(int level, String name, int ac, int speedFt, int attackBonus, int extraAttacks) {
        CombatantSpec beast = BeastForms.bestFor(source, level);

        assertThat(beast.name()).isEqualTo(name);
        assertThat(List.of(beast.ac(), beast.speedFt(), beast.extraAttacks())).containsExactly(ac, speedFt, extraAttacks);
        assertThat(beast.attacks()).extracting(AttackProfile::attackBonus).containsOnly(attackBonus);
    }

    /** The form keeps the size of the Beast's stat block, as every creature made from a monster does. */
    @ParameterizedTest
    @CsvSource({"3, MEDIUM", "11, LARGE"})
    void theFormHasTheSizeOfTheBeast(int level, Size size) {
        assertThat(BeastForms.bestFor(source, level).size()).isEqualTo(size);
    }

    /**
     * What deals the most; of the horse, the panther and the elk, which deal 6.5 each, the one with +6 before those with +5; of
     * those two the one with the higher Armor Class; and of two that are alike in all of it the first by slug. A ghoul has two
     * ways to spend its action: the better one, of 18, counts and not the one of 4.5.
     */
    @ParameterizedTest
    @CsvSource({
        "wolf ape draft-horse, ape",
        "elk panther draft-horse, draft-horse",
        "elk panther, panther",
        "pony camel, camel",
        "ape ghoul, ghoul",
    })
    void amongEqualsTheAttackBonusThenTheArmorClassThenTheSlugDecides(String slugs, String best) {
        assertThat(BeastForms.best(Stream.of(slugs.split(" ")).map(slug -> MonsterCompiler.compile(kinds.get(slug)))))
                .map(MonsterTemplate::slug).contains(best);
    }
}
