package org.omnomnom.dnd.sim.domain.ai;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import org.junit.jupiter.api.Test;
import org.omnomnom.dnd.sim.domain.combat.AttackKind;
import org.omnomnom.dnd.sim.domain.combat.AttackProfile;
import org.omnomnom.dnd.sim.domain.combat.AttackRoutine;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.CombatantSpec;
import org.omnomnom.dnd.sim.domain.combat.Encounter;
import org.omnomnom.dnd.sim.domain.combat.LegendaryOption;
import org.omnomnom.dnd.sim.domain.combat.TurnApi;
import org.omnomnom.dnd.sim.domain.combat.TurnPolicy;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.event.EventLog;
import org.omnomnom.dnd.sim.domain.combat.spell.BuffSpec;
import org.omnomnom.dnd.sim.domain.combat.spell.Spell;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellKind;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellcastingSpec;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.grid.Grid;
import org.omnomnom.dnd.sim.domain.rng.LabeledRandom;
import org.omnomnom.dnd.sim.testsupport.Walks;

/**
 * Who takes the Dash action and when: a creature that no walk it accepts brings into range of what it means to attack
 * or cast at, that has nothing that works from where its move would end, that gets farther with a Dash than without,
 * and whose Dash would end out of reach of every opponent that can act, so that it does not deliver itself to them.
 * It then attacks nobody. The prey of these tests has no attack, so a Dash up to it is safe; the tests of who can
 * walk up and strike put an armed creature on the field. What the action itself does is in {@code DashTest}.
 */
class DashPolicyTest {

    /** Everybody's Armor Class. By what the policy counts {@link SureBlow#even} hits it half the time. */
    private static final int AC = 15;
    private static final long SEED = 11;
    private static final Grid FIELD = Grid.open(30, 12);
    private static final String MOVER = "mover";
    private static final String PREY = "prey";
    private static final String SWORD = "Sword";
    private static final String SCIMITAR = "Scimitar";
    private static final String SHORTBOW = "Shortbow";
    private static final String GUARD = "guard";
    private static final String HASTE = "haste";
    private static final String PASSAGE = "passage";
    private static final String THREATS = "threats";
    private static final CombatEvent.Dash DASH = new CombatEvent.Dash(MOVER);

    private static final TurnPolicy POLICY = TacticalPolicy.DEFAULT;

    private static Dice flat(int damage) {
        return Dice.of(0, 1, damage);
    }

    private static AttackProfile melee(String name, int reachFt, int damage) {
        return SureBlow.even(AC, name, AttackKind.MELEE, damage, DamageType.SLASHING).reachFt(reachFt).build();
    }

    private static AttackProfile bow(int rangeFt, int longFt) {
        return SureBlow.even(AC, SHORTBOW, AttackKind.RANGED, 4, DamageType.PIERCING).rangeFt(rangeFt).rangeLongFt(longFt).build();
    }

    private static CombatantSpec.Builder spec(String id, Side side, Cell at, int hp) {
        return CombatantSpec.builder(id, id, side, 5, AbilityScores.allTens(), AC, hp).position(at);
    }

    private static Combatant creature(String id, Side side, Cell at, int hp, AttackProfile... attacks) {
        return new Combatant(spec(id, side, at, hp).attacks(List.of(attacks)).build());
    }

    private static Combatant swordsman(Cell at) {
        return creature(MOVER, Side.PARTY, at, 100, melee(SWORD, 5, 5));
    }

    /** A sturdy creature that does nothing, for the mover to go for. */
    private static Combatant preyAt(Cell at) {
        return creature(PREY, Side.ENEMY, at, 1000);
    }

    private static Cell at(int x, int y) {
        return new Cell(x, y);
    }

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

    private static List<CombatEvent.Attack> attacksOf(EventLog log, String attacker) {
        return log.of(CombatEvent.Attack.class).stream().filter(a -> a.attacker().equals(attacker)).toList();
    }

    private static List<CombatEvent.Move> movesOf(EventLog log, String id) {
        return log.of(CombatEvent.Move.class).stream().filter(m -> m.id().equals(id)).toList();
    }

    // ---- who Dashes -----------------------------------------------------------------------------

    @Test
    void aMeleeCreatureSixtyFeetAwayDashesAndEndsNextToItsTargetWithItsActionSpent() {
        Combatant mover = swordsman(at(1, 5));
        Combatant prey = preyAt(at(13, 5));

        EventLog log = turn(POLICY, FIELD, mover, prey);

        // the Dash comes first, and the whole 55 ft is one walk
        assertThat(log.events().stream().filter(e -> e instanceof CombatEvent.Dash || e instanceof CombatEvent.Move))
                .containsExactly(DASH, Walks.straight(MOVER, at(1, 5), at(12, 5), 55));
        assertThat(attacksOf(log, MOVER)).isEmpty();
        assertThat(prey.hp()).isEqualTo(1000);
    }

    @Test
    void oneThirtyFeetAwayWalksAndAttacksWithoutADash() {
        Combatant mover = swordsman(at(1, 5));

        EventLog log = turn(POLICY, FIELD, mover, preyAt(at(7, 5)));

        assertThat(log.of(CombatEvent.Dash.class)).isEmpty();
        assertThat(movesOf(log, MOVER)).containsExactly(Walks.straight(MOVER, at(1, 5), at(6, 5), 25));
        assertThat(attacksOf(log, MOVER)).hasSize(1);
    }

