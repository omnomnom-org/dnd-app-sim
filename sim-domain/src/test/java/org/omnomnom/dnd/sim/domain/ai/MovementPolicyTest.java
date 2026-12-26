package org.omnomnom.dnd.sim.domain.ai;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.assertj.core.api.Assertions.within;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.omnomnom.dnd.sim.domain.combat.AttackKind;
import org.omnomnom.dnd.sim.domain.combat.AttackProfile;
import org.omnomnom.dnd.sim.domain.combat.AttackRoutine;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.CombatantSpec;
import org.omnomnom.dnd.sim.domain.combat.Encounter;
import org.omnomnom.dnd.sim.domain.combat.ResourceIds;
import org.omnomnom.dnd.sim.domain.combat.ResourceSpec;
import org.omnomnom.dnd.sim.domain.combat.SaveAction;
import org.omnomnom.dnd.sim.domain.combat.Threat;
import org.omnomnom.dnd.sim.domain.combat.TurnApi;
import org.omnomnom.dnd.sim.domain.combat.TurnPolicy;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.event.EventLog;
import org.omnomnom.dnd.sim.domain.combat.spell.Spell;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellKind;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellcastingSpec;
import org.omnomnom.dnd.sim.domain.content.spell.SpellCatalog;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.core.DamageResponse;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Area;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.grid.Grid;
import org.omnomnom.dnd.sim.domain.grid.Route;
import org.omnomnom.dnd.sim.domain.rng.LabeledRandom;
import org.omnomnom.dnd.sim.domain.scenario.Maps;
import org.omnomnom.dnd.sim.testsupport.Walks;

/**
 * How the shared policy moves: round a reach when it has the movement, through one when it can afford the attack, and
 * not at all when it cannot; whom it attacks when it will not or cannot get to the creature it would rather attack;
 * and where it stands to do it. Every attack here hits on anything but a natural 1 and deals a fixed amount, so the
 * tests ask who was attacked and where creatures ended, not what was rolled.
 */
class MovementPolicyTest {

    /** Everybody's Armor Class. By what the policy counts {@link SureBlow#even} hits it half the time. */
    private static final int AC = 15;
    private static final long SEED = 11;
    private static final Grid FIELD = Grid.open(16, 12);
    private static final String MOVER = "mover";
    private static final String GUARD = "guard";
    private static final String PREY = "prey";
    private static final String SWORD = "Sword";
    private static final String BOW = "Shortbow";
    private static final String BESIDE = "beside";
    private static final String DECOY = "decoy";
    private static final String BLESS = "bless";
    private static final String PASSAGE = "passage";
    private static final String THREATS = "threats";

    private static final TurnPolicy POLICY = TacticalPolicy.DEFAULT;

    private static Dice flat(int damage) {
        return Dice.of(0, 1, damage);
    }

    private static AttackProfile melee(String name, int reachFt, int damage) {
        return SureBlow.even(AC, name, AttackKind.MELEE, damage, DamageType.SLASHING).reachFt(reachFt).build();
    }

    private static AttackProfile shortbow(int damage) {
        return SureBlow.even(AC, BOW, AttackKind.RANGED, damage, DamageType.PIERCING).rangeFt(80).rangeLongFt(320).build();
    }

    private static CombatantSpec.Builder spec(String id, Side side, Cell at, int hp) {
        return CombatantSpec.builder(id, id, side, 5, AbilityScores.allTens(), AC, hp).position(at);
    }

    private static Combatant creature(String id, Side side, Cell at, int hp, AttackProfile... attacks) {
        return new Combatant(spec(id, side, at, hp).attacks(List.of(attacks)).build());
    }

    /** A creature the mover would rather attack than any other: it has 1 Hit Point of 100 left, and no attack. */
    private static Combatant preyOf(Side side, Cell at) {
        Combatant prey = creature(PREY, side, at, 100);
        prey.takeDamage(99);
        return prey;
    }

    private static Cell at(int x, int y) {
        return new Cell(x, y);
    }

    /** So many rounds in which each creature is played by what {@code policies} gives it. */
    private static EventLog rounds(int rounds, Grid grid, Function<Combatant, TurnPolicy> policies, Combatant... all) {
        EventLog log = new EventLog();
        Encounter e = Encounter.builder(grid, List.of(all), new LabeledRandom(SEED)).policyFor(policies).sink(log).build();
        e.rollInitiative();
        for (int i = 0; i < rounds; i++) {
            e.runRound();
        }
        return log;
    }

    /** One round in which {@code actor} is played by {@code policy} and everybody else stands still. */
    private static EventLog turn(TurnPolicy policy, Grid grid, Combatant actor, Combatant... others) {
        List<Combatant> all = new ArrayList<>(List.of(actor));
        all.addAll(List.of(others));
        return rounds(1, grid, c -> c == actor ? policy : TurnPolicy.IDLE, all.toArray(Combatant[]::new));
    }

    private static List<String> attackedBy(EventLog log, String attacker) {
        return log.of(CombatEvent.Attack.class).stream().filter(a -> a.attacker().equals(attacker)).map(CombatEvent.Attack::target).toList();
    }

    private static List<CombatEvent.Move> movesOf(EventLog log, String id) {
        return log.of(CombatEvent.Move.class).stream().filter(m -> m.id().equals(id)).toList();
    }

    /** The policy, with the name of every call it makes on the turn written down. */
    private static TurnPolicy recording(TurnPolicy policy, List<String> calls) {
        return api -> policy.act((TurnApi) Proxy.newProxyInstance(TurnApi.class.getClassLoader(), new Class<?>[] {TurnApi.class},
                (proxy, method, args) -> {
                    calls.add(method.getName());
                    return method.invoke(api, args);
                }));
    }

