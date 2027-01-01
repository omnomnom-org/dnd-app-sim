package org.omnomnom.dnd.sim.domain.ai;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;
import org.junit.jupiter.api.Test;
import org.omnomnom.dnd.sim.domain.combat.AttackKind;
import org.omnomnom.dnd.sim.domain.combat.AttackProfile;
import org.omnomnom.dnd.sim.domain.combat.Caught;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.CombatantSpec;
import org.omnomnom.dnd.sim.domain.combat.Encounter;
import org.omnomnom.dnd.sim.domain.combat.MoveOutcome;
import org.omnomnom.dnd.sim.domain.combat.SaveAction;
import org.omnomnom.dnd.sim.domain.combat.SavingThrow;
import org.omnomnom.dnd.sim.domain.combat.SelfSpell;
import org.omnomnom.dnd.sim.domain.combat.SpecialMove;
import org.omnomnom.dnd.sim.domain.combat.Threat;
import org.omnomnom.dnd.sim.domain.combat.TurnApi;
import org.omnomnom.dnd.sim.domain.combat.TurnPolicy;
import org.omnomnom.dnd.sim.domain.combat.TurnResources;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.event.EventLog;
import org.omnomnom.dnd.sim.domain.combat.spell.Spell;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.grid.Grid;
import org.omnomnom.dnd.sim.domain.grid.Passage;
import org.omnomnom.dnd.sim.domain.grid.Route;
import org.omnomnom.dnd.sim.domain.rng.LabeledRandom;
import org.omnomnom.dnd.sim.domain.scenario.Maps;
import org.omnomnom.dnd.sim.testsupport.Walks;

/**
 * How the policy closes in on a target: {@link MovementTactics#closeIn} walks the planner's route. It goes round walls
 * and creatures, never ends on an occupied cell, keeps out of a reach when it has the movement, takes what the route
 * provokes when it has not and can afford it, and plans nothing when it does not need to move. When it will not take
 * what a walk provokes, and whom it attacks then, is in {@code MovementPolicyTest}.
 */
class ApproachTest {

    private static final AttackProfile CLAW =
            AttackProfile.builder("Claw", AttackKind.MELEE, 20, Dice.of(0, 1, 4), DamageType.SLASHING).reachFt(5).build();

    private static Combatant creature(String id, Side side, Cell at, AttackProfile... attacks) {
        return new Combatant(CombatantSpec.builder(id, id, side, 3, AbilityScores.allTens(), 1, 100)
                .attacks(List.of(attacks))
                .position(at)
                .build());
    }

    /** Counts what a policy asks of the turn, and passes everything on. */
    private static final class Counting implements TurnApi {
        private final TurnApi api;
        int passages;
        int threats;
        int moves;

        Counting(TurnApi api) {
            this.api = api;
        }

        @Override
        public Combatant self() {
            return api.self();
        }

        @Override
        public TurnResources resources() {
            return api.resources();
        }

        @Override
        public List<Combatant> enemies() {
            return api.enemies();
        }

        @Override
        public List<Combatant> allies() {
            return api.allies();
        }

        @Override
        public List<Combatant> allAllies() {
            return api.allAllies();
        }

        @Override
        public OptionalInt secondWind() {
            return api.secondWind();
        }

        @Override
        public boolean actionSurge() {
            return api.actionSurge();
        }

        @Override
        public boolean dashForBonusAction() {
            return api.dashForBonusAction();
        }

        @Override
        public boolean disengage() {
            return api.disengage();
        }

        @Override
        public boolean disengageForBonusAction() {
            return api.disengageForBonusAction();
        }

        @Override
        public boolean hasSomewhereToRun(Combatant runner) {
            return api.hasSomewhereToRun(runner);
        }

        @Override
        public boolean isBeset() {
            return api.isBeset();
        }

        @Override
        public Grid grid() {
            return api.grid();
        }

        @Override
        public Passage passage() {
            passages++;
            return api.passage();
        }

        @Override
        public Map<Cell, Double> hurtfulGround() {
            return api.hurtfulGround();
        }

        @Override
        public List<Threat> threats() {
            threats++;
            return api.threats();
        }