    @Test
    void theDashStartsWhereTheMovementLeftNoLongerArrives() {
        // 35 ft to the cell beside the prey is one step more than a move: at 30 ft it walks and attacks
        Combatant justInReach = swordsman(at(1, 5));
        Combatant justBeyond = swordsman(at(1, 5));

        EventLog walked = turn(POLICY, FIELD, justInReach, preyAt(at(8, 5)));
        EventLog dashed = turn(POLICY, FIELD, justBeyond, preyAt(at(9, 5)));

        assertThat(walked.of(CombatEvent.Dash.class)).isEmpty();
        assertThat(attacksOf(walked, MOVER)).hasSize(1);
        assertThat(dashed.of(CombatEvent.Dash.class)).containsExactly(DASH);
        assertThat(movesOf(dashed, MOVER)).containsExactly(Walks.straight(MOVER, at(1, 5), at(8, 5), 35));
        assertThat(attacksOf(dashed, MOVER)).isEmpty();
    }

    @Test
    void aTargetTooFarEvenForADashIsDashedTowardsAsFarAsItGoes() {
        Combatant mover = swordsman(at(1, 5));

        EventLog log = turn(POLICY, FIELD, mover, preyAt(at(28, 5)));

        assertThat(log.of(CombatEvent.Dash.class)).containsExactly(DASH);
        assertThat(movesOf(log, MOVER)).containsExactly(Walks.straight(MOVER, at(1, 5), at(13, 5), 60));
    }

    @Test
    void aDashAddsTheSpeedTheCreatureHasNowSoExhaustionShortensIt() {
        // Speed 20 with two levels of Exhaustion: 40 ft with a Dash, which is what the cell beside the prey takes
        Combatant mover = swordsman(at(1, 5));
        mover.gainExhaustion(2);
        Combatant tooFar = swordsman(at(1, 5));
        tooFar.gainExhaustion(2);

        EventLog arrives = turn(POLICY, FIELD, mover, preyAt(at(10, 5)));
        EventLog falls5FtShort = turn(POLICY, FIELD, tooFar, preyAt(at(11, 5)));

        assertThat(movesOf(arrives, MOVER)).containsExactly(Walks.straight(MOVER, at(1, 5), at(9, 5), 40));
        assertThat(movesOf(falls5FtShort, MOVER)).containsExactly(Walks.straight(MOVER, at(1, 5), at(9, 5), 40));
        assertThat(arrives.of(CombatEvent.Dash.class)).containsExactly(DASH);
    }

    @Test
    void aCreatureWithARangedProfileInItsRoutineShootsAndDoesNotDash() {
        AttackProfile scimitar = melee(SCIMITAR, 5, 6);
        AttackProfile shortbow = bow(80, 320);
        AttackRoutine either = new AttackRoutine(List.of(new AttackRoutine.Slot(List.of(scimitar, shortbow))));
        Combatant goblin = new Combatant(spec(MOVER, Side.ENEMY, at(1, 5), 100).attacks(List.of(scimitar, shortbow)).routines(List.of(either)).build());
        Combatant hero = creature("hero", Side.PARTY, at(21, 5), 1000);

        EventLog log = turn(POLICY, FIELD, goblin, hero);

        // it closes in for the scimitar as far as a move goes, and shoots from there
        assertThat(log.of(CombatEvent.Dash.class)).isEmpty();
        assertThat(movesOf(log, MOVER)).containsExactly(Walks.straight(MOVER, at(1, 5), at(7, 5), 30));
        assertThat(attacksOf(log, MOVER)).extracting(CombatEvent.Attack::weapon).containsExactly(SHORTBOW);
    }

    @Test
    void aRoutineWhoseRangedProfileDoesNotCarryFromWhereItsMoveEndsDashes() {
        // a sling that carries 30 ft: after a move the hero is still 70 ft off
        AttackProfile scimitar = melee(SCIMITAR, 5, 6);
        AttackProfile sling = bow(30, 30);
        AttackRoutine either = new AttackRoutine(List.of(new AttackRoutine.Slot(List.of(scimitar, sling))));
        Combatant goblin = new Combatant(spec(MOVER, Side.ENEMY, at(1, 5), 100).attacks(List.of(scimitar, sling)).routines(List.of(either)).build());
        Combatant hero = creature("hero", Side.PARTY, at(21, 5), 1000);

        EventLog log = turn(POLICY, FIELD, goblin, hero);

        assertThat(log.of(CombatEvent.Dash.class)).containsExactly(DASH);
        assertThat(movesOf(log, MOVER)).containsExactly(Walks.straight(MOVER, at(1, 5), at(13, 5), 60));
        assertThat(attacksOf(log, MOVER)).isEmpty();
    }

    @Test
    void aRoutineThatReachesFromWhereItsMoveEndsButNotFromWhereItStandsWalksAndShoots() {
        // the same sling, and a hero 60 ft off: a move brings it to 30 ft, where the sling carries
        AttackProfile scimitar = melee(SCIMITAR, 5, 6);
        AttackProfile sling = bow(30, 30);
        AttackRoutine either = new AttackRoutine(List.of(new AttackRoutine.Slot(List.of(scimitar, sling))));
        Combatant goblin = new Combatant(spec(MOVER, Side.ENEMY, at(1, 5), 100).attacks(List.of(scimitar, sling)).routines(List.of(either)).build());
        Combatant hero = creature("hero", Side.PARTY, at(13, 5), 1000);

        EventLog log = turn(POLICY, FIELD, goblin, hero);

        assertThat(log.of(CombatEvent.Dash.class)).isEmpty();
        assertThat(movesOf(log, MOVER)).containsExactly(Walks.straight(MOVER, at(1, 5), at(7, 5), 30));
        assertThat(attacksOf(log, MOVER)).extracting(CombatEvent.Attack::weapon).containsExactly(SHORTBOW);
    }