    @Test
    void aCreatureRisksAQuarterOfItsHitPointsUnlessToldOtherwise() {
        assertThat(TacticsWeights.DEFAULT.provokeTolerance()).isEqualTo(0.25);
        assertThat(new TacticsWeights(2, 1, 0.1, 5)).isEqualTo(new TacticsWeights(2, 1, 0.1, 5, 0.25)).isEqualTo(TacticsWeights.DEFAULT);
        assertThat(new TacticsWeights(2, 1, 0.1, 5, 0.5)).isNotEqualTo(TacticsWeights.DEFAULT);
    }

    // ---- round a reach, through it, or not at all -----------------------------------------------

    @Test
    void itTakesTheLongerWalkRoundAReachWhenItsMovementAllows() {
        // The straight row to the prey passes under the guard and out of its reach; a row lower nothing is left. The
        // mover could not afford the guard's strike (4 expected, 2 tolerated), and does not have to.
        Combatant mover = creature(MOVER, Side.PARTY, at(1, 5), 8, melee(SWORD, 5, 5));
        Combatant guard = creature(GUARD, Side.ENEMY, at(4, 4), 100, melee("Claw", 5, 8));
        Combatant prey = preyOf(Side.ENEMY, at(7, 5));

        EventLog log = turn(POLICY, FIELD, mover, guard, prey);

        assertThat(log.of(CombatEvent.Opportunity.class)).isEmpty();
        assertThat(mover.hp()).isEqualTo(8);
        assertThat(movesOf(log, MOVER)).hasSize(1);
        assertThat(movesOf(log, MOVER).get(0).path()).endsWith(at(6, 6)).doesNotContain(at(3, 5), at(4, 5), at(5, 5));
        assertThat(attackedBy(log, MOVER)).containsExactly(PREY);
    }

    /** The mover stands next to a guard that claws for 8, and the prey is 30 ft east: every walk to it leaves the reach. */
    private static EventLog besideAGuard(TurnPolicy policy, int moverHp, Combatant guard) {
        Combatant mover = creature(MOVER, Side.PARTY, at(2, 5), moverHp, melee(SWORD, 5, 5));
        return turn(policy, FIELD, mover, guard, preyOf(Side.ENEMY, at(8, 5)));
    }

    private static Combatant aGuard() {
        return creature(GUARD, Side.ENEMY, at(1, 5), 100, melee("Claw", 5, 8));
    }

    @Test
    void aHealthyCreatureLeavesAReachWhenNoWalkKeepsItInside() {
        EventLog log = besideAGuard(POLICY, 100, aGuard());

        assertThat(log.of(CombatEvent.Opportunity.class)).extracting(CombatEvent.Opportunity::attacker, CombatEvent.Opportunity::target)
                .containsExactly(tuple(GUARD, MOVER));
        assertThat(attackedBy(log, MOVER)).containsExactly(PREY);
    }

    @Test
    void theSameCreatureAtLowHitPointsStaysAndAttacksTheOpponentBesideIt() {
        EventLog log = besideAGuard(POLICY, 10, aGuard());

        assertThat(log.of(CombatEvent.Opportunity.class)).isEmpty();
        assertThat(movesOf(log, MOVER)).isEmpty();
        assertThat(attackedBy(log, MOVER)).containsExactly(GUARD);
    }

    @Test
    void theAttackIsTakenWhenItIsExpectedToCostExactlyWhatIsToleratedAndRefusedAPointBelow() {
        // The claw is expected to deal 8 at one chance in two: 4. A quarter of 16 Hit Points is 4, of 15 it is 3.75.
        EventLog equal = besideAGuard(POLICY, 16, aGuard());
        EventLog short1 = besideAGuard(POLICY, 15, aGuard());

        assertThat(equal.of(CombatEvent.Opportunity.class)).hasSize(1);
        assertThat(attackedBy(equal, MOVER)).containsExactly(PREY);
        assertThat(short1.of(CombatEvent.Opportunity.class)).isEmpty();
        assertThat(attackedBy(short1, MOVER)).containsExactly(GUARD);
    }

    @Test
    void theToleranceIsAShareOfTheHitPointsLeftNotOfTheMost() {
        // 100 Hit Points at most, 15 left: a quarter of what is left does not cover the 4 expected.
        Combatant mover = creature(MOVER, Side.PARTY, at(2, 5), 100, melee(SWORD, 5, 5));
        mover.takeDamage(85);

        EventLog log = turn(POLICY, FIELD, mover, aGuard(), preyOf(Side.ENEMY, at(8, 5)));

        assertThat(log.of(CombatEvent.Opportunity.class)).isEmpty();
        assertThat(attackedBy(log, MOVER)).containsExactly(GUARD);
    }

    @Test
    void whatSeveralThreatsAreExpectedToDoIsAddedUp() {
        // Two guards, 4 expected of each: 32 Hit Points tolerate the 8, 31 do not, though either strike alone would do.
        for (int hp : new int[] {32, 31}) {
            Combatant mover = creature(MOVER, Side.PARTY, at(2, 5), hp, melee(SWORD, 5, 5));
            Combatant second = creature("second", Side.ENEMY, at(1, 6), 100, melee("Claw", 5, 8));

            EventLog log = turn(POLICY, FIELD, mover, aGuard(), second, preyOf(Side.ENEMY, at(8, 5)));

            assertThat(log.of(CombatEvent.Opportunity.class)).as("%d Hit Points", hp).hasSize(hp == 32 ? 2 : 0);
            assertThat(attackedBy(log, MOVER)).as("%d Hit Points", hp).hasSize(1).doesNotContain(hp == 32 ? GUARD : PREY);
        }
    }