        @Override
        public MoveOutcome move(Route route) {
            moves++;
            return api.move(route);
        }

        @Override
        public boolean standUp() {
            return api.standUp();
        }

        @Override
        public boolean escape() {
            return api.escape();
        }

        @Override
        public boolean wake(Combatant ally) {
            return api.wake(ally);
        }

        @Override
        public boolean actsBefore(Combatant first, Combatant second) {
            return api.actsBefore(first, second);
        }

        @Override
        public boolean dash() {
            return api.dash();
        }

        @Override
        public boolean steadyAim() {
            return api.steadyAim();
        }

        @Override
        public OptionalInt attack(Combatant target, AttackProfile profile, List<Combatant> thenAt) {
            return api.attack(target, profile, thenAt);
        }

        @Override
        public OptionalInt castSpell(Spell spell, Combatant target, Integer slotLevel, boolean quickened, List<Combatant> thenAt) {
            return api.castSpell(spell, target, slotLevel, quickened, thenAt);
        }

        @Override
        public OptionalInt castSpellAt(Spell spell, Cell point, Integer slotLevel, boolean quickened) {
            return api.castSpellAt(spell, point, slotLevel, quickened);
        }

        @Override
        public OptionalInt layOnHands(Combatant target) {
            return api.layOnHands(target);
        }

        @Override
        public boolean takeForm() {
            return api.takeForm();
        }

        @Override
        public boolean leaveForm() {
            return api.leaveForm();
        }

        @Override
        public boolean startLastingFeature() {
            return api.startLastingFeature();
        }

        @Override
        public boolean moveMark(Combatant target) {
            return api.moveMark(target);
        }

        @Override
        public List<SpecialMove> availableMoves() {
            return api.availableMoves();
        }

        @Override
        public boolean charge(SpecialMove.Charge charge) {
            return api.charge(charge);
        }

        @Override
        public boolean rampage(SpecialMove.Rampage rampage, Combatant target, Route walk) {
            return api.rampage(rampage, target, walk);
        }

        @Override
        public boolean teleport(SpecialMove.Teleport teleport, Cell cell) {
            return api.teleport(teleport, cell);
        }

        @Override
        public boolean castOnItself(SelfSpell spell) {
            return api.castOnItself(spell);
        }

        @Override
        public List<SaveAction> availableSaveActions() {
            return api.availableSaveActions();
        }

        @Override
        public boolean isReady(Combatant creature, SaveAction action) {
            return api.isReady(creature, action);
        }

        @Override
        public Caught caught(SaveAction action, List<Cell> aims) {
            return api.caught(action, aims);
        }

        @Override
        public Caught caught(Spell spell, Cell aim) {
            return api.caught(spell, aim);
        }

        @Override
        public double chanceToFail(Combatant victim, SavingThrow save) {
            return api.chanceToFail(victim, save);
        }

        @Override
        public Caught openTo(SaveAction action) {
            return api.openTo(action);
        }

        @Override
        public Caught openTo(Spell spell) {
            return api.openTo(spell);
        }

        @Override
        public OptionalInt useSaveAction(SaveAction action, List<Cell> aims) {
            return api.useSaveAction(action, aims);
        }

        @Override
        public OptionalInt useInRoutine(SaveAction action, List<Cell> aims) {
            return api.useInRoutine(action, aims);
        }

        @Override
        public List<SaveAction> breaths() {
            return api.breaths();
        }

        @Override
        public OptionalInt breathe(SaveAction action, List<Cell> aims) {
            return api.breathe(action, aims);
        }
    }

    /**
     * One round in which {@code mover} closes in on {@code target} to within {@code rangeFt} and everybody else
     * stands still. Returns what the mover's turn asked of the engine.
     */
    private static Counting approach(Grid grid, EventLog log, Combatant mover, Combatant target, int rangeFt, Combatant... others) {
        List<Combatant> all = new ArrayList<>(List.of(mover, target));
        all.addAll(List.of(others));
        Counting[] asked = new Counting[1];
        TurnPolicy closeIn = api -> {
            asked[0] = new Counting(api);
            new MovementTactics(asked[0], TacticsWeights.DEFAULT).closeIn(target, rangeFt);
        };
        Encounter e = Encounter.builder(grid, all, new LabeledRandom(11))
                .policyFor(c -> c == mover ? closeIn : TurnPolicy.IDLE)
                .sink(log)
                .build();
        e.rollInitiative();
        e.runRound();
        return asked[0];
    }