    @Test
    void anArcherWhoseBowCarriesAfterAMoveWalksAndShoots() {
        Combatant archer = creature(MOVER, Side.PARTY, at(1, 5), 100, bow(80, 320));

        EventLog log = turn(POLICY, FIELD, archer, preyAt(at(20, 5)));

        assertThat(log.of(CombatEvent.Dash.class)).isEmpty();
        assertThat(movesOf(log, MOVER)).containsExactly(Walks.straight(MOVER, at(1, 5), at(4, 5), 15));
        assertThat(attacksOf(log, MOVER)).hasSize(1);
    }

    @Test
    void aCasterDashesTowardsATargetItsSpellCannotReachThisTurnAndCastsWhenItCan() {
        // a Bolt that carries 30 ft, which the caster would rather use than its dagger
        Spell bolt = new Spell("bolt", "Bolt", 0, Spell.CastingTime.ACTION, 30, false,
                SpellKind.AttackDamage.of((slot, level) -> flat(30), DamageType.FIRE));
        SpellcastingSpec casting = new SpellcastingSpec(Ability.CHA, List.of(), List.of(bolt), List.of(), false);
        Combatant near = new Combatant(spec(MOVER, Side.PARTY, at(1, 5), 100).attacks(List.of(melee("Dagger", 5, 4))).spellcasting(casting).build());
        Combatant far = new Combatant(spec(MOVER, Side.PARTY, at(1, 5), 100).attacks(List.of(melee("Dagger", 5, 4))).spellcasting(casting).build());

        EventLog cast = turn(POLICY, FIELD, near, preyAt(at(13, 5)));
        EventLog dashed = turn(POLICY, FIELD, far, preyAt(at(14, 5)));

        assertThat(cast.of(CombatEvent.Dash.class)).isEmpty();
        assertThat(cast.of(CombatEvent.SpellCast.class)).hasSize(1);
        assertThat(dashed.of(CombatEvent.Dash.class)).containsExactly(DASH);
        assertThat(dashed.of(CombatEvent.SpellCast.class)).isEmpty();
        assertThat(movesOf(dashed, MOVER)).containsExactly(Walks.straight(MOVER, at(1, 5), at(8, 5), 35));
    }

    // ---- who does not ---------------------------------------------------------------------------

    @Test
    void aHealerWhoseActionWentToAHealDoesNotDash() {
        Spell cure = new Spell("cure", "Cure", 1, Spell.CastingTime.ACTION, 60, false, new SpellKind.Heal(Spell.upcastDice(1, 2, 8), true));
        SpellcastingSpec casting = new SpellcastingSpec(Ability.WIS, List.of(new SpellcastingSpec.Slot(1, 2)), List.of(), List.of(cure), false);
        Combatant healer = new Combatant(spec(MOVER, Side.PARTY, at(1, 5), 100).attacks(List.of(melee("Mace", 5, 5))).spellcasting(casting).build());
        Combatant hurt = creature("hurt", Side.PARTY, at(2, 6), 100);
        hurt.takeDamage(90);

        EventLog log = turn(POLICY, FIELD, healer, hurt, preyAt(at(13, 5)));

        assertThat(log.of(CombatEvent.SpellCast.class)).extracting(CombatEvent.SpellCast::spell).containsExactly("Cure");
        assertThat(log.of(CombatEvent.Dash.class)).isEmpty();
        assertThat(movesOf(log, MOVER)).isEmpty();
    }

    @Test
    void aCreatureWithNothingToAttackWithHasNothingInMindAndDoesNotDash() {
        Combatant unarmed = creature(MOVER, Side.PARTY, at(1, 5), 100);

        EventLog log = turn(POLICY, FIELD, unarmed, preyAt(at(13, 5)));

        assertThat(log.of(CombatEvent.Dash.class)).isEmpty();
        assertThat(movesOf(log, MOVER)).isEmpty();
    }

    @Test
    void aCreatureHeldInPlaceDoesNotDashAndAsksNothingOfThePlanner() {
        Combatant held = swordsman(at(1, 5));
        held.addCondition(Condition.GRAPPLED);
        List<String> calls = new ArrayList<>();

        EventLog log = turn(recording(calls), FIELD, held, preyAt(at(13, 5)));

        assertThat(log.of(CombatEvent.Dash.class)).isEmpty();
        assertThat(movesOf(log, MOVER)).isEmpty();
        assertThat(calls).contains("enemies").doesNotContain("dash", PASSAGE, THREATS, "move");
    }

    /**
     * A wall three cells east of the mover, shut but for its south end, and behind it a wall along the row above the
     * gap: the way round is 50 ft to a creature that stands 20 ft off.
     */
    private static Grid roundTheWall() {
        Grid.Builder grid = Grid.builder(30, 7);
        for (int y = 0; y <= 5; y++) {
            grid.wall(at(3, y));
        }
        for (int x = 4; x <= 7; x++) {
            grid.wall(at(x, 5));
        }
        return grid.build();
    }

    /** The policy, with the name of every call it makes on the turn written down. */
    private static TurnPolicy recording(List<String> calls) {
        return api -> POLICY.act((TurnApi) Proxy.newProxyInstance(TurnApi.class.getClassLoader(), new Class<?>[] {TurnApi.class},
                (proxy, method, args) -> {
                    calls.add(method.getName());
                    return method.invoke(api, args);
                }));
    }