    @Test
    void withAToleranceOfNothingNothingIsEverProvoked() {
        EventLog log = besideAGuard(TacticalPolicy.create(NEVER), 100_000, aGuard());

        assertThat(log.of(CombatEvent.Opportunity.class)).isEmpty();
        assertThat(movesOf(log, MOVER)).isEmpty();
        assertThat(attackedBy(log, MOVER)).containsExactly(GUARD);
    }

    @Test
    void aToleranceOfOneLetsItWalkThroughWhatItExpectsToSurvive() {
        TurnPolicy reckless = TacticalPolicy.create(new TacticsWeights(2, 1, 0.1, 5, 1));

        // 4 expected: with 4 Hit Points it goes, and is struck; with 3 it stays
        assertThat(besideAGuard(reckless, 4, aGuard()).of(CombatEvent.Opportunity.class)).hasSize(1);
        EventLog stays = besideAGuard(reckless, 3, aGuard());
        assertThat(stays.of(CombatEvent.Opportunity.class)).isEmpty();
        assertThat(attackedBy(stays, MOVER)).containsExactly(GUARD);
    }

    @Test
    void aGuardThatCannotReactIsWalkedPastFreely() {
        Combatant stunned = aGuard();
        stunned.addCondition(Condition.STUNNED);

        EventLog log = besideAGuard(POLICY, 10, stunned);

        assertThat(log.of(CombatEvent.Opportunity.class)).isEmpty();
        assertThat(attackedBy(log, MOVER)).containsExactly(PREY);
    }

    @Test
    void aSpentReactionOpensTheShortWay() {
        // The decoy walks out of the guard's reach first and is struck for it. The mover, which could not afford that
        // strike, then knows the guard has reacted and walks out of the same reach to the prey. The decoy is quick and
        // the guard slow, so that the guard's turn, on which it gets its reaction back, does not come between the two.
        Combatant guard = new Combatant(spec(GUARD, Side.ENEMY, at(1, 5), 100).attacks(List.of(melee("Claw", 5, 8)))
                .abilities(AbilityScores.of(10, 1, 10, 10, 10, 10)).build());
        Combatant decoy = new Combatant(spec(DECOY, Side.PARTY, at(2, 4), 100).abilities(AbilityScores.of(10, 30, 10, 10, 10, 10)).build());
        Combatant mover = creature(MOVER, Side.PARTY, at(2, 5), 10, melee(SWORD, 5, 5));
        Combatant prey = preyOf(Side.ENEMY, at(8, 5));
        TurnPolicy runAway = api -> Walks.to(api, at(5, 1));

        Map<Combatant, TurnPolicy> played = Map.of(mover, POLICY, decoy, runAway);
        EventLog log = rounds(1, FIELD, c -> played.getOrDefault(c, TurnPolicy.IDLE), guard, decoy, mover, prey);

        assertThat(log.of(CombatEvent.Turn.class)).extracting(CombatEvent.Turn::id).containsSubsequence(DECOY, MOVER, GUARD);
        assertThat(log.of(CombatEvent.Opportunity.class)).extracting(CombatEvent.Opportunity::target).containsExactly(DECOY);
        assertThat(attackedBy(log, MOVER)).containsExactly(PREY);
    }

    // ---- what a walk risks ----------------------------------------------------------------------

    private static Threat threat(String id, Cell at, int reachFt, int damage) {
        AttackProfile weapon = melee("Claw", reachFt, damage);
        return new Threat(creature(id, Side.ENEMY, at, 100, weapon), weapon);
    }

    private static final Combatant WALKER = creature("walker", Side.PARTY, at(2, 5), 100, melee("Sword", 5, 1));

    private static Route route(Cell... cells) {
        return new Route(List.of(cells));
    }

    @Test
    void aWalkRisksTheStrikeOfEachThreatWhoseReachItLeaves() {
        List<Threat> threats = List.of(threat("left", at(2, 4), 5, 8), threat("never", at(9, 9), 5, 100), threat("entered", at(6, 4), 5, 30));
        // along row 5: out of the first reach, nowhere near the second, into the third and no farther
        Route walk = route(at(2, 5), at(3, 5), at(4, 5), at(5, 5));

        assertThat(MovementTactics.exposure(WALKER, walk, threats, FIELD)).isEqualTo(4.0);
        assertThat(MovementTactics.exposure(WALKER, walk, List.of(), FIELD)).isZero();
    }

    private static Combatant armoured(int armorClass) {
        return new Combatant(spec("walker", Side.PARTY, at(2, 5), 100).ac(armorClass).build());
    }

    /** The strike is expected to do what the guard's bonus does against the walker's armour: 8 at half the rolls is 4. */
    @ParameterizedTest
    @CsvSource({"15, 4", "19, 2.4", "11, 5.6", "40, 0.4", "0, 7.6"})
    void aStrikeIsTheLessARiskTheHarderTheWalkerIsToHit(int armorClass, double expected) {
        List<Threat> threats = List.of(threat("left", at(2, 4), 5, 8));

        assertThat(MovementTactics.exposure(armoured(armorClass), route(at(2, 5), at(3, 5), at(4, 5)), threats, FIELD))
                .isCloseTo(expected, within(1e-12));
    }

