package org.omnomnom.dnd.sim.domain.content.build;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.omnomnom.dnd.sim.adapter.out.content.SqliteContentSource;
import org.omnomnom.dnd.sim.domain.combat.HeroHabits;

/** Which habits a hero is built with. */
class HeroHabitsTest {

    private static final List<String> CLASSES = List.of("barbarian", "bard", "cleric", "druid", "fighter", "monk",
            "paladin", "ranger", "rogue", "sorcerer", "warlock", "wizard");

    private static SqliteContentSource source;

    @BeforeAll
    static void load() {
        source = SqliteContentSource.open();
    }

    @AfterAll
    static void close() {
        source.close();
    }

    @Test
    void theKitEverybodyGetsHasNoneOfTheNewHabits() {
        for (String classSlug : CLASSES) {
            for (int level = 1; level <= 20; level++) {
                assertThat(ClassKit.load(source, classSlug, level).habits()).as("%s %d", classSlug, level)
                        .isEqualTo(HeroHabits.RULES_25);
            }
        }
    }

    @Test
    void theHabitsAKitWasLoadedWithStayWithTheHeroAPersonPutsTogether() {
        ClassKit kit = ClassKit.load(source, "cleric", 5, HeroHabits.RULES_26);

        assertThat(kit.with(new HeroChoices(null)).habits()).isEqualTo(HeroHabits.RULES_26);
    }

    @Test
    void theOldRulesAreNoneOfTheHabitsAndTheNewRulesAllOfThem() {
        assertThat(HeroHabits.RULES_25).isEqualTo(new HeroHabits(false, false, false, false));
        assertThat(HeroHabits.RULES_26).isEqualTo(new HeroHabits(true, true, true, true));
    }
}