    @Test
    void aCreatureKeptFromANearTargetByAWallDashesRoundIt() {
        // The prey is within the mover's movement as the crow flies, so the plain move is asked first. No walk of 30
        // ft arrives; the way round the wall is 50 ft, which a Dash covers. The ground is laid out a second time for
        // that, from the passage and the threats the turn gave the first time.
        Combatant mover = swordsman(at(1, 3));
        Combatant prey = preyAt(at(5, 3));
        Grid walled = roundTheWall();
        List<String> calls = new ArrayList<>();

        EventLog log = turn(recording(calls), walled, mover, prey);

        assertThat(log.of(CombatEvent.Dash.class)).containsExactly(DASH);
        assertThat(movesOf(log, MOVER)).extracting(CombatEvent.Move::costFt).containsExactly(50);
        assertThat(walled.distanceFt(mover.position(), prey.position())).isEqualTo(5);
        assertThat(attacksOf(log, MOVER)).isEmpty();
        assertThat(calls.stream().filter(PASSAGE::equals)).hasSize(1);
        assertThat(calls.stream().filter(THREATS::equals)).hasSize(1);
    }

    @Test
    void aTargetAMoveAwayAsTheCrowFliesOverDifficultGroundIsDashedTo() {
        // Seven cells to the prey, six of them difficult ground: 30 ft are three cells, and the six to the cell
        // beside the prey take the 60 ft of a Dash.
        Grid.Builder rough = Grid.builder(30, 12);
        for (int x = 2; x <= 7; x++) {
            for (int y = 0; y < 12; y++) {
                rough.difficult(at(x, y));
            }
        }
        Combatant mover = swordsman(at(1, 5));

        EventLog log = turn(POLICY, rough.build(), mover, preyAt(at(8, 5)));

        assertThat(log.of(CombatEvent.Dash.class)).containsExactly(DASH);
        assertThat(movesOf(log, MOVER)).containsExactly(Walks.straight(MOVER, at(1, 5), at(7, 5), 60));
    }

    @Test
    void aTargetWhoseOnlyFreeCellIsALongWayRoundACrowdIsDashedTo() {
        // A corridor one cell wide with the prey in it and two of the mover's own side between: the cell beyond the
        // prey is the only one free, and the way to it is out of the west end and round, 55 ft.
        Grid.Builder grid = Grid.builder(30, 7);
        for (int x = 1; x <= 7; x++) {
            grid.wall(at(x, 2)).wall(at(x, 4));
        }
        Combatant mover = swordsman(at(1, 3));
        Combatant first = creature("first", Side.PARTY, at(3, 3), 100);
        Combatant second = creature("second", Side.PARTY, at(4, 3), 100);

        EventLog log = turn(POLICY, grid.build(), mover, first, second, preyAt(at(5, 3)));

        assertThat(log.of(CombatEvent.Dash.class)).containsExactly(DASH);
        assertThat(movesOf(log, MOVER)).extracting(CombatEvent.Move::costFt).containsExactly(55);
        assertThat(mover.position()).isEqualTo(at(6, 3));
    }

    @Test
    void aMonsterWithARoutineThatCanArriveByAWalkWithAStrikeItCanAffordDoesSoAndDoesNotDash() {
        AttackProfile bite = melee("Bite", 5, 6);
        Combatant wolf = new Combatant(spec(MOVER, Side.ENEMY, at(2, 5), 100).attacks(List.of(bite))
                .routines(List.of(new AttackRoutine(List.of(new AttackRoutine.Slot(List.of(bite)))))).build());
        Combatant guard = creature(GUARD, Side.PARTY, at(1, 5), 100, melee("Claw", 5, 8));
        Combatant hero = creature("hero", Side.PARTY, at(8, 5), 1000);
        hero.takeDamage(999);

        EventLog log = turn(POLICY, FIELD, wolf, guard, hero);

        assertThat(log.of(CombatEvent.Dash.class)).isEmpty();
        assertThat(log.of(CombatEvent.Opportunity.class)).hasSize(1);
        assertThat(movesOf(log, MOVER)).extracting(CombatEvent.Move::costFt).containsExactly(25);
        assertThat(attacksOf(log, MOVER)).extracting(CombatEvent.Attack::target).containsExactly("hero");
    }

    @Test
    void aMonsterWithARoutineWalksOutOfReachesItCanAffordThoughADashCouldGoRoundThem() {
        // Two guards, held where they stand, with their reaches across the way to the prey: the 25 ft walk that arrives
        // leaves one of the reaches, 4 expected of 100 Hit Points; round both is 35 ft and would take a Dash. The plain
        // move arrives by a walk the wolf accepts, so no Dash is asked about: it is struck once and bites.
        AttackProfile bite = melee("Bite", 5, 6);
        Combatant wolf = new Combatant(spec(MOVER, Side.ENEMY, at(1, 5), 100).attacks(List.of(bite))
                .routines(List.of(new AttackRoutine(List.of(new AttackRoutine.Slot(List.of(bite)))))).build());
        Combatant north = creature("north", Side.PARTY, at(4, 4), 100, melee("Claw", 5, 8));
        Combatant south = creature("south", Side.PARTY, at(4, 6), 100, melee("Claw", 5, 8));
        north.addCondition(Condition.GRAPPLED);
        south.addCondition(Condition.GRAPPLED);
        Combatant hero = creature("hero", Side.PARTY, at(7, 5), 1000);
        hero.takeDamage(999);

        EventLog log = turn(POLICY, FIELD, wolf, north, south, hero);

        assertThat(log.of(CombatEvent.Dash.class)).isEmpty();
        assertThat(log.of(CombatEvent.Opportunity.class)).hasSize(1);
        // the walk is logged in the two stretches the strike cut it into
        assertThat(movesOf(log, MOVER)).extracting(CombatEvent.Move::costFt).containsExactly(20, 5);
        assertThat(attacksOf(log, MOVER)).extracting(CombatEvent.Attack::target).containsExactly("hero");
    }

