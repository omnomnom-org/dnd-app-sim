package org.omnomnom.dnd.sim.domain.combat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.omnomnom.dnd.sim.domain.combat.Skirmish.at;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.omnomnom.dnd.sim.domain.combat.Limits.Compulsion;
import org.omnomnom.dnd.sim.domain.combat.Rider.Until;
import org.omnomnom.dnd.sim.domain.combat.SaveAction.Cost;
import org.omnomnom.dnd.sim.domain.combat.SaveAction.Usage;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent.ConditionChange;
import org.omnomnom.dnd.sim.domain.combat.event.EventLog;
import org.omnomnom.dnd.sim.domain.content.feature.CunningActionFeature;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Area;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.grid.Grid;
import org.omnomnom.dnd.sim.domain.rng.LabeledRandom;

/** The turns of a creature that was told to grovel (Command) or that runs for its life (Fear). */
class CompulsionsTest {

    private static final Grid OPEN = Grid.open(40, 12);
    private static final String DRAGON = "dragon";
    private static final String HERO = "hero";
    private static final String COMMAND = "Command";
    private static final String FEAR = "Fear";
    private static final int SPEED = 30;
    private static final int NEVER = -1000;

    private static final SaveAction GROVEL = new SaveAction(COMMAND, Cost.ACTION, new Area.Single(60, 2), Ability.WIS, 15, null, null, List.of(),
            false, false, new Usage.AtWill(),
            List.of(new Rider(Set.of(), Until.END_OF_TARGET_TURN, null, Limits.NONE.compelling(Compulsion.GROVEL), null, false)), null, SpellMark.at(2));

    private static final Rider TERRIFIED =
            new Rider(Set.of(Condition.FRIGHTENED), Until.MINUTE, null, Limits.NONE.compelling(Compulsion.FLIGHT), null, false);
    private static final SaveAction TERROR = new SaveAction(FEAR, Cost.ACTION, new Area.Cone(30), Ability.WIS, 15, null, null, List.of(),
            false, false, new Usage.AtWill(), List.of(TERRIFIED), null, SpellMark.heldAt(3));

    private static CombatantSpec.Builder heroSpec(String id, Cell at) {
        return Skirmish.spec(id, Side.PARTY, 100, at).saveBonuses(Map.of(Ability.WIS, NEVER));
    }

    private static Combatant hero(String id, Cell at) {
        return new Combatant(heroSpec(id, at).build());
    }

    private static Combatant dragon(Cell at, AttackProfile... attacks) {
        // A Dexterity of 100 puts its initiative above anything a hero can roll.
        return new Combatant(Skirmish.spec(DRAGON, Side.ENEMY, 300, at).abilities(AbilityScores.of(10, 100, 10, 10, 10, 10))
                .attacks(List.of(attacks)).saveActions(List.of(GROVEL, TERROR)).build());
    }

    private static CombatEvent.ControlDenied denied(String id) {
        return new CombatEvent.ControlDenied(id, DRAGON);
    }

    /** Rounds in which the dragon does {@code first} on its first turn and nothing later, and each hero what {@code others} has it do. */
    private static EventLog rounds(int rounds, TurnPolicy first, TurnPolicy others, Combatant... all) {
        EventLog log = new EventLog();
        boolean[] done = {false};
        Encounter e = Encounter.builder(OPEN, List.of(all), new LabeledRandom(Skirmish.SEED)).policyFor(c -> api -> {
            if (!c.id().equals(DRAGON)) {
                others.act(api);
            } else if (!done[0]) {
                done[0] = true;
                first.act(api);
            }
        }).sink(log).build();
        IntStream.range(0, rounds).forEach(i -> e.runRound());
        return log;
    }

    // ---- grovel --------------------------------------------------------------------------------------

