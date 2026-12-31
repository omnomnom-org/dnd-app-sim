package org.omnomnom.dnd.sim.domain.combat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.omnomnom.dnd.sim.domain.combat.Skirmish.at;
import static org.omnomnom.dnd.sim.domain.combat.Skirmish.foe;
import static org.omnomnom.dnd.sim.domain.combat.Skirmish.hero;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent.ConditionChange;
import org.omnomnom.dnd.sim.domain.combat.event.EventLog;
import org.omnomnom.dnd.sim.domain.combat.spell.Spell;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellKind;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellcastingSpec;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Area;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.grid.Grid;
import org.omnomnom.dnd.sim.domain.rng.LabeledRandom;

/**
 * A creature that is sent away. The seed, the gold dragon's Banish: "the target has the Incapacitated condition and is transported to
 * a harmless demiplane until the start of the dragon's next turn, at which point it reappears in an unoccupied space of the
 * dragon's choice within 120 feet of the dragon."
 */
class AwayTest {

    private static final Grid OPEN = Grid.open(20, 12);
    private static final String DRAGON = "dragon";
    private static final String GONE = "gone";
    private static final String BANISH = "Banish";
    private static final Cell ITS_CELL = at(8, 5);
    private static final int HP = 60;
    private static final int SPEED = 30;
    private static final int NEVER = -100;

    private static final Rider AWAY = new Rider(Set.of(Condition.INCAPACITATED), Rider.Until.START_OF_SOURCE_TURN, null, Limits.NONE.sendingAway(), null, false);
    private static final SaveAction BANISHING = action(BANISH, new Area.Single(120), AWAY);
    private static final SaveAction ROAR = action("Roar", new Area.Emanation(30));
    private static final AttackProfile CLAW = Skirmish.melee("Claw", 30, 5);
    private static final Spell HEALING = new Spell("mend", "Mend", 0, Spell.CastingTime.ACTION, 60, false,
            new SpellKind.Heal((slot, level) -> Dice.of(0, 1, 7), false));

    private final Combatant dragon = new Combatant(Skirmish.spec(DRAGON, Side.ENEMY, 100, at(5, 5))
            .attacks(List.of(CLAW)).saveActions(List.of(BANISHING, ROAR)).build());
    private final Combatant gone = frail(GONE, ITS_CELL);
    private final Combatant friend = frail("friend", at(9, 5));

    /** 10 Force damage to whoever fails, which is everybody here. */
    private static SaveAction action(String name, Area area, Rider... riders) {
        return new SaveAction(name, SaveAction.Cost.ACTION, area, Ability.CHA, 15, Dice.of(0, 1, 10), DamageType.FORCE, List.of(), false, false,
                new SaveAction.Usage.AtWill(), List.of(riders), null, null);
    }

    private static Combatant frail(String id, Cell at) {
        return new Combatant(Skirmish.spec(id, Side.PARTY, HP, at).attacks(List.of(CLAW)).saveBonuses(Map.of(Ability.CHA, NEVER))
                .spellcasting(new SpellcastingSpec(Ability.WIS, List.of(), List.of(HEALING), List.of(), false)).build());
    }

    private Skirmish skirmish;

    @BeforeEach
    void itIsSentAway() {
        skirmish = banishing(OPEN);
    }

    private Skirmish banishing(Grid grid, Combatant... more) {
        List<Combatant> all = new ArrayList<>(List.of(dragon, gone, friend));
        all.addAll(Arrays.asList(more));
        Skirmish fight = Skirmish.on(grid, all.toArray(Combatant[]::new));
        assertThat(fight.turnOf(dragon, 0).useSaveAction(BANISHING, gone.position())).hasValue(10);
        assertThat(gone.isAway()).isTrue();
        return fight;
    }

    // ---- nobody there --------------------------------------------------------------------------

    @Test
    void itIsNobodysTargetAndInNoArea() {
        TurnApi turn = skirmish.turnOf(dragon, SPEED);
        assertThat(turn.enemies()).containsExactly(friend);
        assertThat(turn.attack(gone, CLAW)).isEmpty();
        assertThat(turn.useSaveAction(BANISHING, ITS_CELL)).isEmpty();
        assertThat(turn.useSaveAction(ROAR, dragon.position())).hasValue(10);
        assertThat(friend.hp()).isEqualTo(HP - 10);
        assertThat(gone.hp()).as("what it lost before it went").isEqualTo(HP - 10);
        assertThat(skirmish.turnOf(dragon, SPEED).caught(ROAR, List.of(dragon.position())).fallen()).as("nor among the fallen").isEmpty();
    }