    /** A caster on its last Hit Points whose spell needs it beside the prey, and two guards whose reaches lie across the way. */
    private static EventLog pastTwoGuards(boolean guardsHeld) {
        Spell touch = new Spell("touch", "Touch", 0, Spell.CastingTime.ACTION, 5, false,
                SpellKind.AttackDamage.of((slot, level) -> flat(30), DamageType.LIGHTNING));
        SpellcastingSpec casting = new SpellcastingSpec(Ability.CHA, List.of(), List.of(touch), List.of(), false);
        Combatant caster = new Combatant(spec(MOVER, Side.PARTY, at(1, 5), 8).spellcasting(casting).build());
        Combatant north = creature("north", Side.ENEMY, at(4, 4), 100, melee("Claw", 5, 8));
        Combatant south = creature("south", Side.ENEMY, at(4, 6), 100, melee("Claw", 5, 8));
        if (guardsHeld) {
            north.addCondition(Condition.GRAPPLED);
            south.addCondition(Condition.GRAPPLED);
        }
        Combatant prey = preyAt(at(8, 5));
        prey.takeDamage(900);
        return turn(POLICY, FIELD, caster, north, south, prey);
    }

    @Test
    void aCreatureThatWillNotTakeTheStrikesOfTheWalkThatArrivesDashesByTheWayRound() {
        // Along the row is 30 ft and out of two reaches, 8 expected where 2 are tolerated. Round both reaches is 35 ft
        // and provokes nothing, which takes a Dash. The guards are held where they stand, so the walk ends out of
        // their reach.
        EventLog log = pastTwoGuards(true);

        assertThat(log.of(CombatEvent.Dash.class)).containsExactly(DASH);
        assertThat(log.of(CombatEvent.Opportunity.class)).isEmpty();
        assertThat(movesOf(log, MOVER)).extracting(CombatEvent.Move::costFt).containsExactly(35);
        assertThat(log.of(CombatEvent.SpellCast.class)).isEmpty();
    }

    @Test
    void itDoesNotDashByTheWayRoundWhenThatEndsWhereTheGuardsCanWalkUpAndStrike() {
        // the same with guards free to move: it goes its 30 ft by the way that provokes nothing, and keeps its action
        EventLog log = pastTwoGuards(false);

        assertThat(log.of(CombatEvent.Dash.class)).isEmpty();
        assertThat(log.of(CombatEvent.Opportunity.class)).isEmpty();
        assertThat(movesOf(log, MOVER)).extracting(CombatEvent.Move::costFt).containsExactly(30);
    }

    // ---- a Dash does not deliver a creature to its opponents -------------------------------------

    @Test
    void aCreatureDoesNotDashUpToATargetThatCanStrikeItAndMakesItsPlainMove() {
        Combatant mover = swordsman(at(1, 5));
        Combatant ogre = creature("ogre", Side.ENEMY, at(13, 5), 1000, melee("Club", 5, 8));

        EventLog log = turn(POLICY, FIELD, mover, ogre);

        assertThat(log.of(CombatEvent.Dash.class)).isEmpty();
        assertThat(movesOf(log, MOVER)).containsExactly(Walks.straight(MOVER, at(1, 5), at(7, 5), 30));
        assertThat(attacksOf(log, MOVER)).isEmpty();
    }

    /**
     * Whether the mover Dashes to the cell beside the prey, (12, 5), with {@code watcher} on the field as well. The
     * prey is nearly down, so it is the one the mover would rather attack, and too far off to be attacked this turn.
     */
    private static boolean dashesWith(Combatant watcher) {
        Combatant mover = swordsman(at(1, 5));
        Combatant prey = preyAt(at(13, 5));
        prey.takeDamage(999);
        EventLog log = turn(POLICY, FIELD, mover, prey, watcher);
        boolean dashed = !log.of(CombatEvent.Dash.class).isEmpty();
        assertThat(mover.position()).as("a Dash ends beside the prey, a plain move 30 ft on").isEqualTo(at(dashed ? 12 : 7, 5));
        return dashed;
    }

    private static Combatant watcher(Cell at, AttackProfile... attacks) {
        return creature("watcher", Side.ENEMY, at, 1000, attacks);
    }

    @Test
    void theDashIsTakenOnlyWhenItEndsFartherFromEveryOpponentThanItsSpeedAndReach() {
        // Speed 30 and a reach of 5 ft: 35 ft from where the Dash ends is near enough to walk up and strike, 40 is not
        assertThat(dashesWith(watcher(at(19, 5), melee("Club", 5, 8)))).isFalse();
        assertThat(dashesWith(watcher(at(20, 5), melee("Club", 5, 8)))).isTrue();
        // a reach of 10 ft carries 5 ft farther
        assertThat(dashesWith(watcher(at(20, 5), melee("Pike", 10, 8)))).isFalse();
        assertThat(dashesWith(watcher(at(21, 5), melee("Pike", 10, 8)))).isTrue();
        // as the crow flies, whichever way it lies: 30 ft south of where the Dash ends, 35 ft off on the diagonal
        assertThat(dashesWith(watcher(at(12, 11), melee("Club", 5, 8)))).isFalse();
        assertThat(dashesWith(watcher(at(19, 11), melee("Club", 5, 8)))).isFalse();
        assertThat(dashesWith(watcher(at(20, 11), melee("Club", 5, 8)))).isTrue();
    }

