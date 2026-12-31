package org.omnomnom.dnd.sim.domain.combat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.omnomnom.dnd.sim.domain.combat.Skirmish.at;
import static org.omnomnom.dnd.sim.domain.combat.Skirmish.route;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Area;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.grid.Grid;
import org.omnomnom.dnd.sim.domain.rng.LabeledRandom;
import org.omnomnom.dnd.sim.domain.rng.Rng;

/** Ground that hurts takes its damage for every 5 feet a creature travels into it or within it, walking or pushed. */
class ThornsTest {

    private static final Grid OPEN = Grid.open(24, 6);
    private static final Ground.Harm SPIKES = new Ground.Harm(Dice.of(2, 4), DamageType.PIERCING);
    private static final ForcedMove PUSH = new ForcedMove(ForcedMove.Way.AWAY, 10);

    private static Set<Cell> columns(int from, int to) {
        Set<Cell> cells = new LinkedHashSet<>();
        for (int x = from; x <= to; x++) {
            for (int y = 0; y < 6; y++) {
                cells.add(at(x, y));
            }
        }
        return cells;
    }

    /** A druid far off who has laid thorns over these columns. */
    private static Skirmish thorns(Set<Cell> cells, Combatant... others) {
        return thorns(OPEN, cells, others);
    }

    private static Skirmish thorns(Grid grid, Set<Cell> cells, Combatant... others) {
        Combatant druid = Skirmish.hero("druid", 40, at(20, 0));
        List<Combatant> all = new ArrayList<>(List.of(druid));
        all.addAll(List.of(others));
        Skirmish fight = Skirmish.on(grid, all.toArray(Combatant[]::new));
        fight.ctx().grounds().lay(new Ground("druid", "Spike Growth", cells, true, SPIKES));
        druid.setConcentratingOn("spike-growth");
        return fight;
    }

    /** What the first rolls of the thorns' own stream come to. */
    private static int rolled(int times) {
        Rng dice = new LabeledRandom(Skirmish.SEED).stream("druid:Spike Growth:ground");
        int sum = 0;
        for (int i = 0; i < times; i++) {
            sum += Dice.of(2, 4).roll(dice);
        }
        return sum;
    }

    private static Combatant enemy(int hp, Cell at) {
        return new Combatant(Skirmish.spec("foe", Side.ENEMY, hp, at).build());
    }

    private static List<Integer> damage(Skirmish fight) {
        return fight.of(CombatEvent.AbilityUse.class).stream().map(CombatEvent.AbilityUse::damage).toList();
    }

    @Test
    void thirtyFeetOfThornsAreSixTimesTwoDiceAndSixtyFeetOfMovement() {
        Combatant foe = enemy(100, at(0, 2));
        Skirmish fight = thorns(columns(1, 6), foe);
        TurnResources resources = new TurnResources(60, 0);

        MoveOutcome outcome = fight.resolvers().movement().move(foe,
                route(at(0, 2), at(1, 2), at(2, 2), at(3, 2), at(4, 2), at(5, 2), at(6, 2)), resources);

        assertThat(outcome).isEqualTo(MoveOutcome.ARRIVED);
        assertThat(resources.movementFt).isZero();
        assertThat(damage(fight)).hasSize(6);
        assertThat(100 - foe.hp()).isEqualTo(rolled(6));
    }

    @Test
    void everyStepOfTheWayIsLoggedBeforeWhatItCosts() {
        Combatant foe = enemy(100, at(0, 2));
        Skirmish fight = thorns(columns(1, 2), foe);

        fight.resolvers().movement().move(foe, route(at(0, 2), at(1, 2), at(2, 2), at(3, 2)), new TurnResources(60, 0));

        assertThat(fight.events().stream().skip(1).map(e -> e.getClass().getSimpleName()))
                .containsExactly("Move", "AbilityUse", "Move", "AbilityUse", "Move");
    }