    /** Two of three, by the aims it was given; each falls Prone on its next turn and has no other, and the one after that is its own. */
    @Test
    void whoIsToldToGrovelLosesItsNextTurnAndLiesProne() {
        Combatant dragon = dragon(at(2, 5));
        Combatant one = hero("one", at(6, 5));
        Combatant two = hero("two", at(8, 5));
        Combatant three = hero("three", at(7, 5));
        List<String> acted = new ArrayList<>();

        EventLog log = rounds(2, api -> api.useSaveAction(GROVEL, List.of(at(8, 5), at(6, 5), at(7, 5))),
                api -> acted.add(api.self().id() + (api.self().hasCondition(Condition.PRONE) ? " lying" : "")), dragon, one, two, three);

        assertThat(log.of(CombatEvent.SpellCast.class)).containsExactly(new CombatEvent.SpellCast(DRAGON, COMMAND, 2, 2, 0, 0, 0));
        assertThat(log.of(CombatEvent.ControlDenied.class)).containsExactlyInAnyOrder(denied("one"), denied("two"));
        assertThat(log.of(ConditionChange.class)).containsExactlyInAnyOrder(
                ConditionChange.gained("one", Condition.PRONE, DRAGON, COMMAND), ConditionChange.gained("two", Condition.PRONE, DRAGON, COMMAND));
        assertThat(acted).containsExactlyInAnyOrder("three", "three", "one lying", "two lying");
        assertThat(one.effects().compelling(Compulsion.GROVEL)).isEmpty();
    }

    /** "Halt": it stands where it is and does nothing. */
    @Test
    void oneThatCannotBeProneHalts() {
        Combatant steady = new Combatant(heroSpec(HERO, at(6, 5)).conditionImmunities(Set.of(Condition.PRONE)).build());
        List<String> acted = new ArrayList<>();
        EventLog log = rounds(2, api -> api.useSaveAction(GROVEL, at(6, 5)), api -> acted.add(api.self().id()), dragon(at(2, 5)), steady);
        assertThat(log.of(CombatEvent.ControlDenied.class)).containsExactly(denied(HERO));
        assertThat(log.of(ConditionChange.class)).isEmpty();
        assertThat(acted).hasSize(1);
    }

    /** It is no loss of its Reaction: before its turn and after it, it strikes at whoever walks away. */
    @Test
    void itKeepsItsReaction() {
        Combatant dragon = dragon(at(5, 5));
        Combatant hero = new Combatant(heroSpec(HERO, at(6, 5)).attacks(List.of(Skirmish.melee("Sword", 5, 4))).build());
        Skirmish skirmish = Skirmish.on(OPEN, dragon, hero);
        TurnApi turn = skirmish.turnOf(dragon, SPEED);
        turn.useSaveAction(GROVEL, at(6, 5));
        turn.move(Skirmish.route(at(5, 5), at(4, 5), at(3, 5)));
        assertThat(skirmish.of(CombatEvent.Opportunity.class)).hasSize(1);
        assertThat(Conditions.canAct(hero)).as("it is not Incapacitated").isTrue();
    }

    /** A creature that could not act anyway does not grovel, and the turn is denied by both. */
    @Test
    void oneThatCannotActDoesNotGrovel() {
        Combatant hero = hero(HERO, at(6, 5));
        hero.effects().apply(EffectSpec.of("mage", "Hold", Ending.OPEN, Condition.STUNNED), 0);
        EventLog log = rounds(1, api -> api.useSaveAction(GROVEL, at(6, 5)), TurnPolicy.IDLE, dragon(at(2, 5)), hero, hero("late", at(30, 5)));
        assertThat(hero.conditionList()).containsExactly(Condition.STUNNED);
        assertThat(log.of(CombatEvent.ControlDenied.class)).contains(new CombatEvent.ControlDenied(HERO, "mage"));
    }

    /** What comes at the end of a turn comes at the end of this one: here a save it repeats, which ends what frightened it. */
    @Test
    void theTurnEndsLikeAnyOther() {
        Combatant hero = new Combatant(heroSpec(HERO, at(6, 5)).saveBonuses(Map.of(Ability.WIS, NEVER, Ability.CON, 1000)).build());
        hero.effects().apply(EffectSpec.of(DRAGON, "Cough", Ending.OPEN, Condition.POISONED).repeating(new RepeatSave(Ability.CON, 15, true)), 0);
        EventLog log = rounds(2, api -> api.useSaveAction(GROVEL, at(6, 5)), TurnPolicy.IDLE, dragon(at(2, 5)), hero);
        assertThat(log.of(ConditionChange.class)).contains(ConditionChange.lost(HERO, Condition.POISONED, DRAGON, ConditionChange.SAVED));
        assertThat(hero.conditionList()).containsExactly(Condition.PRONE);
    }