    @Test
    void theReachThatCountsIsTheLongestOfTheOpponentsMeleeAttacks() {
        // a weak pike and a strong club: at 40 ft its walk ends where the club does not reach, and it strikes with the pike
        assertThat(dashesWith(watcher(at(20, 5), melee("Pike", 10, 2), melee("Club", 5, 8)))).isFalse();
        assertThat(dashesWith(watcher(at(20, 5), melee("Club", 5, 8), melee("Pike", 10, 2)))).isFalse();
        assertThat(dashesWith(watcher(at(21, 5), melee("Pike", 10, 2), melee("Club", 5, 8)))).isTrue();
    }

    @Test
    void anOpponentsSpeedIsWhatItIsNow() {
        // two levels of Exhaustion: Speed 20, so 30 ft is out of its reach and 25 is not
        Combatant tired = watcher(at(18, 5), melee("Club", 5, 8));
        tired.gainExhaustion(2);
        Combatant tiredAndNear = watcher(at(17, 5), melee("Club", 5, 8));
        tiredAndNear.gainExhaustion(2);
        // held where it stands, it strikes only what is in its reach
        Combatant held = watcher(at(14, 5), melee("Club", 5, 8));
        held.addCondition(Condition.GRAPPLED);
        Combatant heldAndBeside = watcher(at(13, 6), melee("Club", 5, 8));
        heldAndBeside.addCondition(Condition.GRAPPLED);

        assertThat(dashesWith(tired)).isTrue();
        assertThat(dashesWith(tiredAndNear)).isFalse();
        assertThat(dashesWith(held)).isTrue();
        assertThat(dashesWith(heldAndBeside)).isFalse();
    }

    @Test
    void anOpponentThatCannotActOrHasNoMeleeAttackDoesNotKeepItFromDashing() {
        Combatant stunned = watcher(at(13, 6), melee("Club", 5, 8));
        stunned.addCondition(Condition.STUNNED);

        assertThat(dashesWith(stunned)).isTrue();
        assertThat(dashesWith(watcher(at(13, 6), bow(80, 320)))).isTrue();
        // nor an archer that carries a sword, which it does not hold
        AttackProfile carried = SureBlow.even(AC, SWORD, AttackKind.MELEE, 8, DamageType.SLASHING).reachFt(5)
                .wielding(Ability.DEX, AttackProfile.Hold.STOWED).build();
        assertThat(dashesWith(watcher(at(13, 6), bow(80, 320), carried))).isTrue();
        assertThat(dashesWith(watcher(at(13, 6)))).isTrue();
    }

    @Test
    void aRoutineThatWouldCarryInAStraightLineButNotFromWhereTheWalkEndsDashes() {
        // A sling that carries 30 ft and a hero 55 ft off: a move in a straight line would bring it to 25 ft. The
        // wall sends the walk south instead, to 35 ft from the hero, so there is nothing to shoot with from there.
        AttackProfile scimitar = melee(SCIMITAR, 5, 6);
        AttackProfile sling = bow(30, 30);
        AttackRoutine either = new AttackRoutine(List.of(new AttackRoutine.Slot(List.of(scimitar, sling))));
        Combatant goblin = new Combatant(spec(MOVER, Side.ENEMY, at(1, 1), 100).attacks(List.of(scimitar, sling)).routines(List.of(either)).build());
        Combatant hero = creature("hero", Side.PARTY, at(12, 1), 1000);

        EventLog log = turn(POLICY, roundTheWall(), goblin, hero);

        assertThat(log.of(CombatEvent.Dash.class)).containsExactly(DASH);
        assertThat(movesOf(log, MOVER)).extracting(CombatEvent.Move::costFt).containsExactly(60);
        assertThat(attacksOf(log, MOVER)).isEmpty();
    }

    @Test
    void aCreatureThatAnOpponentInReachKeepsBusyDoesNotDashForTheOneItWouldRatherAttack() {
        Combatant mover = swordsman(at(1, 5));
        Combatant wounded = creature("wounded", Side.ENEMY, at(13, 5), 100);
        wounded.takeDamage(99);
        Combatant beside = creature("beside", Side.ENEMY, at(2, 5), 100);

        EventLog log = turn(POLICY, FIELD, mover, wounded, beside);

        assertThat(log.of(CombatEvent.Dash.class)).isEmpty();
        assertThat(attacksOf(log, MOVER)).extracting(CombatEvent.Attack::target).containsExactly("beside");
    }

    /** A pocket three cells long, walled in on every side, in the west of an open field. */
    private static Grid pocket() {
        Grid.Builder grid = Grid.builder(30, 7);
        for (int x = 0; x <= 4; x++) {
            grid.wall(at(x, 2)).wall(at(x, 4));
        }
        return grid.wall(at(0, 3)).wall(at(4, 3)).build();
    }