    @Test
    void aStepThatLeavesThemCostsNothing() {
        Combatant foe = enemy(100, at(1, 2));
        Skirmish fight = thorns(columns(1, 1), foe);

        fight.resolvers().movement().move(foe, route(at(1, 2), at(0, 2)), new TurnResources(30, 0));

        assertThat(foe.hp()).isEqualTo(100);
    }

    @Test
    void aDiagonalStepIsFiveFeetToo() {
        Combatant foe = enemy(100, at(0, 0));
        Skirmish fight = thorns(columns(1, 3), foe);

        fight.resolvers().movement().move(foe, route(at(0, 0), at(1, 1), at(2, 2)), new TurnResources(30, 0));

        assertThat(damage(fight)).hasSize(2);
    }

    @Test
    void aCellOfTenFeetIsTwiceFive() {
        Combatant foe = enemy(100, at(0, 2));
        Skirmish fight = thorns(Grid.builder(24, 6, 10).build(), columns(1, 1), foe);

        fight.resolvers().movement().move(foe, route(at(0, 2), at(1, 2)), new TurnResources(30, 0));

        assertThat(100 - foe.hp()).isEqualTo(rolled(2));
    }

    @Test
    void theCasterAndItsFriendsAreHurtAndSlowedLikeAnybody() {
        Combatant friend = Skirmish.hero("friend", 100, at(0, 2));
        Skirmish fight = thorns(columns(1, 2), friend);
        TurnResources resources = new TurnResources(30, 0);

        fight.resolvers().movement().move(friend, route(at(0, 2), at(1, 2), at(2, 2)), resources);

        assertThat(resources.movementFt).isEqualTo(10);
        assertThat(fight.of(CombatEvent.CaughtFriends.class)).extracting(CombatEvent.CaughtFriends::source).hasSize(2)
                .containsOnly("druid");
    }

    @Test
    void aCreatureThatDropsStopsInThatSquare() {
        Combatant foe = enemy(2, at(0, 2));
        Skirmish fight = thorns(columns(1, 6), foe);

        MoveOutcome outcome = fight.resolvers().movement().move(foe, route(at(0, 2), at(1, 2), at(2, 2), at(3, 2)),
                new TurnResources(60, 0));

        assertThat(outcome).isEqualTo(MoveOutcome.STOPPED);
        assertThat(foe.position()).isEqualTo(at(1, 2));
        assertThat(damage(fight)).hasSize(1);
    }

    @Test
    void oneThatFallsUnconsciousOnAFriendsSquareIsPutBackOffIt() {
        Combatant walker = Skirmish.hero("walker", 40, at(0, 2));
        walker.loseHitPoints(38);
        Combatant friend = Skirmish.hero("friend", 100, at(1, 2));
        Skirmish fight = thorns(columns(1, 2), walker, friend);

        fight.resolvers().movement().move(walker, route(at(0, 2), at(1, 2), at(2, 2)), new TurnResources(60, 0));

        assertThat(walker.dead()).isFalse();
        assertThat(walker.position()).isEqualTo(at(0, 2));
    }

    @Test
    void theThornsGoWithTheConcentrationThatTheirOwnDamageBreaks() {
        Combatant druid = new Combatant(Skirmish.spec("druid", Side.PARTY, 100, at(0, 2))
                .saveBonuses(Map.of(Ability.CON, -60)).build());
        Skirmish fight = Skirmish.on(OPEN, druid);
        fight.ctx().grounds().lay(new Ground("druid", "Spike Growth", columns(1, 6), true, SPIKES));
        druid.setConcentratingOn("spike-growth");
        TurnResources resources = new TurnResources(30, 0);

        MoveOutcome outcome = fight.resolvers().movement().move(druid, route(at(0, 2), at(1, 2), at(2, 2), at(3, 2)), resources);

        assertThat(outcome).isEqualTo(MoveOutcome.ARRIVED);
        assertThat(fight.ctx().grid()).isSameAs(OPEN);
        assertThat(damage(fight).size() + fight.of(CombatEvent.CaughtFriends.class).size()).isEqualTo(1);
        // Ten feet for the step into the thorns, five for each of the two after they were gone.
        assertThat(resources.movementFt).isEqualTo(10);
    }