    @Test
    void anAreaDoesNotReachOneThatLiesAtNoHitPointsElsewhere() {
        CombatantTestAccess.setHp(gone, 0);
        skirmish.turnOf(dragon, SPEED).useSaveAction(ROAR, dragon.position());
        assertThat(gone.deathFailures()).isZero();
        assertThat(skirmish.turnOf(dragon, SPEED).caught(ROAR, List.of(dragon.position())).fallen()).isEmpty();
    }

    @Test
    void nobodyHelpsIt() {
        TurnApi turn = skirmish.turnOf(friend, SPEED);
        assertThat(turn.allies()).isEmpty();
        assertThat(turn.allAllies()).isEmpty();
        assertThat(turn.castSpell(HEALING, gone)).isEmpty();
        assertThat(gone.hp()).isEqualTo(HP - 10);
        comesRound();
        assertThat(skirmish.turnOf(friend, SPEED).castSpell(HEALING, gone)).isPresent();
        assertThat(gone.hp()).isEqualTo(HP - 3);
    }

    @Test
    void itsCellIsFreeForAnybody() {
        assertThat(skirmish.turnOf(dragon, SPEED).passage().canStop(ITS_CELL)).isTrue();
        assertThat(skirmish.turnOf(friend, SPEED).passage().canStop(ITS_CELL)).isTrue();
        new ForcedMovement(skirmish.ctx(), skirmish.effects()).move(friend, dragon, new ForcedMove(ForcedMove.Way.TOWARD, 15));
        assertThat(friend.position()).as("pulled across its cell").isEqualTo(at(6, 5));
    }

    @Test
    void itDoesNothingItself() {
        assertThat(skirmish.turnOf(gone, SPEED).attack(dragon, CLAW)).isEmpty();
        assertThat(Conditions.canAct(gone)).isFalse();
        assertThat(Conditions.canReact(gone)).isFalse();
        assertThat(skirmish.turnOf(dragon, SPEED).threats()).extracting(Threat::creature).containsExactly(friend);
    }

    // ---- what is on it, and what it had on others ------------------------------------------------

    private static EffectSpec grip(Combatant holder) {
        return EffectSpec.of(holder.id(), CLAW.name(), Ending.OPEN, Condition.GRAPPLED).limiting(Limits.NONE.withHold(new Limits.Hold(15, false, 60, 1, null)));
    }

    @Test
    void whatHeldItAndWhomItHeldAreFree() {
        Combatant other = foe("other", at(9, 6));
        Combatant held = frail("held", at(8, 6));
        Skirmish fight = Skirmish.on(OPEN, dragon, other, held, friend);
        fight.effects().apply(held, grip(dragon));
        fight.effects().apply(other, grip(held));
        fight.turnOf(dragon, 0).useSaveAction(BANISHING, held.position());
        assertThat(held.conditionList()).containsExactly(Condition.INCAPACITATED);
        assertThat(other.conditionList()).isEmpty();
        assertThat(fight.of(ConditionChange.class)).filteredOn(c -> !c.applied()).extracting(ConditionChange::cause)
                .containsExactly(ConditionChange.LET_GO, ConditionChange.LET_GO);
    }

    /** Incapacitated, it concentrates on nothing; what somebody else sustains on it stays on it. */
    @Test
    void whatItSustainedIsOverAndWhatIsSustainedOnItIsNot() {
        comesRound();
        gone.setConcentratingOn("hold");
        dragon.applyEffect(EffectSpec.of(GONE, "Hold", Ending.OPEN, Condition.BLINDED).heldBy(GONE));
        friend.setConcentratingOn("shield");
        gone.applyEffect(EffectSpec.of(friend.id(), "Shield", Ending.OPEN).limiting(Limits.NONE.withoutHealing()).heldBy(friend.id()));
        skirmish = banishing(OPEN);
        assertThat(gone.concentratingOn()).isNull();
        assertThat(dragon.conditionList()).isEmpty();
        comesRound();
        assertThat(friend.concentratingOn()).isEqualTo("shield");
        assertThat(gone.effects().active()).hasSize(1);
    }

    @Test
    void nobodyIsAfraidOfWhatIsNotThere() {
        dragon.applyEffect(EffectSpec.of(GONE, "Fear", Ending.OPEN, Condition.FRIGHTENED));
        assertThat(MovementRules.fearedBy(skirmish.ctx(), dragon)).isEmpty();
        assertThat(skirmish.ctx().roster().isThere(GONE)).isFalse();
        comesRound();
        assertThat(MovementRules.fearedBy(skirmish.ctx(), dragon)).containsExactly(gone);
        assertThat(skirmish.ctx().roster().isThere(GONE)).isTrue();
    }