    @Test
    void aCreatureThatCannotGetNearerAtAllDoesNotDash() {
        Combatant mover = swordsman(at(3, 3));

        EventLog log = turn(POLICY, pocket(), mover, preyAt(at(20, 3)));

        assertThat(log.of(CombatEvent.Dash.class)).isEmpty();
        assertThat(movesOf(log, MOVER)).isEmpty();
    }

    /**
     * One round for the mover four cells south of a prey that has every cell round it taken by the mover's own side:
     * the nearest it can get is behind them, 10 ft on, with a Dash or without.
     */
    private static EventLog behindItsOwnSide(Combatant mover) {
        Combatant prey = preyAt(at(6, 4));
        List<Combatant> others = new ArrayList<>(List.of(prey));
        for (int dy = -1; dy <= 1; dy++) {
            for (int dx = -1; dx <= 1; dx++) {
                if (dx != 0 || dy != 0) {
                    others.add(creature("ally" + others.size(), Side.PARTY, at(6 + dx, 4 + dy), 100));
                }
            }
        }
        return turn(POLICY, FIELD, mover, others.toArray(Combatant[]::new));
    }

    @Test
    void aCreatureThatGetsNoFartherWithADashThanWithoutDoesNotDash() {
        Combatant mover = swordsman(at(6, 8));

        EventLog log = behindItsOwnSide(mover);

        assertThat(log.of(CombatEvent.Dash.class)).isEmpty();
        assertThat(movesOf(log, MOVER)).containsExactly(Walks.straight(MOVER, at(6, 8), at(6, 6), 10));
    }

    @Test
    void aWalkThatFitsTheMovementLeftExactlyTakesNoDash() {
        // four levels of Exhaustion: Speed 10, and the 10 ft to the cell behind its own side are all its movement
        Combatant mover = swordsman(at(6, 8));
        mover.gainExhaustion(4);

        EventLog log = behindItsOwnSide(mover);

        assertThat(log.of(CombatEvent.Dash.class)).isEmpty();
        assertThat(movesOf(log, MOVER)).containsExactly(Walks.straight(MOVER, at(6, 8), at(6, 6), 10));
    }

    // ---- the walk of a Dash ---------------------------------------------------------------------

    @Test
    void aDashWalkKeepsOutOfReachesLikeAnyOther() {
        // The straight row to the prey passes under a guard and out of its reach; a row lower nothing is left. The
        // mover could not afford the strike (4 expected, 2 tolerated), and has the movement to go round. The guard is
        // too far off to be attacked this turn itself, and is held where it stands, so that it cannot walk up to
        // where the Dash ends.
        Combatant mover = creature(MOVER, Side.PARTY, at(1, 5), 8, melee(SWORD, 5, 5));
        Combatant guard = creature(GUARD, Side.ENEMY, at(9, 4), 100, melee("Claw", 5, 8));
        guard.addCondition(Condition.GRAPPLED);
        Combatant prey = preyAt(at(14, 5));
        prey.takeDamage(999);

        EventLog log = turn(POLICY, FIELD, mover, guard, prey);

        assertThat(log.of(CombatEvent.Dash.class)).containsExactly(DASH);
        assertThat(log.of(CombatEvent.Opportunity.class)).isEmpty();
        assertThat(movesOf(log, MOVER)).hasSize(1);
        assertThat(movesOf(log, MOVER).get(0).path()).endsWith(at(13, 6)).doesNotContain(at(8, 5), at(9, 5), at(10, 5));
    }

    /**
     * A corridor one cell wide that runs east from (1, 3) and opens onto a field at x = 14, with an alcove in its
     * north wall at x = 9: whoever walks the corridor passes whoever stands in the alcove.
     */
    private static Grid corridor() {
        Grid.Builder grid = Grid.builder(30, 7);
        for (int x = 0; x <= 13; x++) {
            if (x != 9) {
                grid.wall(at(x, 2));
            }
            grid.wall(at(x, 4));
        }
        return grid.wall(at(0, 3)).build();
    }

    /** The guard in the alcove is held where it stands: it strikes at whoever leaves its reach, and cannot follow. */
    private static EventLog downTheCorridor(int rounds, Combatant mover) {
        Combatant guard = creature(GUARD, Side.ENEMY, at(9, 2), 100_000, melee("Claw", 5, 8));
        guard.addCondition(Condition.GRAPPLED);
        Combatant prey = preyAt(at(14, 3));
        prey.takeDamage(999);
        return rounds(rounds, corridor(), c -> c == mover ? POLICY : TurnPolicy.IDLE, mover, guard, prey);
    }

    @Test
    void aHealthyCreatureDashesThroughAReachItCannotGoRound() {
        Combatant mover = creature(MOVER, Side.PARTY, at(1, 3), 100, melee(SWORD, 5, 5));

        EventLog log = downTheCorridor(1, mover);

        assertThat(log.of(CombatEvent.Dash.class)).containsExactly(DASH);
        assertThat(log.of(CombatEvent.Opportunity.class)).hasSize(1);
        assertThat(mover.position()).isEqualTo(at(13, 3));
    }

    @Test
    void oneThatCannotAffordTheStrikeDoesNotDashToEndInTheGuardsReachAndAttacksTheGuardWhenItGetsThere() {
        // On its last Hit Points the farthest it will go is the last cell the guard reaches, 45 ft down the corridor.
        // A Dash would take it there with no attack made and the guard beside it, so it walks its 30 ft, and on the
        // next turn steps up to the guard and attacks it.
        Combatant mover = creature(MOVER, Side.PARTY, at(1, 3), 8, melee(SWORD, 5, 5));

        EventLog log = downTheCorridor(2, mover);

        assertThat(log.of(CombatEvent.Dash.class)).isEmpty();
        assertThat(log.of(CombatEvent.Opportunity.class)).isEmpty();
        assertThat(movesOf(log, MOVER)).extracting(CombatEvent.Move::costFt).containsExactly(30, 5);
        assertThat(attacksOf(log, MOVER)).extracting(CombatEvent.Attack::target).containsExactly(GUARD);
    }