    @Test
    void aPushOfTenFeetIsTwoTimes() {
        Combatant caster = Skirmish.hero("caster", 40, at(0, 2));
        Combatant foe = enemy(100, at(1, 2));
        Skirmish fight = thorns(columns(1, 6), caster, foe);

        fight.forcedMovement().move(foe, caster, PUSH);

        assertThat(foe.position()).isEqualTo(at(3, 2));
        assertThat(damage(fight)).hasSize(2);
        assertThat(100 - foe.hp()).isEqualTo(rolled(2));
        assertThat(fight.of(CombatEvent.Move.class)).extracting(CombatEvent.Move::path)
                .containsExactly(List.of(at(1, 2), at(2, 2)), List.of(at(2, 2), at(3, 2)));
    }

    @Test
    void aPushThroughThemAndOutCostsOnlyTheSquaresInside() {
        Combatant caster = Skirmish.hero("caster", 40, at(0, 2));
        Combatant foe = enemy(100, at(1, 2));
        Skirmish fight = thorns(columns(2, 2), caster, foe);

        fight.forcedMovement().move(foe, caster, PUSH);

        assertThat(damage(fight)).hasSize(1);
        assertThat(fight.of(CombatEvent.Move.class)).extracting(CombatEvent.Move::path)
                .containsExactly(List.of(at(1, 2), at(2, 2)), List.of(at(2, 2), at(3, 2)));
    }

    @Test
    void aPullCountsAsAPushDoes() {
        Combatant caster = Skirmish.hero("caster", 40, at(0, 2));
        Combatant foe = enemy(100, at(6, 2));
        Skirmish fight = thorns(columns(3, 6), caster, foe);

        fight.forcedMovement().move(foe, caster, new ForcedMove(ForcedMove.Way.TOWARD, 15));

        assertThat(damage(fight)).hasSize(3);
    }

    @Test
    void oneThatDropsWhileItIsPushedStaysWhereItDropped() {
        Combatant caster = Skirmish.hero("caster", 40, at(0, 2));
        Combatant foe = enemy(2, at(1, 2));
        Skirmish fight = thorns(columns(2, 6), caster, foe);

        fight.forcedMovement().move(foe, caster, PUSH);

        assertThat(foe.position()).isEqualTo(at(2, 2));
        assertThat(damage(fight)).hasSize(1);
    }

    @Test
    void nothingThatComesAfterAPushIsLaidOnOneThatItKilled() {
        Combatant caster = Skirmish.hero("caster", 40, at(0, 2));
        Combatant foe = enemy(2, at(1, 2));
        Skirmish fight = thorns(columns(2, 6), caster, foe);
        Rider knockOver = new Rider(Set.of(Condition.PRONE), Rider.Until.END_OF_TARGET_TURN, null, Limits.NONE, null, false, null,
                null, PUSH);
        SaveAction shove = new SaveAction("Shove", SaveAction.Cost.ACTION, new Area.Cone(15), Ability.STR, 30, null, null, List.of(),
                false, false, new SaveAction.Usage.AtWill(), List.of(knockOver), null, null);

        new Riders(new Rolls(fight.ctx()), fight.effects(), fight.resolvers().concentration(), fight.forcedMovement(), null)
                .onFailedSave(List.of(foe), caster, shove);

        assertThat(foe.dead()).isTrue();
        assertThat(fight.of(CombatEvent.ConditionChange.class)).isEmpty();
    }

    @Test
    void aTeleportCostsNothingOnTheWayNorOnArrival() {
        Combatant foe = enemy(100, at(0, 2));
        Skirmish fight = thorns(columns(1, 6), foe);

        boolean gone = fight.resolvers().movement().teleport(foe, at(4, 2), 30);

        assertThat(gone).isTrue();
        assertThat(foe.hp()).isEqualTo(100);
    }
}