    /** What a monster has nothing new to do to is no reason to use its action on it. */
    @Test
    void itIsNothingNewToOneThatIsUnderItAlready() {
        Combatant dragon = dragon(at(2, 5));
        Combatant hero = hero(HERO, at(6, 5));
        Rider bidden = GROVEL.onFail().getFirst();
        assertThat(bidden.isNothingNewTo(hero)).isFalse();
        assertThat(TERRIFIED.isNothingNewTo(hero)).isFalse();
        Skirmish skirmish = Skirmish.on(OPEN, dragon, hero);
        skirmish.turnOf(dragon, SPEED).useSaveAction(GROVEL, hero.position());
        assertThat(bidden.isNothingNewTo(hero)).isTrue();
        hero.effects().apply(EffectSpec.of("imp", "Scare", Ending.OPEN, Condition.FRIGHTENED), 0);
        assertThat(TERRIFIED.isNothingNewTo(hero)).as("frightened, but not out of its wits").isFalse();
        skirmish.turnOf(dragon, SPEED).useSaveAction(TERROR, hero.position());
        assertThat(TERRIFIED.isNothingNewTo(hero)).isTrue();
        Combatant fearless = new Combatant(heroSpec("fearless", at(7, 5)).conditionImmunities(Set.of(Condition.FRIGHTENED)).build());
        assertThat(TERRIFIED.isNothingNewTo(fearless)).isTrue();
    }

    // ---- fear ----------------------------------------------------------------------------------------

    /** The hero, in terror of a dragon, at the start of its turn; the ground is the test's. */
    private static final class Chase {
        private final Combatant dragon;
        private final Combatant hero;
        private final Skirmish skirmish;
        private final TurnApi turn;

        Chase(Grid ground, Combatant dragon, Combatant hero, Combatant... others) {
            this.dragon = dragon;
            this.hero = hero;
            List<Combatant> all = new ArrayList<>(List.of(dragon, hero));
            all.addAll(List.of(others));
            this.skirmish = Skirmish.on(ground, all.toArray(Combatant[]::new));
            skirmish.turnOf(dragon, SPEED).useSaveAction(TERROR, hero.position());
            assertThat(hero.effects().compelling(Compulsion.FLIGHT)).hasSize(1);
            this.turn = skirmish.turnOf(hero, SPEED);
        }

        void run() {
            skirmish.resolvers().compulsions().flees((TurnActions) turn, TurnPolicy.IDLE);
        }

        /** How far a cell is from the dragon, in feet. */
        int away(Cell cell) {
            return OPEN.distanceFt(cell, dragon.position());
        }

        /** Whether it did nothing of the kind, and has its turn to itself. */
        void assertStays(Cell where) {
            run();
            assertThat(hero.position()).isEqualTo(where);
            assertThat(skirmish.of(CombatEvent.Dash.class)).isEmpty();
            assertThat(turn.resources().action()).isTrue();
            assertThat(turn.resources().movementFt()).isEqualTo(SPEED);
        }
    }

    @Test
    void itDashesAsFarAwayAsItCanAndHasOnlyItsBonusActionLeft() {
        Chase chase = new Chase(OPEN, dragon(at(5, 5)), hero(HERO, at(7, 5)));
        chase.run();
        assertThat(chase.hero.position()).isEqualTo(at(19, 5));
        assertThat(chase.turn.resources().action()).isFalse();
        assertThat(chase.turn.resources().movementFt()).isZero();
        assertThat(chase.turn.resources().bonus()).isTrue();
        assertThat(chase.skirmish.of(CombatEvent.Dash.class)).containsExactly(new CombatEvent.Dash(HERO));
        CombatEvent.Move move = chase.skirmish.of(CombatEvent.Move.class).getFirst();
        assertThat(move.path()).as("straight on").isNotEmpty().allMatch(cell -> cell.y() == 5);
    }

    /** A rogue has run into the corner of the hall: with a Dash for its Bonus Action it could only come back, so there is none. */
    @Test
    void itDoesNotDashBackForItsBonusAction() {
        Combatant rogue = new Combatant(heroSpec(HERO, at(2, 0)).features(List.of(() -> new CunningActionFeature(true))).build());
        Chase chase = new Chase(Grid.open(6, 1), dragon(at(0, 0)), rogue);
        chase.run();
        assertThat(chase.turn.dashForBonusAction()).isFalse();
        assertThat(chase.turn.resources().bonus()).isTrue();
        assertThat(chase.turn.resources().movementFt()).isZero();
        assertThat(chase.skirmish.of(CombatEvent.Dash.class)).as("the one it ran with").hasSize(1);
        assertThat(chase.skirmish.turnOf(rogue, SPEED).dashForBonusAction()).as("on another turn").isTrue();
    }