    // ---- after a Dash ---------------------------------------------------------------------------

    @Test
    void afterADashItMakesNoAttackEvenWithAHasteAction() {
        Combatant mover = swordsman(at(1, 5));
        mover.applyBuff(new BuffSpec(HASTE, "bard", 10, null, null, 2, true, null, false));
        Combatant prey = preyAt(at(13, 5));

        EventLog log = turn(POLICY, FIELD, mover, prey);

        assertThat(mover.hasExtraAttackAction()).isTrue();
        assertThat(log.of(CombatEvent.Dash.class)).containsExactly(DASH);
        assertThat(FIELD.distanceFt(mover.position(), prey.position())).isEqualTo(5);
        assertThat(attacksOf(log, MOVER)).isEmpty();
    }

    @Test
    void afterADashAMonsterWithARoutineMakesNoAttackWithAHasteActionEither() {
        AttackProfile bite = melee("Bite", 5, 6);
        Combatant wolf = new Combatant(spec(MOVER, Side.ENEMY, at(1, 5), 100).attacks(List.of(bite))
                .routines(List.of(new AttackRoutine(List.of(new AttackRoutine.Slot(List.of(bite)))))).build());
        wolf.applyBuff(new BuffSpec(HASTE, "bard", 10, null, null, 2, true, null, false));
        Combatant hero = creature("hero", Side.PARTY, at(13, 5), 1000);

        EventLog log = turn(POLICY, FIELD, wolf, hero);

        assertThat(log.of(CombatEvent.Dash.class)).containsExactly(DASH);
        assertThat(FIELD.distanceFt(wolf.position(), hero.position())).isEqualTo(5);
        assertThat(attacksOf(log, MOVER)).isEmpty();
    }

    @Test
    void aHastedCreatureInReachStillUsesItsHasteAction() {
        Combatant mover = swordsman(at(1, 5));
        mover.applyBuff(new BuffSpec(HASTE, "bard", 10, null, null, 2, true, null, false));

        EventLog log = turn(POLICY, FIELD, mover, preyAt(at(7, 5)));

        assertThat(log.of(CombatEvent.Dash.class)).isEmpty();
        assertThat(attacksOf(log, MOVER)).hasSize(2);
    }

    @Test
    void itDashesAgainOnTheNextTurnWhenItIsStillTooFarAndAttacksOnceItIsThere() {
        Combatant mover = swordsman(at(1, 5));
        Combatant prey = preyAt(at(28, 5));

        EventLog log = rounds(3, FIELD, c -> c == mover ? POLICY : TurnPolicy.IDLE, mover, prey);

        // 130 ft to the cell beside the prey: 60, 60, then 10 and an attack
        assertThat(log.of(CombatEvent.Dash.class)).containsExactly(DASH, DASH);
        assertThat(movesOf(log, MOVER)).extracting(CombatEvent.Move::costFt).containsExactly(60, 60, 10);
        assertThat(attacksOf(log, MOVER)).hasSize(1);
    }

    private static Combatant pouncer(Cell at) {
        AttackProfile claw = melee("Claw", 5, 5);
        return new Combatant(spec("boss", Side.ENEMY, at, 300).attacks(List.of(claw)).legendaryActions(3)
                .legendaryOptions(List.of(new LegendaryOption("Pounce", List.of(claw), 20, true))).build());
    }

    @Test
    void aLegendaryMoveNeverDashes() {
        // A boss that may move 20 ft and claw as a legendary action. With the hero 25 ft off it does, between turns;
        // with the hero 100 ft off it has no legendary action worth taking, and no Dash makes one.
        Combatant near = pouncer(at(6, 5));
        Combatant far = pouncer(at(21, 5));

        EventLog pounced = rounds(1, FIELD, c -> TurnPolicy.IDLE, creature("hero", Side.PARTY, at(1, 5), 1000), near);
        EventLog stayed = rounds(1, FIELD, c -> TurnPolicy.IDLE, creature("hero", Side.PARTY, at(1, 5), 1000), far);

        assertThat(pounced.of(CombatEvent.Legendary.class)).isNotEmpty();
        assertThat(movesOf(pounced, "boss")).containsExactly(Walks.straight("boss", at(6, 5), at(2, 5), 20));
        assertThat(pounced.of(CombatEvent.Dash.class)).isEmpty();
        assertThat(stayed.events()).isNotEmpty().noneMatch(e -> e instanceof CombatEvent.Dash || e instanceof CombatEvent.Move);
    }

    @Test
    void aBossDashesOnItsOwnTurnLikeAnybodyAndOnlyThen() {
        Combatant boss = pouncer(at(21, 5));

        EventLog log = rounds(1, FIELD, c -> c == boss ? POLICY : TurnPolicy.IDLE, creature("hero", Side.PARTY, at(1, 5), 1000), boss);

        assertThat(log.of(CombatEvent.Dash.class)).containsExactly(new CombatEvent.Dash("boss"));
        assertThat(movesOf(log, "boss")).extracting(CombatEvent.Move::costFt).contains(60).allMatch(ft -> ft == 60 || ft == 20);
    }
}