    private static List<CombatEvent.Move> moves(EventLog log) {
        return log.of(CombatEvent.Move.class);
    }

    @Test
    void onOpenGroundItWalksStraightToTheNearestCellInReachWithTheFewestDiagonalSteps() {
        Combatant mover = creature("mover", Side.ENEMY, new Cell(2, 2));
        Combatant target = creature("target", Side.PARTY, new Cell(6, 4));
        EventLog log = new EventLog();

        approach(Grid.open(12, 12), log, mover, target, 5);

        // Three cells beside the target are three steps away. The old move went down the line to (5, 4), two
        // diagonal steps; the planner takes the one that needs only one, (5, 3).
        assertThat(moves(log)).containsExactly(Walks.straight("mover", new Cell(2, 2), new Cell(5, 3), 15));
    }

    @Test
    void itComesThroughTheDoorwayToATargetThatIsNotOnItsRow() {
        // The corridor map: a wall down the middle with a doorway at (8, 4). The straight line from the monster to
        // the hero crosses the wall, and the old straight-line move stood still.
        Combatant monster = creature("monster", Side.ENEMY, new Cell(10, 6));
        Combatant hero = creature("hero", Side.PARTY, new Cell(6, 2));
        EventLog log = new EventLog();

        approach(Maps.CORRIDOR_CHOKEPOINT.grid(), log, monster, hero, 5);

        assertThat(monster.position()).isEqualTo(new Cell(7, 3));
        assertThat(moves(log)).hasSize(1);
        assertThat(moves(log).get(0).path())
                .containsExactly(new Cell(10, 6), new Cell(9, 5), new Cell(8, 4), new Cell(7, 3));
    }

    @Test
    void twoCreaturesMakingForTheSameTargetEndOnTwoCells() {
        Combatant target = creature("target", Side.PARTY, new Cell(8, 5));
        Combatant first = creature("first", Side.ENEMY, new Cell(3, 5));
        Combatant second = creature("second", Side.ENEMY, new Cell(2, 5));
        EventLog log = new EventLog();
        Encounter e = Encounter.builder(Grid.open(12, 12), List.of(first, second, target), new LabeledRandom(11))
                .policyFor(c -> c == target ? TurnPolicy.IDLE : api -> new MovementTactics(api, TacticsWeights.DEFAULT).closeIn(target, 5))
                .sink(log)
                .build();
        e.rollInitiative();
        e.runRound();

        // on the old straight line both would have ended on (7, 5)
        assertThat(List.of(first.position(), second.position())).doesNotHaveDuplicates().contains(new Cell(7, 5));
        for (Combatant c : List.of(first, second)) {
            assertThat(Maps.OPEN_FIELD.grid().distanceFt(c.position(), target.position())).as("%s is beside the target", c.id()).isEqualTo(5);
        }
    }

    @Test
    void aTargetWithEveryCellRoundItTakenIsClosedUpOnAndNobodyIsStoodOn() {
        Combatant target = creature("target", Side.PARTY, new Cell(0, 0));
        Combatant mover = creature("mover", Side.ENEMY, new Cell(6, 0));
        EventLog log = new EventLog();

        approach(Grid.open(12, 12), log, mover, target, 5,
                creature("m0", Side.ENEMY, new Cell(1, 0)), creature("m1", Side.ENEMY, new Cell(0, 1)), creature("m2", Side.ENEMY, new Cell(1, 1)));

        assertThat(mover.position()).as("behind the nearest of those in the way").isEqualTo(new Cell(2, 0));
    }

    @Test
    void aCreatureAlreadyInRangePlansNothing() {
        Combatant mover = creature("mover", Side.ENEMY, new Cell(2, 2));
        Combatant target = creature("target", Side.PARTY, new Cell(4, 3));
        EventLog log = new EventLog();

        Counting asked = approach(Grid.open(12, 12), log, mover, target, 10);

        assertThat(asked.passages).isZero();
        assertThat(asked.threats).isZero();
        assertThat(asked.moves).isZero();
        assertThat(moves(log)).isEmpty();
    }