    /** Whoever runs from it has nothing to run from. */
    @Test
    void nobodyRunsFromWhatIsNotThere() {
        dragon.applyEffect(EffectSpec.of(GONE, "Fear", Ending.OPEN, Condition.FRIGHTENED).limiting(Limits.NONE.compelling(Limits.Compulsion.FLIGHT)));
        Cell here = dragon.position();
        skirmish.resolvers().compulsions().flees(TurnActions.begin(dragon, new TurnResources(SPEED, 0), skirmish.resolvers()), TurnPolicy.IDLE);
        assertThat(dragon.position()).isEqualTo(here);
        comesRound();
        skirmish.resolvers().compulsions().flees(TurnActions.begin(dragon, new TurnResources(SPEED, 0), skirmish.resolvers()), TurnPolicy.IDLE);
        assertThat(dragon.position()).isNotEqualTo(here);
    }

    /** A creature that spends a Legendary Resistance on what limits its turns spends one on this. */
    @Test
    void toBeSentAwayIsALimitOnItsTurns() {
        assertThat(Limits.NONE.sendingAway().limitTurns()).isTrue();
        assertThat(Limits.NONE.sendingAway().doSomething()).isTrue();
    }

    /** "An aura that a turn starts in", and an ally's aura that would help with a save: neither reaches it. */
    @Test
    void noAuraReachesIt() {
        SaveAction stench = action("Stench", new Area.Emanation(30));
        Feature smells = new Feature() {
            @Override
            public String id() {
                return "stench";
            }

            @Override
            public Optional<SaveAction> aura(Combatant self) {
                return Optional.of(stench);
            }
        };
        Feature protects = new Feature() {
            @Override
            public String id() {
                return "protection";
            }

            @Override
            public int allySaveBonus(Combatant self, Combatant ally, int distanceFt) {
                return 5;
            }
        };
        Combatant smelly = new Combatant(Skirmish.spec("smelly", Side.ENEMY, 100, at(5, 6)).features(List.of(() -> smells)).build());
        Combatant paladin = new Combatant(Skirmish.spec("paladin", Side.PARTY, 100, at(9, 9)).features(List.of(() -> protects)).build());
        comesRound();
        CombatantTestAccess.setHp(gone, HP);
        Skirmish fight = banishing(OPEN, smelly, paladin);
        fight.resolvers().startOfTurn().comesTo(gone);
        assertThat(gone.hp()).isEqualTo(HP - 10);
        assertThat(fight.ctx().roster().auraSaveBonus(gone)).isZero();
        fight.effects().turnStarts(dragon);
        assertThat(fight.ctx().roster().auraSaveBonus(gone)).isEqualTo(5);
        fight.resolvers().startOfTurn().comesTo(gone);
        assertThat(gone.hp()).isEqualTo(HP - 20);
    }

    /** What burns it goes on burning it, it repeats its saves, and it can die there: then it does not come back. */
    @Test
    void whatIsOnItRunsOn() {
        Rider burning = new Rider(Set.of(), Rider.Until.OPEN, new RepeatSave(Ability.CON, 1, true),
                Limits.NONE.withOngoing(new Limits.Ongoing(Dice.of(0, 1, 7), DamageType.FIRE, null)), null, false);
        gone.applyEffect(burning.effect(dragon, "Embers", gone));
        skirmish.resolvers().startOfTurn().comesTo(gone);
        assertThat(gone.hp()).isEqualTo(HP - 17);
        skirmish.effects().endOfTurnOf(gone, "tick");
        skirmish.resolvers().startOfTurn().comesTo(gone);
        assertThat(gone.hp()).as("saved").isEqualTo(HP - 17);
        assertThat(gone.isAway()).isTrue();

        gone.applyEffect(burning.effect(dragon, "Embers", gone));
        CombatantTestAccess.setHp(gone, 0);
        IntStream.range(0, 3).forEach(i -> skirmish.resolvers().startOfTurn().comesTo(gone));
        assertThat(gone.dead()).isTrue();
        friend.setPosition(ITS_CELL);
        comesRound();
        assertThat(gone.position()).isEqualTo(ITS_CELL);
        assertThat(skirmish.of(CombatEvent.Move.class)).isEmpty();
    }

    // ---- the way back ----------------------------------------------------------------------------

    /** The dragon's turn has come round. */
    private void comesRound() {
        skirmish.effects().turnStarts(dragon);
    }

