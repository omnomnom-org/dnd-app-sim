package org.omnomnom.dnd.sim.domain.combat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.omnomnom.dnd.sim.domain.combat.Skirmish.at;

import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.grid.Grid;

/** Ground that is laid on the map and lifted again. */
class GroundsTest {

    private static final Cell WALL = at(5, 5);
    private static final Ground.Harm THORNS = new Ground.Harm(Dice.of(2, 4), DamageType.PIERCING);

    private final Grid map = Grid.builder(12, 8).wall(WALL).difficult(at(9, 7)).build();
    private final Combatant druid = Skirmish.hero("druid", 40, at(0, 0));
    private final Combatant foe = Skirmish.foe("foe", at(11, 0));
    private final Skirmish fight = Skirmish.on(map, druid, foe);

    private Ground plants(String owner) {
        return new Ground(owner, "Plants", Set.of(at(4, 5), WALL), true, null);
    }

    @ParameterizedTest(name = "{0} ft: {1}")
    @CsvSource({"5, 1", "10, 2", "7, 2", "3, 1", "0, 0"})
    void itIsRolledForOnceForEveryFiveFeetAndForAPartOfThemToo(int ft, int rolls) {
        assertThat(Ground.rollsFor(ft)).isEqualTo(rolls);
    }

    @Test
    void withoutAnyGroundTheFightIsOnTheVeryMapItBeganWith() {
        assertThat(fight.ctx().grid()).isSameAs(map);
    }

    @Test
    void groundThatIsNoDifficultTerrainLeavesTheMapAlone() {
        fight.ctx().grounds().lay(new Ground("druid", "Thorns", Set.of(at(4, 5)), false, THORNS));

        assertThat(fight.ctx().grid()).isSameAs(map);
    }

    @Test
    void difficultGroundSlowsItsCellsAndLeavesWallsAsTheyAre() {
        fight.ctx().grounds().lay(plants("druid"));

        Grid laid = fight.ctx().grid();
        assertThat(List.of(laid.isDifficult(at(4, 5)), laid.isWall(WALL), laid.isDifficult(WALL), laid.isDifficult(at(3, 5)),
                laid.isDifficult(at(9, 7)), map.isDifficult(at(4, 5))))
                .containsExactly(true, true, false, false, true, false);
    }

    @Test
    void theMapIsDrawnOnceAndNotForEveryLook() {
        fight.ctx().grounds().lay(plants("druid"));

        assertThat(fight.ctx().grid()).isSameAs(fight.ctx().grid());
    }

    @Test
    void theEndOfTheConcentrationLiftsItAndTheOldMapIsBack() {
        fight.ctx().grounds().lay(plants("druid"));
        druid.setConcentratingOn("plants");

        fight.resolvers().concentration().end(druid);

        assertThat(fight.ctx().grid()).isSameAs(map);
        assertThat(fight.events()).containsExactly(
                new CombatEvent.GroundLaid("druid", "Plants", List.copyOf(plants("druid").cells())),
                new CombatEvent.ConcentrationBroken("druid"),
                new CombatEvent.GroundLifted("druid", "Plants"));
    }

    @Test
    void anotherCastersGroundStays() {
        fight.ctx().grounds().lay(plants("druid"));
        fight.ctx().grounds().lay(new Ground("foe", "Mire", Set.of(at(6, 6)), true, null));

        fight.resolvers().concentration().end(druid);

        Grid left = fight.ctx().grid();
        assertThat(List.of(left.isDifficult(at(4, 5)), left.isDifficult(at(6, 6)))).containsExactly(false, true);
    }

    @Test
    void whoeverHasLaidGroundGoesOnConcentrating() {
        fight.ctx().grounds().lay(plants("druid"));

        fight.resolvers().concentration().on(druid, "plants");

        assertThat(druid.concentratingOn()).isEqualTo("plants");
    }

    @Test
    void oneWhoDropsLetsItsGroundGo() {
        fight.ctx().grounds().lay(plants("druid"));
        druid.setConcentratingOn("plants");

        fight.applier().deal(foe, druid, Damage.of(DamageType.FIRE, 40));

        assertThat(fight.ctx().grid()).isSameAs(map);
    }

    @Test
    void thornsOfOneNameHurtOnceAndOfAnotherAsWell() {
        Grounds grounds = fight.ctx().grounds();
        grounds.lay(new Ground("druid", "Thorns", Set.of(at(4, 5)), false, THORNS));
        grounds.lay(new Ground("foe", "Thorns", Set.of(at(4, 5)), false, THORNS));
        grounds.lay(new Ground("foe", "Coals", Set.of(at(4, 5)), false, THORNS));

        assertThat(grounds.hurting(at(4, 5))).extracting(Ground::owner, Ground::name)
                .containsExactly(tuple("druid", "Thorns"),
                        tuple("foe", "Coals"));
    }

    /** What a creature weighs that asks what a cell would cost it: a roll of each name for every 5 feet of the cell. */
    @ParameterizedTest
    @CsvSource({"5, 10", "10, 20"})
    void eachCellThatHurtsSaysWhatItDoesOnAverage(int cellFt, double both) {
        Skirmish wide = Skirmish.on(Grid.builder(12, 8, cellFt).build(), Skirmish.hero("druid", 40, at(0, 0)));
        Grounds grounds = wide.ctx().grounds();
        grounds.lay(new Ground("druid", "Thorns", Set.of(at(4, 5), at(5, 5)), false, THORNS));
        grounds.lay(new Ground("druid", "Thorns", Set.of(at(4, 5)), false, THORNS));
        grounds.lay(new Ground("druid", "Coals", Set.of(at(4, 5)), false, THORNS));

        assertThat(grounds.harm()).containsOnly(Map.entry(at(4, 5), both), Map.entry(at(5, 5), both / 2));
    }
}