    /** With 10 Hit Points it risks 2.5: 4 are too many for it, and in armour that lets one blow in four through 2 are not. */
    @ParameterizedTest
    @CsvSource({"15, guard", "20, prey"})
    void aCreatureInGoodArmourWalksPastAGuardThatAnotherStaysWith(int armorClass, String attacked) {
        Combatant mover = new Combatant(spec(MOVER, Side.PARTY, at(2, 5), 10).ac(armorClass).attacks(List.of(melee(SWORD, 5, 5))).build());

        EventLog log = turn(POLICY, FIELD, mover, aGuard(), preyOf(Side.ENEMY, at(8, 5)));

        assertThat(attackedBy(log, MOVER)).containsExactly(attacked);
    }

    @Test
    void aStrikeThatCannotHurtTheWalkerIsNoRisk() {
        DamageType claws = melee("Claw", 5, 8).damageType();
        Combatant proof = new Combatant(CombatantSpec.builder("proof", "Proof", Side.PARTY, 5, AbilityScores.allTens(), 10, 100)
                .position(at(2, 5)).damageResponses(Map.of(claws, DamageResponse.IMMUNE)).build());

        assertThat(MovementTactics.exposure(proof, route(at(2, 5), at(3, 5), at(4, 5)), List.of(threat("left", at(2, 4), 5, 8)), FIELD)).isZero();
    }

    @Test
    void aReachLeftTwiceIsCountedOnceForItsCreatureHasOneReaction() {
        List<Threat> threats = List.of(threat("twice", at(4, 4), 5, 8));
        Route outInAndOut = route(at(3, 5), at(2, 6), at(3, 6), at(4, 5), at(5, 6), at(6, 6));

        assertThat(MovementTactics.exposure(WALKER, outInAndOut, threats, FIELD)).isEqualTo(4.0);
    }

    @Test
    void whatIsRiskedIsSummedInTheOrderOfTheThreats() {
        // at a chance of 0.1, 0.1 + 0.2 + 0.3 and 0.3 + 0.2 + 0.1 differ in the last place: the sum follows the order given
        List<Threat> threats = List.of(threat("a", at(1, 4), 5, 1), threat("b", at(1, 5), 5, 2), threat("c", at(1, 6), 5, 3));
        Route walk = route(at(2, 5), at(3, 5));
        Combatant armoured = armoured(AC + 8);

        assertThat(MovementTactics.exposure(armoured, walk, threats, FIELD)).isEqualTo(0.1 * 1 + 0.1 * 2 + 0.1 * 3);
        assertThat(MovementTactics.exposure(armoured, walk, threats.reversed(), FIELD)).isEqualTo(0.1 * 3 + 0.1 * 2 + 0.1 * 1);
    }

    @Test
    void aLongReachIsLeftWhereItEndsAndNotAcrossAWall() {
        // A reach of 10 ft covers two cells out. Behind a wall it covers nothing, so nothing is left there.
        Grid walled = Grid.builder(12, 8).wall(at(3, 2)).wall(at(3, 3)).wall(at(3, 4)).wall(at(3, 1)).wall(at(3, 0)).wall(at(3, 5))
                .wall(at(3, 6)).wall(at(3, 7)).build();
        List<Threat> threats = List.of(threat("long", at(2, 3), 10, 8));

        assertThat(MovementTactics.exposure(WALKER, route(at(4, 3), at(5, 3), at(6, 3)), threats, Grid.open(12, 8))).isEqualTo(4.0);
        assertThat(MovementTactics.exposure(WALKER, route(at(4, 3), at(5, 3), at(6, 3)), threats, walled)).isZero();
        assertThat(MovementTactics.exposure(WALKER, route(at(3, 3), at(4, 3)), threats, Grid.open(12, 8))).as("still inside").isZero();
    }

    // ---- whom it attacks ------------------------------------------------------------------------

    /** A hero with every cell round it taken by an attacker that stands still. */
    private static List<Combatant> surrounded(Combatant hero) {
        List<Combatant> ring = new ArrayList<>();
        Cell c = hero.position();
        for (int dy = -1; dy <= 1; dy++) {
            for (int dx = -1; dx <= 1; dx++) {
                if (dx != 0 || dy != 0) {
                    ring.add(creature("ring" + ring.size(), Side.ENEMY, at(c.x() + dx, c.y() + dy), 100, melee(SWORD, 5, 5)));
                }
            }
        }
        return ring;
    }

    private static EventLog theNinth(Combatant ninth, Combatant... otherHeroes) {
        Combatant hero = preyOf(Side.PARTY, at(6, 4));
        List<Combatant> others = new ArrayList<>(surrounded(hero));
        others.add(hero);
        others.addAll(List.of(otherHeroes));
        return turn(POLICY, FIELD, ninth, others.toArray(Combatant[]::new));
    }

    @Test
    void withEightAttackersRoundItsTargetTheNinthTakesTheNextBestTargetItCanGetAt() {
        Combatant ninth = creature(MOVER, Side.ENEMY, at(6, 8), 100, melee(SWORD, 5, 5));
        Combatant near = creature("near", Side.PARTY, at(10, 7), 100);
        Combatant far = creature("far", Side.PARTY, at(15, 0), 1);

        EventLog log = theNinth(ninth, far, near);

        // the hero in the ring is the one it would rather attack, and "far" the next best; only "near" can be got at
        assertThat(attackedBy(log, MOVER)).containsExactly("near");
        assertThat(FIELD.distanceFt(ninth.position(), near.position())).isEqualTo(5);
    }