    @Test
    void aCreatureOneCellOutOfRangePlansAndMoves() {
        Combatant mover = creature("mover", Side.ENEMY, new Cell(2, 2));
        Combatant target = creature("target", Side.PARTY, new Cell(5, 3));
        EventLog log = new EventLog();

        Counting asked = approach(Grid.open(12, 12), log, mover, target, 10);

        assertThat(asked.passages).isEqualTo(1);
        assertThat(asked.threats).isEqualTo(1);
        assertThat(asked.moves).isEqualTo(1);
        assertThat(moves(log)).containsExactly(Walks.straight("mover", new Cell(2, 2), new Cell(3, 2), 5));
    }

    @Test
    void aCreatureWithoutMovementForAStepPlansNothing() {
        Combatant held = creature("held", Side.ENEMY, new Cell(2, 2));
        held.addCondition(Condition.GRAPPLED);
        Combatant target = creature("target", Side.PARTY, new Cell(8, 2));
        EventLog log = new EventLog();

        Counting asked = approach(Grid.open(12, 12), log, held, target, 5);

        assertThat(asked.passages).isZero();
        assertThat(asked.threats).isZero();
        assertThat(asked.moves).isZero();
        assertThat(held.position()).isEqualTo(new Cell(2, 2));
    }

    @Test
    void itSpendsFiveFeetMoreToKeepOutOfAReachItWouldOtherwiseLeave() {
        // The straight way along the row passes under a guard and leaves its reach; one row lower it does not.
        Combatant mover = creature("mover", Side.PARTY, new Cell(1, 5));
        Combatant target = creature("target", Side.ENEMY, new Cell(7, 5));
        Combatant guard = creature("guard", Side.ENEMY, new Cell(4, 4), CLAW);
        EventLog log = new EventLog();

        approach(Grid.open(12, 12), log, mover, target, 5, guard);

        assertThat(log.of(CombatEvent.Opportunity.class)).isEmpty();
        assertThat(mover.hp()).isEqualTo(100);
        assertThat(mover.position()).isEqualTo(new Cell(6, 6));
        assertThat(moves(log)).hasSize(1);
        assertThat(moves(log).get(0).path())
                .startsWith(new Cell(1, 5))
                .endsWith(new Cell(6, 6))
                .hasSize(6)
                .doesNotContain(new Cell(3, 5), new Cell(4, 5), new Cell(5, 5));
    }

    @Test
    void itWalksStraightPastACreatureWhoseReactionIsSpent() {
        // The same field, but the guard cannot react: nobody's reach is in the way, and the straight row is taken.
        Combatant mover = creature("mover", Side.PARTY, new Cell(1, 5));
        Combatant target = creature("target", Side.ENEMY, new Cell(7, 5));
        Combatant guard = creature("guard", Side.ENEMY, new Cell(4, 4), CLAW);
        guard.addCondition(Condition.STUNNED);
        EventLog log = new EventLog();

        approach(Grid.open(12, 12), log, mover, target, 5, guard);

        assertThat(moves(log)).containsExactly(Walks.straight("mover", new Cell(1, 5), new Cell(6, 5), 25));
    }

    @Test
    void itTakesTheOpportunityAttackWhenNoWalkKeepsItOutOfTheReach() {
        // The mover starts next to the guard and its target is on the far side of the field: every walk leaves.
        Combatant mover = creature("mover", Side.PARTY, new Cell(2, 5));
        Combatant target = creature("target", Side.ENEMY, new Cell(9, 5));
        Combatant guard = creature("guard", Side.ENEMY, new Cell(1, 5), CLAW);
        EventLog log = new EventLog();

        approach(Grid.open(12, 12), log, mover, target, 5, guard);

        assertThat(log.of(CombatEvent.Opportunity.class)).containsExactly(new CombatEvent.Opportunity("guard", "mover", true, 4, 4));
        assertThat(mover.hp()).isEqualTo(96);
        assertThat(mover.position()).isEqualTo(new Cell(8, 5));
    }
}