    /** The hall ends after 15 ft of the 60 that it could run: it is out of breath there all the same. */
    @Test
    void whereverTheWayEndsNoMovementIsLeft() {
        Chase chase = new Chase(Grid.open(6, 1), dragon(at(0, 0)), hero(HERO, at(2, 0)));
        chase.run();
        assertThat(chase.hero.position()).isEqualTo(at(5, 0));
        assertThat(chase.turn.resources().movementFt()).isZero();
    }

    @Test
    void oneThatLiesProneStandsUpFirst() {
        Combatant hero = hero(HERO, at(7, 5));
        Chase chase = new Chase(OPEN, dragon(at(5, 5)), hero);
        chase.skirmish.effects().liesProne(hero);
        chase.run();
        assertThat(hero.hasCondition(Condition.PRONE)).isFalse();
        assertThat(hero.position()).as("half its Speed was spent on getting up").isEqualTo(at(16, 5));
    }

    /** With its back to the wall, or held where it is, it acts as any Frightened creature does. */
    @Test
    void withNowhereToGoItsTurnIsItsOwn() {
        new Chase(Grid.open(8, 8), dragon(at(2, 2)), hero(HERO, at(7, 7))).assertStays(at(7, 7));

        Combatant held = hero(HERO, at(7, 5));
        Chase grip = new Chase(OPEN, dragon(at(5, 5)), held);
        held.effects().apply(EffectSpec.of(DRAGON, "Claw", Ending.OPEN, Condition.GRAPPLED), 0);
        grip.assertStays(at(7, 5));

        // Every cell around it is taken by another, whom it may not walk through.
        Combatant ringed = hero(HERO, at(7, 5));
        new Chase(OPEN, dragon(at(3, 5)), ringed, around(at(7, 5))).assertStays(at(7, 5));
    }

    private static Combatant[] around(Cell c) {
        List<Combatant> ring = new ArrayList<>();
        for (int dy = -1; dy <= 1; dy++) {
            for (int dx = -1; dx <= 1; dx++) {
                if (dx != 0 || dy != 0) {
                    ring.add(Skirmish.foe("guard " + dx + " " + dy, at(c.x() + dx, c.y() + dy)));
                }
            }
        }
        return ring.toArray(Combatant[]::new);
    }

    /** The far end of the hall lies behind the dragon: it does not run past it, but to the end on its own side. */
    @Test
    void itDoesNotRunPastWhatItRunsFrom() {
        Grid hall = Grid.open(30, 1);
        Chase chase = new Chase(hall, dragon(at(8, 0)), hero(HERO, at(6, 0)));
        chase.run();
        assertThat(chase.hero.position()).isEqualTo(at(0, 0));
    }

    /**
     * A wall with one door behind it: it runs through the door, though that is a way round. When an enemy stands in the door it
     * runs along the walls to the far side of the dragon, which is no step nearer to it, and one cell farther off.
     */
    @Test
    void itFindsTheDoorAndNotTheOneThatIsBarred() {
        Grid.Builder ground = Grid.builder(24, 9);
        IntStream.range(0, 9).filter(y -> y != 1).forEach(y -> ground.wall(at(10, y)));
        Chase open = new Chase(ground.build(), dragon(at(5, 4)), hero(HERO, at(8, 4)));
        open.run();
        assertThat(open.hero.position().x()).as("three steps to the door and nine beyond it").isEqualTo(19);

        Chase barred = new Chase(ground.build(), dragon(at(5, 4)), hero(HERO, at(8, 4)), Skirmish.foe("guard", at(10, 1)));
        barred.run();
        assertThat(barred.hero.position().x()).isZero();
        assertThat(barred.skirmish.of(CombatEvent.Move.class).getFirst().path()).isNotEmpty().allMatch(cell -> barred.away(cell) >= 15);
    }

    /** Behind it lie six cells of rubble, which cost double: along them it gets nine cells, around them twelve. */
    @Test
    void roughGroundIsWorthAWayRound() {
        Grid.Builder ground = Grid.builder(40, 12).fillRect(9, 5, 6, 1, null, true);
        Chase chase = new Chase(ground.build(), dragon(at(5, 5)), hero(HERO, at(7, 5)));
        chase.run();
        assertThat(chase.hero.position().x()).isEqualTo(19);
        assertThat(chase.skirmish.of(CombatEvent.Move.class).getFirst().path()).isNotEmpty().noneMatch(cell -> cell.y() == 5 && cell.x() >= 9 && cell.x() < 15);
    }