    @Test
    void withNoOtherTargetItClosesUpBehindTheOthersAndDoesNotAttackInMelee() {
        Combatant ninth = creature(MOVER, Side.ENEMY, at(6, 8), 100, melee(SWORD, 5, 5));

        EventLog log = theNinth(ninth);

        assertThat(ninth.position()).isEqualTo(at(6, 6));
        assertThat(attackedBy(log, MOVER)).isEmpty();
        assertThat(log.of(CombatEvent.Dash.class)).as("the step behind the others takes no Dash").isEmpty();
    }

    @Test
    void aMonsterWithARangedProfileInItsRoutineShootsFromTheQueue() {
        AttackProfile scimitar = melee("Scimitar", 5, 6);
        AttackRoutine either = new AttackRoutine(List.of(new AttackRoutine.Slot(List.of(scimitar, shortbow(4)))));
        Combatant ninth = new Combatant(spec(MOVER, Side.ENEMY, at(6, 8), 100).attacks(List.of(scimitar, shortbow(4))).routines(List.of(either)).build());

        EventLog log = theNinth(ninth);

        assertThat(ninth.position()).isEqualTo(at(6, 6));
        assertThat(log.of(CombatEvent.Attack.class)).filteredOn(a -> a.attacker().equals(MOVER))
                .extracting(CombatEvent.Attack::target, CombatEvent.Attack::weapon)
                .containsExactly(tuple(PREY, BOW));
    }

    @Test
    void aMonsterWithARoutineAttacksTheOpponentItCanGetAtAndTheOneItWouldRatherAttackWhenItCan() {
        AttackProfile claw = melee("Claw", 10, 6);
        AttackRoutine twoClaws = new AttackRoutine(List.of(new AttackRoutine.Slot(List.of(claw)), new AttackRoutine.Slot(List.of(claw))));
        for (int preyX : new int[] {15, 8}) {
            Combatant monster = new Combatant(spec(MOVER, Side.ENEMY, at(2, 5), 100).attacks(List.of(claw)).routines(List.of(twoClaws)).build());
            Combatant beside = creature(BESIDE, Side.PARTY, at(4, 5), 1000);

            EventLog log = turn(POLICY, FIELD, monster, preyOf(Side.PARTY, at(preyX, 5)), beside);

            assertThat(attackedBy(log, MOVER)).as("the prey at x = %d", preyX).isNotEmpty().containsOnly(preyX == 15 ? BESIDE : PREY);
        }
    }

    @Test
    void amongThoseItCanGetAtItTakesTheBestScoredNotTheNearest() {
        // The prey is out of reach this turn. Of the two it can get at, the one beside it is unhurt and the one three
        // cells off is nearly down.
        Combatant mover = creature(MOVER, Side.PARTY, at(2, 5), 100, melee(SWORD, 5, 5));
        Combatant beside = creature(BESIDE, Side.ENEMY, at(3, 5), 100);
        Combatant hurt = creature("hurt", Side.ENEMY, at(5, 8), 100);
        hurt.takeDamage(90);

        EventLog log = turn(POLICY, FIELD, mover, beside, preyOf(Side.ENEMY, at(15, 11)), hurt);

        assertThat(attackedBy(log, MOVER)).containsExactly("hurt");
    }

    @Test
    void ofEquallyGoodOpponentsItCanGetAtTheFirstInTheOrderOfTheFightIsTaken() {
        for (boolean northFirst : new boolean[] {true, false}) {
            Combatant mover = creature(MOVER, Side.PARTY, at(4, 5), 100, melee(SWORD, 5, 5));
            Combatant north = creature("north", Side.ENEMY, at(4, 3), 100);
            Combatant south = creature("south", Side.ENEMY, at(4, 7), 100);
            Combatant prey = preyOf(Side.ENEMY, at(15, 5));

            EventLog log = northFirst ? turn(POLICY, FIELD, mover, prey, north, south) : turn(POLICY, FIELD, mover, prey, south, north);

            assertThat(attackedBy(log, MOVER)).containsExactly(northFirst ? "north" : "south");
        }
    }

    @Test
    void itLeavesTheOpponentBesideItForTheOneItWouldRatherAttackWhenItCanAffordTo() {
        // the guard is in hand without a step, and is still not the one attacked
        EventLog log = besideAGuard(POLICY, 100, aGuard());

        assertThat(attackedBy(log, MOVER)).containsExactly(PREY);
    }

    @Test
    void aCreatureHeldInPlaceAttacksWhoeverIsInReachAndAsksNothingOfThePlanner() {
        Combatant mover = creature(MOVER, Side.PARTY, at(2, 5), 100, melee(SWORD, 5, 5));
        mover.addCondition(Condition.GRAPPLED);
        List<String> calls = new ArrayList<>();

        EventLog log = turn(recording(POLICY, calls), FIELD, mover, aGuard(), preyOf(Side.ENEMY, at(8, 5)));

        assertThat(attackedBy(log, MOVER)).containsExactly(GUARD);
        assertThat(calls).contains("attack").doesNotContain(PASSAGE, THREATS, "move");
    }

    /** What a ranger casts: Hunter's Mark, and no slots. */
    private static final SpellcastingSpec HUNTERS_MARK_ALONE =
            new SpellcastingSpec(Ability.WIS, List.of(), List.of(), List.of(SpellCatalog.HUNTERS_MARK), false);

    @Test
    void theMarkGoesOnTheCreatureAttacked() {
        // A ranger would rather attack the prey, which is too far off this turn, and attacks the opponent beside it.
        Combatant ranger = new Combatant(spec(MOVER, Side.PARTY, at(2, 5), 100).attacks(List.of(melee(SWORD, 5, 5)))
                .resources(List.of(ResourceSpec.longRest(ResourceIds.HUNTERS_MARK, 2))).spellcasting(HUNTERS_MARK_ALONE).build());
        Combatant beside = creature(BESIDE, Side.ENEMY, at(3, 5), 100);

        EventLog log = turn(POLICY, FIELD, ranger, preyOf(Side.ENEMY, at(15, 5)), beside);

        assertThat(log.of(CombatEvent.Marked.class)).containsExactly(new CombatEvent.Marked(MOVER, BESIDE));
        assertThat(attackedBy(log, MOVER)).containsExactly(BESIDE);
    }

