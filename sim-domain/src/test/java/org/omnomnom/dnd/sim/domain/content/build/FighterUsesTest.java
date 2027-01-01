package org.omnomnom.dnd.sim.domain.content.build;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.omnomnom.dnd.sim.adapter.out.content.SeedTables;
import org.omnomnom.dnd.sim.adapter.out.content.SqliteContentSource;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.HeroHabits;
import org.omnomnom.dnd.sim.domain.combat.ResourceIds;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterCatalog;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.opt.genome.Genomes;
import org.omnomnom.dnd.sim.domain.opt.genome.MartialCatalog;
import org.omnomnom.dnd.sim.testsupport.ReferenceBuilds;

/** Which heroes have uses of Second Wind and of Action Surge, how many, and what a rest gives back of them. */
class FighterUsesTest {

    private static final HeroHabits SECOND_WIND_ALONE = new HeroHabits(false, false, false, false, false, true, false, false);
    private static final HeroHabits ACTION_SURGE_ALONE = new HeroHabits(false, false, false, false, false, false, true, false);

    private static SqliteContentSource source;

    @BeforeAll
    static void load() {
        source = SqliteContentSource.open();
    }

    @AfterAll
    static void close() {
        source.close();
    }

    private static Combatant fighter(int level, HeroHabits habits) {
        return ClassKit.load(source, "fighter", level, habits)
                .martial("h", "Hero", Side.PARTY, new Cell(0, 0), AbilityScores.allTens(),
                        new Loadout(source.weapon("Greatsword"), true, null, false, null));
    }

    @Test
    void aFighterHasAsManyUsesOfSecondWindAsItsTableSaysAtEveryLevel() {
        try (SeedTables tables = SeedTables.open()) {
            for (int level = 1; level <= 20; level++) {
                assertThat(fighter(level, HeroHabits.RULES_26).resourceCount(ResourceIds.SECOND_WIND)).as("level %d", level)
                        .isEqualTo(tables.column("fighter", level, "secondWindUses"));
            }
        }
    }

    /** One use from level 2, two from level 17. */
    @Test
    void aFighterHasOneActionSurgeFromTheSecondLevelAndTwoFromTheSeventeenth() {
        for (int level = 1; level <= 20; level++) {
            int expected = level < 2 ? 0 : level < 17 ? 1 : 2;

            assertThat(fighter(level, HeroHabits.RULES_26).resourceCount(ResourceIds.ACTION_SURGE)).as("level %d", level)
                    .isEqualTo(expected);
        }
    }

    @Test
    void eachOfTheTwoHabitsGivesItsOwnPoolAlone() {
        Combatant wind = fighter(5, SECOND_WIND_ALONE);
        Combatant surge = fighter(5, ACTION_SURGE_ALONE);

        assertThat(wind.resourceCount(ResourceIds.SECOND_WIND)).isEqualTo(3);
        assertThat(wind.resourceCount(ResourceIds.ACTION_SURGE)).isZero();
        assertThat(surge.resourceCount(ResourceIds.SECOND_WIND)).isZero();
        assertThat(surge.resourceCount(ResourceIds.ACTION_SURGE)).isEqualTo(1);
    }

    @Test
    void aShortRestGivesOneSecondWindBackAndEveryActionSurgeAndALongRestAll() {
        Combatant fighter = fighter(17, HeroHabits.RULES_26);
        fighter.spendResource(ResourceIds.SECOND_WIND, 4);
        fighter.spendResource(ResourceIds.ACTION_SURGE, 2);

        fighter.shortRest();

        assertThat(fighter.resourceCount(ResourceIds.SECOND_WIND)).isEqualTo(1);
        assertThat(fighter.resourceCount(ResourceIds.ACTION_SURGE)).isEqualTo(2);

        fighter.spendResource(ResourceIds.ACTION_SURGE, 2);
        fighter.longRest();

        assertThat(fighter.resourceCount(ResourceIds.SECOND_WIND)).isEqualTo(4);
        assertThat(fighter.resourceCount(ResourceIds.ACTION_SURGE)).isEqualTo(2);
    }

    private static MartialCatalog catalog(HeroHabits habits, int level) {
        MartialCatalog catalog = MartialCatalog.load(source, MonsterCatalog.load(source), level);
        for (ReferenceBuilds.Build build : ReferenceBuilds.ALL) {
            catalog = catalog.with(build.genome().classSlug(),
                    ClassKit.load(source, build.genome().classSlug().code(), level, habits));
        }
        return catalog;
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 5, 11, 17})
    void underTheRulesInForceNoReferenceBuildHasEitherPool(int level) {
        MartialCatalog catalog = catalog(HeroHabits.STANDARD, level);

        for (ReferenceBuilds.Build build : ReferenceBuilds.ALL) {
            Combatant hero = Genomes.build(build.genome(), catalog, "hero");

            assertThat(hero.resourceCount(ResourceIds.SECOND_WIND)).as(build.name()).isZero();
            assertThat(hero.resourceCount(ResourceIds.ACTION_SURGE)).as(build.name()).isZero();
        }
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 5, 11, 17})
    void underTheNewRulesTheReferenceFighterHasThePoolsOfItsLevelAndNoOtherBuildAny(int level) {
        MartialCatalog catalog = catalog(HeroHabits.RULES_26, level);

        for (ReferenceBuilds.Build build : ReferenceBuilds.ALL) {
            Combatant hero = Genomes.build(build.genome(), catalog, "hero");
            boolean fighter = build.name().equals("fighter");

            assertThat(hero.resourceCount(ResourceIds.SECOND_WIND) > 0).as(build.name()).isEqualTo(fighter);
            assertThat(hero.resourceCount(ResourceIds.ACTION_SURGE) > 0).as(build.name()).isEqualTo(fighter && level >= 2);
        }
    }
}