    @Test
    void itIsBackOnItsOwnCellWhenTheDragonsTurnComesRoundWhateverHasBecomeOfTheDragon() {
        skirmish.effects().turnStarts(friend);
        skirmish.effects().turnEnds(dragon);
        assertThat(gone.isAway()).isTrue();
        dragon.takeDamage(1000);
        comesRound();
        assertThat(gone.isAway()).isFalse();
        assertThat(gone.conditionList()).isEmpty();
        assertThat(gone.position()).isEqualTo(ITS_CELL);
        assertThat(skirmish.of(CombatEvent.Move.class)).as("it has not moved").isEmpty();
        assertThat(skirmish.of(ConditionChange.class)).last().isEqualTo(ConditionChange.lost(GONE, Condition.INCAPACITATED, DRAGON, ConditionChange.ENDED));
    }

    @Test
    void whenItsCellIsTakenItComesBackToTheNearestFreeOne() {
        friend.setPosition(ITS_CELL);
        comesRound();
        assertThat(gone.position()).isEqualTo(at(7, 4));
        assertThat(friend.position()).isEqualTo(ITS_CELL);
        assertThat(skirmish.of(CombatEvent.Move.class)).containsExactly(new CombatEvent.Move(GONE, ITS_CELL, at(7, 4), 0, List.of(ITS_CELL, at(7, 4))));
    }

    /** Walls and the living are passed over, the dead are not; and farther off when all around it is taken. */
    @Test
    void itComesBackToACellItCanStandOn() {
        comesRound();
        Combatant body = hero("body", 10, at(9, 4));
        body.takeDamage(1000);
        Grid walled = Grid.builder(20, 12).wall(at(7, 4)).build();
        skirmish = banishing(walled, foe("above", at(8, 4)), body);
        friend.setPosition(ITS_CELL);
        comesRound();
        assertThat(gone.position()).isEqualTo(at(9, 4));

        gone.setPosition(ITS_CELL);
        friend.setPosition(at(9, 5));
        List<Combatant> ring = new ArrayList<>();
        for (Cell cell : List.of(at(7, 4), at(8, 4), at(9, 4), at(7, 5), at(7, 6), at(8, 6), at(9, 6))) {
            ring.add(foe("ring" + ring.size(), cell));
        }
        ring.add(foe("on-it", at(1, 1)));
        skirmish = banishing(OPEN, ring.toArray(Combatant[]::new));
        ring.getLast().setPosition(ITS_CELL);
        comesRound();
        assertThat(gone.position()).as("two steps away, the first by row").isEqualTo(at(6, 3));
    }

    /** One cell, two that were sent away from it one after the other: the first back has it, the second one beside it. */
    @Test
    void twoThatLeftOneCellDoNotComeBackToIt() {
        friend.setPosition(ITS_CELL);
        assertThat(skirmish.turnOf(dragon, 0).useSaveAction(BANISHING, ITS_CELL)).hasValue(10);
        assertThat(friend.isAway()).isTrue();
        comesRound();
        assertThat(gone.position()).isEqualTo(ITS_CELL);
        assertThat(friend.position()).isEqualTo(at(7, 4));
    }

    // ---- the end of the fight --------------------------------------------------------------------

    /**
     * The dragon sends the only hero left away on its turn and gets it back on its next: the fight goes on, the hero loses the
     * turn between, and a second monster finds nobody to fight.
     */
    @Test
    void aSideIsNotBeatenWhileTheLastOfItIsAway() {
        CombatantTestAccess.setHp(friend, 0);
        friend.stabilize();
        Combatant drake = foe("drake", at(4, 5), CLAW);
        comesRound();
        EventLog log = new EventLog();
        List<OptionalInt> banishings = new ArrayList<>();
        List<List<Combatant>> seenByTheDrake = new ArrayList<>();
        Encounter fight = Encounter.builder(OPEN, List.of(dragon, drake, gone, friend), new LabeledRandom(Skirmish.SEED)).policyFor(c -> api -> {
            if (c == dragon) {
                banishings.add(api.useSaveAction(BANISHING, gone.position()));
            } else if (c == drake) {
                seenByTheDrake.add(api.enemies());
            }
        }).sink(log).build();
        fight.rollInitiative();
        fight.runRound();
        assertThat(gone.isAway()).isTrue();
        assertThat(fight.isOver()).isFalse();
        assertThat(fight.winner()).isNull();
        assertThat(gone.isStillStanding()).isTrue();
        assertThat(gone.isInTheFight()).isFalse();
        fight.runRound();
        assertThat(banishings).containsExactly(OptionalInt.of(10), OptionalInt.of(10));
        assertThat(seenByTheDrake).contains(List.of());
        assertThat(log.of(CombatEvent.ControlDenied.class)).isNotEmpty().allMatch(e -> e.equals(new CombatEvent.ControlDenied(GONE, DRAGON)));

        CombatantTestAccess.setHp(gone, 0);
        assertThat(fight.isOver()).isTrue();
        assertThat(fight.winner()).isEqualTo(Side.ENEMY);
    }
}