    @Test
    void theMarkGoesOnTheCreatureItWouldRatherAttackWhenItCanGetAtIt() {
        Combatant ranger = new Combatant(spec(MOVER, Side.PARTY, at(2, 5), 100).attacks(List.of(melee(SWORD, 5, 5)))
                .resources(List.of(ResourceSpec.longRest(ResourceIds.HUNTERS_MARK, 2))).spellcasting(HUNTERS_MARK_ALONE).build());
        Combatant beside = creature(BESIDE, Side.ENEMY, at(3, 5), 100);

        EventLog log = turn(POLICY, FIELD, ranger, preyOf(Side.ENEMY, at(8, 5)), beside);

        assertThat(log.of(CombatEvent.Marked.class)).containsExactly(new CombatEvent.Marked(MOVER, PREY));
        assertThat(attackedBy(log, MOVER)).containsExactly(PREY);
    }

    @Test
    void aMonsterThatMarksGoesByTheRangeOfItsRoutineNotOfABareWeapon() {
        // Held in place, with a claw that reaches 10 ft: the opponent two cells off is in reach of the routine, and so
        // is the creature it marks and attacks. At a weapon's 5 ft it would have nobody, and mark the prey.
        AttackProfile claw = melee("Claw", 10, 6);
        Combatant monster = new Combatant(spec(MOVER, Side.ENEMY, at(2, 5), 100).attacks(List.of(claw))
                .routines(List.of(new AttackRoutine(List.of(new AttackRoutine.Slot(List.of(claw))))))
                .resources(List.of(ResourceSpec.longRest(ResourceIds.HUNTERS_MARK, 2))).spellcasting(HUNTERS_MARK_ALONE).build());
        monster.addCondition(Condition.GRAPPLED);
        Combatant near = creature("near", Side.PARTY, at(4, 5), 1000);

        EventLog log = turn(POLICY, FIELD, monster, preyOf(Side.PARTY, at(15, 5)), near);

        assertThat(log.of(CombatEvent.Marked.class)).containsExactly(new CombatEvent.Marked(MOVER, "near"));
        assertThat(attackedBy(log, MOVER)).containsExactly("near");
    }

    @Test
    void theCreatureMarkedIsTheCreatureItGoesOnToAttackEvenWhenTheTurnMovesInBetween() {
        // A hunter with a breath it would rather use on the prey. It marks the opponent it can get at, then walks
        // towards the prey for its breath, which reaches nobody. Whom it attacks was settled when it marked: with its
        // action unspent it makes for the creature it marked again, and does not turn on the prey. (No creature has
        // both a mark and a save action today; this is what "one creature, worked out once" means if one ever does.)
        SaveAction breath = new SaveAction("Breath", SaveAction.Cost.ACTION, new Area.Cone(15), Ability.DEX, 15, flat(40), DamageType.FIRE,
                List.of(), false, false, new SaveAction.Usage.AtWill(), List.of(), null, null);
        Combatant hunter = new Combatant(spec(MOVER, Side.ENEMY, at(8, 5), 100).attacks(List.of(melee(SWORD, 5, 5)))
                .saveActions(List.of(breath)).resources(List.of(ResourceSpec.longRest(ResourceIds.HUNTERS_MARK, 2))).spellcasting(HUNTERS_MARK_ALONE).build());
        Combatant marked = creature("marked", Side.PARTY, at(4, 5), 1000);
        Combatant sturdyPrey = creature(PREY, Side.PARTY, at(22, 5), 1000);
        sturdyPrey.takeDamage(900);
        Grid field = Grid.open(30, 12);

        EventLog log = turn(POLICY, field, hunter, sturdyPrey, marked);

        assertThat(log.of(CombatEvent.Marked.class)).containsExactly(new CombatEvent.Marked(MOVER, "marked"));
        assertThat(log.of(CombatEvent.AbilityUse.class)).isEmpty();
        assertThat(attackedBy(log, MOVER)).isEmpty();
        // 30 ft east for the breath, then back west with a Dash, towards the creature it marked
        assertThat(movesOf(log, MOVER)).extracting(CombatEvent.Move::to).containsExactly(at(14, 5), at(8, 5));
        assertThat(log.of(CombatEvent.Dash.class)).hasSize(1);
    }

    @Test
    void whatCountsAsOutOfReachAllowsForTheRangeOfTheWeapon() {
        // 100 ft off, and a bow that carries 80: four steps bring the prey into range, so it is the prey the archer
        // shoots, not the unarmed opponent beside it.
        Combatant archer = creature(MOVER, Side.PARTY, at(1, 5), 100, shortbow(5));
        Combatant beside = creature(BESIDE, Side.ENEMY, at(1, 6), 1000);

        EventLog log = turn(POLICY, Grid.open(30, 12), archer, preyOf(Side.ENEMY, at(21, 5)), beside);

        assertThat(movesOf(log, MOVER)).containsExactly(Walks.straight(MOVER, at(1, 5), at(5, 5), 20));
        assertThat(attackedBy(log, MOVER)).containsExactly(PREY);
    }