    /** Of two ways to the same distance it takes the one that nobody strikes at; when there is none it is struck, and runs all the same. */
    @Test
    void itTakesTheSaferWay() {
        Combatant hero = hero(HERO, at(7, 5));
        Combatant ogre = Skirmish.foe("ogre", at(12, 5), Skirmish.melee("Club", 5, 9));
        Chase chase = new Chase(OPEN, dragon(at(5, 5)), hero, ogre);
        chase.run();
        assertThat(hero.position().x()).isEqualTo(19);
        assertThat(hero.hp()).as("round the ogre's reach").isEqualTo(100);

        Combatant beset = hero(HERO, at(7, 5));
        Chase struck = new Chase(OPEN, dragon(at(5, 5)), beset, Skirmish.foe("ogre", at(7, 6), Skirmish.melee("Club", 5, 9)));
        struck.run();
        assertThat(beset.hp()).isEqualTo(91);
        assertThat(beset.position().x()).isEqualTo(19);
    }

    /** Of two whom it flees it wants to be far from the nearer; and no step brings it nearer to a third that merely frightens it. */
    @Test
    void itMindsEverybodyItFears() {
        Combatant hero = hero(HERO, at(20, 5));
        Combatant other = new Combatant(Skirmish.spec("other", Side.ENEMY, 300, at(23, 5)).saveActions(List.of(TERROR)).build());
        Combatant imp = Skirmish.foe("imp", at(20, 11));
        Chase chase = new Chase(OPEN, dragon(at(17, 5)), hero, other, imp);
        chase.skirmish.turnOf(other, SPEED).useSaveAction(TERROR, hero.position());
        hero.effects().apply(EffectSpec.of("imp", "Scare", Ending.OPEN, Condition.FRIGHTENED), 0);
        chase.run();
        assertThat(Math.min(chase.away(hero.position()), OPEN.distanceFt(hero.position(), other.position()))).isGreaterThanOrEqualTo(25);
        List<Cell> path = chase.skirmish.of(CombatEvent.Move.class).getFirst().path();
        for (Combatant feared : List.of(chase.dragon, other, imp)) {
            assertThat(path.stream().map(cell -> OPEN.distanceFt(cell, feared.position())).toList()).as(feared.id()).isSorted();
        }
    }

    @Test
    void itIsOverForAllWhenTheDragonStopsConcentrating() {
        Combatant hero = hero(HERO, at(7, 5));
        Combatant friend = hero("friend", at(8, 5));
        Chase chase = new Chase(OPEN, dragon(at(5, 5)), hero, friend);
        assertThat(friend.hasCondition(Condition.FRIGHTENED)).isTrue();
        chase.skirmish.applier().deal(hero, chase.dragon, Damage.of(DamageType.FIRE, 200));
        assertThat(chase.skirmish.of(CombatEvent.ConcentrationBroken.class)).hasSize(1);
        assertThat(List.of(hero.conditionList(), friend.conditionList())).containsOnly(List.of());
        chase.assertStays(at(7, 5));
    }

    /** In a fight: on its first turn it runs, and its policy is asked for the rest; one struck down on the way is not asked. */
    @Test
    void inAFightItRunsBeforeItsPolicyIsAsked() {
        List<String> asked = new ArrayList<>();
        Combatant hero = hero(HERO, at(4, 5));
        EventLog log = rounds(2, api -> api.useSaveAction(TERROR, at(4, 5)),
                api -> asked.add(api.self().position() + " " + api.resources().action()), dragon(at(2, 5)), hero);
        assertThat(asked).contains(at(16, 5) + " false");
        assertThat(log.of(CombatEvent.Dash.class)).isNotEmpty();

        Combatant weak = new Combatant(heroSpec("weak", at(3, 5)).build());
        weak.setHp(5);
        List<String> askedOfTheWeak = new ArrayList<>();
        AttackProfile bite = AttackProfile.builder("Bite", AttackKind.MELEE, 20, Dice.of(0, 1, 9), DamageType.PIERCING).reachFt(5).build();
        rounds(2, api -> api.useSaveAction(TERROR, at(3, 5)), api -> askedOfTheWeak.add(api.self().id()), dragon(at(2, 5), bite), weak, hero("far", at(39, 5)));
        assertThat(weak.isConscious()).isFalse();
        assertThat(askedOfTheWeak).containsOnly("far");
    }
}