    @Test
    void aCasterWalksIntoRangeOfTheAllyItMeansToBuff() {
        // A blessing that carries 30 ft and a fighter 45 ft off: three steps, and the fighter is blessed. So is the
        // priest: a blessing covers its caster as one of the creatures in range.
        Spell bless = new Spell(BLESS, "Bless", 1, Spell.CastingTime.ACTION, 30, true, new SpellKind.Buff(BLESS, 3, 10, Dice.of(1, 4), null, 0, false));
        SpellcastingSpec casting = new SpellcastingSpec(Ability.WIS, List.of(new SpellcastingSpec.Slot(1, 2)), List.of(), List.of(bless), false);
        Combatant priest = new Combatant(spec(MOVER, Side.PARTY, at(1, 5), 100).spellcasting(casting).build());
        Combatant fighter = creature("fighter", Side.PARTY, at(10, 5), 100, melee(SWORD, 5, 5));

        EventLog log = turn(POLICY, Grid.open(30, 12), priest, fighter, preyOf(Side.ENEMY, at(25, 5)));

        assertThat(movesOf(log, MOVER)).containsExactly(Walks.straight(MOVER, at(1, 5), at(4, 5), 15));
        assertThat(log.of(CombatEvent.BuffApplied.class))
                .containsExactly(new CombatEvent.BuffApplied(MOVER, BLESS, "fighter"), new CombatEvent.BuffApplied(MOVER, BLESS, MOVER));
        assertThat(log.of(CombatEvent.Dash.class)).isEmpty();
    }

    @Test
    void aCastersSpellStillGoesToTheCreatureItWouldRatherHit() {
        // With its dagger the caster could only get at the opponent beside it. Its Bolt reaches the wounded one across
        // the field, and the Bolt is what it uses: whom a weapon could get at does not change whom a spell is cast at.
        Spell bolt = new Spell("bolt", "Bolt", 0, Spell.CastingTime.ACTION, 120, false,
                SpellKind.AttackDamage.of((slot, level) -> flat(30), DamageType.FIRE));
        SpellcastingSpec casting = new SpellcastingSpec(Ability.CHA, List.of(), List.of(bolt), List.of(), false);
        Combatant caster = new Combatant(spec(MOVER, Side.PARTY, at(2, 5), 100).attacks(List.of(melee("Dagger", 5, 4))).spellcasting(casting).build());
        Combatant beside = creature(BESIDE, Side.ENEMY, at(3, 5), 100);
        Combatant wounded = creature("wounded", Side.ENEMY, at(15, 5), 100);
        wounded.takeDamage(70);

        EventLog log = turn(POLICY, FIELD, caster, wounded, beside);

        assertThat(log.of(CombatEvent.SpellCast.class)).extracting(CombatEvent.SpellCast::spell).containsExactly("Bolt");
        assertThat(wounded.hp()).isZero();
        assertThat(beside.hp()).isEqualTo(100);
        assertThat(attackedBy(log, MOVER)).isEmpty();
        assertThat(movesOf(log, MOVER)).isEmpty();
    }

    // ---- where it stands ------------------------------------------------------------------------

    @Test
    void aReachOfTenFeetStopsTenFeetOff() {
        Combatant mover = creature(MOVER, Side.PARTY, at(2, 5), 100, melee("Glaive", 10, 5));
        Combatant prey = preyOf(Side.ENEMY, at(8, 5));

        EventLog log = turn(POLICY, FIELD, mover, prey);

        assertThat(movesOf(log, MOVER)).containsExactly(Walks.straight(MOVER, at(2, 5), at(6, 5), 20));
        assertThat(attackedBy(log, MOVER)).containsExactly(PREY);
    }

    @Test
    void anArcherInRangeDoesNotMoveAndAsksNothingOfThePlanner() {
        Combatant archer = creature(MOVER, Side.PARTY, at(2, 5), 100, shortbow(5));
        List<String> calls = new ArrayList<>();

        EventLog log = turn(recording(POLICY, calls), FIELD, archer, preyOf(Side.ENEMY, at(12, 5)), aGuard());

        assertThat(movesOf(log, MOVER)).isEmpty();
        assertThat(attackedBy(log, MOVER)).containsExactly(PREY);
        assertThat(calls).contains("attack").doesNotContain(PASSAGE, THREATS, "move");
    }

    @Test
    void theGroundIsLaidOutOnceForATurnThatAsksAboutSeveralOpponentsAndWalksOnce() {
        Combatant ninth = creature(MOVER, Side.ENEMY, at(6, 8), 100, melee(SWORD, 5, 5));
        Combatant hero = preyOf(Side.PARTY, at(6, 4));
        List<Combatant> others = new ArrayList<>(surrounded(hero));
        others.addAll(List.of(hero, creature("near", Side.PARTY, at(10, 7), 100), creature("other", Side.PARTY, at(2, 7), 100)));
        List<String> calls = new ArrayList<>();

        EventLog log = turn(recording(POLICY, calls), FIELD, ninth, others.toArray(Combatant[]::new));

        assertThat(attackedBy(log, MOVER)).hasSize(1);
        assertThat(calls.stream().filter(PASSAGE::equals)).hasSize(1);
        assertThat(calls.stream().filter(THREATS::equals)).hasSize(1);
        assertThat(calls.stream().filter("move"::equals)).hasSize(1);
        assertThat(calls.stream().filter("enemies"::equals)).hasSize(1);
    }

    // ---- refusing, and getting on all the same ---------------------------------------------------

    /**
     * A dead end, one cell wide, that runs east from (1, 3) and opens onto a field at x = 6. An ogre with a long reach
     * stands at its end with one of the party's own in front of it, so nobody else can get next to the ogre.
     */
    private static Grid deadEnd() {
        Grid.Builder grid = Grid.builder(16, 7);
        for (int x = 0; x <= 5; x++) {
            grid.wall(at(x, 2)).wall(at(x, 4));
        }
        return grid.wall(at(0, 3)).build();
    }

    private static final TacticsWeights NEVER = new TacticsWeights(2, 1, 0.1, 5, 0);

    /** One round in the dead end, the mover on the ogre's second cell and played by {@code policy}. */
    private static EventLog inTheDeadEnd(Function<Combatant, TurnPolicy> policy, Combatant mover, int ogreReachFt) {
        Combatant ogre = creature("ogre", Side.ENEMY, at(1, 3), 100, melee("Club", ogreReachFt, 8));
        Combatant friend = creature("friend", Side.PARTY, at(2, 3), 100);
        Combatant prey = preyOf(Side.ENEMY, at(14, 3));
        return turn(policy.apply(prey), deadEnd(), mover, ogre, friend, prey);
    }

    /** A turn that does nothing but close in on its target to within 5 ft, by the rule and with these weights. */
    private static Function<Combatant, TurnPolicy> closingIn(TacticsWeights weights) {
        return target -> api -> new MovementTactics(api, weights).closeIn(target, 5);
    }

    private static Combatant inTheOgresReach() {
        return creature(MOVER, Side.PARTY, at(3, 3), 100, melee(SWORD, 5, 5));
    }

    @Test
    void aCreatureThatWillNotLeaveAReachAndCanGetAtNobodyStaysWhereItIs() {
        // The ogre reaches two cells: the mover stands on the last of them, its sword reaches nobody, and the cell
        // next to the ogre is taken.
        EventLog log = inTheDeadEnd(target -> TacticalPolicy.create(NEVER), inTheOgresReach(), 10);

        assertThat(movesOf(log, MOVER)).isEmpty();
        assertThat(log.of(CombatEvent.Opportunity.class)).isEmpty();
        assertThat(attackedBy(log, MOVER)).isEmpty();
        assertThat(log.of(CombatEvent.Dash.class)).as("nor does it Dash, for all that the prey is 50 ft off").isEmpty();
    }

    @Test
    void itAdvancesAsFarAsItCanWithoutLeavingAReachRatherThanStandStill() {
        // The ogre reaches three cells, and the mover stands on the second: one step nearer the prey is still inside.
        EventLog log = inTheDeadEnd(closingIn(NEVER), inTheOgresReach(), 15);

        assertThat(movesOf(log, MOVER)).containsExactly(Walks.straight(MOVER, at(3, 3), at(4, 3), 5));
        assertThat(log.of(CombatEvent.Opportunity.class)).isEmpty();
    }

    @Test
    void aSafeAdvanceIsPreferredToALongerOneThatProvokesEvenWhenItCouldAffordTheStrike() {
        // The same, for a mover that tolerates the ogre's strike: no walk arrives this turn, so it takes the step
        // that provokes nothing rather than the six that provoke.
        EventLog log = inTheDeadEnd(closingIn(TacticsWeights.DEFAULT), inTheOgresReach(), 15);

        assertThat(movesOf(log, MOVER)).containsExactly(Walks.straight(MOVER, at(3, 3), at(4, 3), 5));
        assertThat(log.of(CombatEvent.Opportunity.class)).isEmpty();
    }

    @Test
    void withNoSafeAdvanceItWalksOutOfTheReachTowardsATargetItCannotReachYetWhenItCanAffordTheStrike() {
        Combatant mover = inTheOgresReach();

        EventLog log = inTheDeadEnd(closingIn(TacticsWeights.DEFAULT), mover, 10);

        assertThat(log.of(CombatEvent.Opportunity.class)).hasSize(1);
        assertThat(mover.position()).isEqualTo(at(9, 3));
    }

    @Test
    void withNoSafeAdvanceItStaysWhenItCannotAffordTheStrike() {
        Combatant mover = inTheOgresReach();

        EventLog log = inTheDeadEnd(closingIn(NEVER), mover, 10);

        assertThat(log.of(CombatEvent.Opportunity.class)).isEmpty();
        assertThat(movesOf(log, MOVER)).isEmpty();
    }

    @Test
    void monstersComeThroughTheDoorwayToAHeroThatIsNotOnItsRow() {
        // The corridor map: a wall down the middle with one doorway, on row 4. The hero stands two rows off it.
        Grid corridor = Maps.CORRIDOR_CHOKEPOINT.grid();
        Combatant hero = creature("hero", Side.PARTY, at(6, 2), 10_000);
        List<Combatant> all = new ArrayList<>(List.of(hero));
        for (Cell start : List.of(at(12, 4), at(13, 3), at(13, 5), at(14, 4), at(12, 3), at(12, 5))) {
            all.add(creature("gnoll" + all.size(), Side.ENEMY, start, 100, melee("Spear", 5, 5)));
        }

        EventLog log = rounds(3, corridor, c -> c == hero ? TurnPolicy.IDLE : POLICY, all.toArray(Combatant[]::new));

        List<Combatant> gnolls = all.subList(1, all.size());
        assertThat(gnolls).isNotEmpty().allSatisfy(gnoll -> {
            assertThat(gnoll.position().x()).as("%s is through the wall", gnoll.id()).isLessThan(8);
            assertThat(corridor.distanceFt(gnoll.position(), hero.position())).as("%s is beside the hero", gnoll.id()).isEqualTo(5);
            assertThat(attackedBy(log, gnoll.id())).as("%s has attacked", gnoll.id()).isNotEmpty().containsOnly("hero");
        });
    }
}
