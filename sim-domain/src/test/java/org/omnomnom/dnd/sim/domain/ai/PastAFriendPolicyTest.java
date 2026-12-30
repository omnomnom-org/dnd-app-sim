package org.omnomnom.dnd.sim.domain.ai;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.omnomnom.dnd.sim.domain.combat.AttackKind;
import org.omnomnom.dnd.sim.domain.combat.AttackProfile;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.CombatantSpec;
import org.omnomnom.dnd.sim.domain.combat.Encounter;
import org.omnomnom.dnd.sim.domain.combat.LegendaryOption;
import org.omnomnom.dnd.sim.domain.combat.SaveAction;
import org.omnomnom.dnd.sim.domain.combat.SaveAction.Cost;
import org.omnomnom.dnd.sim.domain.combat.SaveAction.Usage;
import org.omnomnom.dnd.sim.domain.combat.TurnPolicy;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.event.EventLog;
import org.omnomnom.dnd.sim.domain.combat.spell.Spell;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellKind;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellcastingSpec;
import org.omnomnom.dnd.sim.domain.content.spell.SpellCatalog;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Area;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.grid.Grid;
import org.omnomnom.dnd.sim.domain.rng.LabeledRandom;
import org.omnomnom.dnd.sim.testsupport.HalfSaves;

/**
 * Whoever uses an area aims it where it does the most for both sides, past a friend in the way, and a monster walks there first: round
 * the friend, or to where it catches more, and no farther than it takes. A creature that saves does so against 15, at even odds
 * with the die that this seed throws; what it takes is 28 or 14, so whoever has less than all its Hit Points was in the area.
 */
class PastAFriendPolicyTest {

    private static final int AC = 13;
    private static final int STURDY = 1000;
    private static final Grid FIELD = Grid.open(40, 16);
    private static final String BREATH = "Breath";
    private static final String CLAW = "Claw";

    private static CombatantSpec.Builder spec(String id, Side side, int x, int y, AttackProfile... attacks) {
        return CombatantSpec.builder(id, id, side, 5, AbilityScores.allTens(), AC, STURDY).position(new Cell(x, y)).attacks(List.of(attacks));
    }

    private static AttackProfile blade(String name, int damage) {
        return SureBlow.usual(AC, name, AttackKind.MELEE, damage, DamageType.SLASHING).reachFt(5).build();
    }

    private static Combatant hero(String id, int x, int y, AttackProfile... attacks) {
        return new Combatant(spec(id, Side.PARTY, x, y, attacks).build());
    }

    private static Combatant monster(String id, int x, int y) {
        return new Combatant(spec(id, Side.ENEMY, x, y).build());
    }

    private static Combatant caster(int x, int y, int slot, Spell spell) {
        AttackProfile dart = SureBlow.usual(AC, "Dart", AttackKind.RANGED, 1, DamageType.PIERCING).rangeFt(150).build();
        return new Combatant(spec("mage", Side.PARTY, x, y, dart).spellcasting(
                new SpellcastingSpec(Ability.INT, List.of(new SpellcastingSpec.Slot(slot, 2)), List.of(), List.of(spell), false)).build());
    }

    private static Spell fireball() {
        return new Spell("fireball", "Fireball", 3, Spell.CastingTime.ACTION, 150, false,
                SpellKind.SaveDamage.of(Ability.DEX, (slot, level) -> Dice.of(0, 1, 28), DamageType.FIRE, SpellKind.OnSuccess.HALF)
                        .over(new Area.Sphere(20, 150)));
    }

    private static SaveAction breath(Cost cost, Area area) {
        return new SaveAction(BREATH, cost, area, Ability.DEX, 15, Dice.of(0, 1, 28), DamageType.FIRE, List.of(), true, false, new Usage.AtWill(),
                List.of(), null, null);
    }

    private static CombatantSpec.Builder dragon(int claw, SaveAction breath) {
        return spec("dragon", Side.ENEMY, 10, 5, blade(CLAW, claw)).saveActions(List.of(breath));
    }

    private static EventLog turnOf(Grid field, Combatant active, Combatant... others) {
        List<Combatant> all = new ArrayList<>(List.of(active));
        all.addAll(List.of(others));
        EventLog log = new EventLog();
        Encounter.builder(field, all, new LabeledRandom(7)).policyFor(c -> c == active ? HalfSaves.told(TacticalPolicy.DEFAULT) : TurnPolicy.IDLE)
                .sink(log).build().runRound();
        return log;
    }

    private static boolean isHurt(Combatant c) {
        return c.hp() < STURDY;
    }

    // ---- the point -------------------------------------------------------------------------------

    /** The fire goes off behind the ogres, so that its edge runs between them and the fighter. */
    @Test
    void aFireballGoesOffBehindTheOgres() {
        Combatant fighter = hero("fighter", 15, 5);
        Combatant one = monster("one", 16, 5);
        Combatant other = monster("other", 16, 6);
        EventLog log = turnOf(FIELD, caster(2, 5, 3, fireball()), fighter, one, other);
        assertThat(log.of(CombatEvent.SpellCast.class)).singleElement().matches(cast -> cast.targets() == 2);
        assertThat(List.of(isHurt(one), isHurt(other), isHurt(fighter))).containsExactly(true, true, false);
        assertThat(log.of(CombatEvent.CaughtFriends.class)).isEmpty();
    }

    /** Two that stand 35 ft apart, with nobody in the way: a point between them takes both. */
    @Test
    void aFireballGoesOffBetweenTwoThatStandApart() {
        Combatant one = monster("one", 16, 8);
        Combatant other = monster("other", 23, 8);
        EventLog log = turnOf(FIELD, caster(2, 8, 3, fireball()), one, other);
        assertThat(log.of(CombatEvent.SpellCast.class)).singleElement().extracting(CombatEvent.SpellCast::targets).isEqualTo(2);
        assertThat(List.of(isHurt(one), isHurt(other))).containsExactly(true, true);
    }

    /** Between the group and the straggler there is a point that catches all. It is found with a friend beside the group or without. */
    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void thePointThatCatchesAllIsFoundWithOrWithoutAFriendInTheWay(boolean inTheWay) {
        Combatant straggler = monster("straggler", 24, 5);
        Combatant[] group = {monster("g1", 16, 5), monster("g2", 16, 6), monster("g3", 16, 4)};
        Combatant fighter = hero("fighter", inTheWay ? 15 : 2, inTheWay ? 5 : 14);
        turnOf(FIELD, caster(2, 5, 3, fireball()), fighter, group[0], group[1], group[2], straggler);
        assertThat(group).isNotEmpty().allMatch(PastAFriendPolicyTest::isHurt);
        assertThat(isHurt(straggler)).isTrue();
        assertThat(isHurt(fighter)).isFalse();
    }

    /** A dragon's sphere finds that point too, with a kobold beside the group or without. */
    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void aBreathFindsThatPointWithOrWithoutAKoboldInTheWay(boolean inTheWay) {
        Combatant straggler = hero("straggler", 24, 5);
        Combatant[] group = {hero("g1", 16, 5), hero("g2", 16, 6), hero("g3", 16, 4)};
        Combatant kobold = monster("kobold", inTheWay ? 15 : 2, inTheWay ? 5 : 14);
        turnOf(FIELD, new Combatant(dragon(1, breath(Cost.ACTION, new Area.Sphere(20, 150))).speedFt(0).build()), group[0], group[1], group[2],
                straggler, kobold);
        assertThat(group).isNotEmpty().allMatch(PastAFriendPolicyTest::isHurt);
        assertThat(isHurt(straggler)).isTrue();
        assertThat(isHurt(kobold)).isFalse();
    }

    /** Pointed straight at the ogre 15 ft off, the flames would take the fighter at its side; a little to the left they pass him. */
    @Test
    void aConeIsTurnedAsideJustFarEnough() {
        Combatant ogre = monster("ogre", 8, 5);
        Combatant fighter = hero("fighter", 8, 6);
        EventLog log = turnOf(FIELD, caster(5, 5, 1, SpellCatalog.BURNING_HANDS), fighter, ogre);
        assertThat(log.of(CombatEvent.SpellCast.class)).hasSize(1);
        assertThat(isHurt(ogre)).isTrue();
        assertThat(isHurt(fighter)).isFalse();
    }

    /** On its turn or between the turns of others, whatever pays for it. */
    @ParameterizedTest
    @EnumSource(value = Cost.class, names = {"ACTION", "BONUS_ACTION", "LEGENDARY"})
    void aBreathIsTurnedAsideWhateverItCosts(Cost cost) {
        Combatant hero = hero("hero", 13, 5);
        Combatant kobold = monster("kobold", 13, 6);
        SaveAction breath = breath(cost, new Area.Cone(15));
        Combatant dragon = new Combatant((cost == Cost.LEGENDARY
                ? spec("dragon", Side.ENEMY, 10, 5).legendaryActions(1).legendaryOptions(List.of(LegendaryOption.of(breath, false)))
                : dragon(1, breath)).speedFt(0).build());
        EventLog log = turnOf(FIELD, dragon, hero, kobold);
        assertThat(log.of(CombatEvent.AbilityUse.class)).hasSize(1);
        assertThat(isHurt(hero)).isTrue();
        assertThat(isHurt(kobold)).isFalse();
    }

    // ---- the step --------------------------------------------------------------------------------

    /** The kobold stands before the hero, in a line with the dragon: from where that is no cone catches the one without the other. */
    @ParameterizedTest
    @CsvSource({"30, true", "0, false"})
    void aDragonGoesRoundItsKobold(int speedFt, boolean goes) {
        Combatant hero = hero("hero", 14, 5);
        Combatant kobold = monster("kobold", 12, 5);
        EventLog log = turnOf(FIELD, new Combatant(dragon(1, breath(Cost.ACTION, new Area.Cone(30))).speedFt(speedFt).build()), hero, kobold);
        assertThat(isHurt(hero)).isEqualTo(goes);
        assertThat(isHurt(kobold)).isFalse();
        assertThat(log.of(CombatEvent.AbilityUse.class)).hasSize(goes ? 1 : 0);
        if (goes) {
            assertThat(log.of(CombatEvent.Move.class).getFirst().costFt()).as("one step is enough").isEqualTo(5);
        }
    }

    /** It does not walk out of anybody's reach for that. The hero at its back has no eyes for it, or a sword. */
    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void itDoesNotGoWhereThatProvokes(boolean aSwordAtItsBack) {
        AttackProfile[] arms = aSwordAtItsBack ? new AttackProfile[] {blade("Sword", 1)} : new AttackProfile[0];
        Combatant behind = hero("behind", 8, 5, arms);
        Combatant before = hero("before", 14, 5);
        Combatant dragon = new Combatant(dragon(1, breath(Cost.ACTION, new Area.Cone(30))).position(new Cell(9, 5)).build());
        Combatant[] kobolds = {monster("k1", 10, 4), monster("k2", 10, 5), monster("k3", 10, 6), monster("k4", 8, 4), monster("k5", 8, 6),
            monster("k6", 9, 4), monster("k7", 9, 6)};
        Combatant[] all = new Combatant[kobolds.length + 2];
        all[0] = behind;
        all[1] = before;
        System.arraycopy(kobolds, 0, all, 2, kobolds.length);
        EventLog log = turnOf(FIELD, dragon, all);
        assertThat(log.of(CombatEvent.Opportunity.class)).isEmpty();
        assertThat(kobolds).noneMatch(PastAFriendPolicyTest::isHurt);
    }

    /** The breath is worth 21 from where the kobold is not in its way, which it weighs against its claw before it goes. */
    @ParameterizedTest
    @CsvSource({"34, Breath", "36, Claw"})
    void itGoesOnlyForMoreThanItsClawIsWorth(int claw, String deed) {
        Combatant kobold = monster("kobold", 12, 5);
        EventLog log = turnOf(FIELD, new Combatant(dragon(claw, breath(Cost.ACTION, new Area.Cone(15))).build()), hero("beside", 11, 5), kobold);
        List<String> deeds = log.events().stream().filter(e -> e instanceof CombatEvent.Attack || e instanceof CombatEvent.AbilityUse)
                .map(e -> e instanceof CombatEvent.Attack attack ? attack.weapon() : BREATH).toList();
        assertThat(deeds).containsExactly(deed);
        assertThat(isHurt(kobold)).isFalse();
        assertThat(log.of(CombatEvent.Move.class)).as("with its claw worth more, it stays where it is").hasSize(deed.equals(CLAW) ? 0 : 1);
    }

    /**
     * From behind them its breath catches both heroes and no kobold. From here, were no kobold in the way, it would catch one: it goes all
     * the same, since a place is worth what the breath does from it to both sides.
     */
    @Test
    void aPlaceIsWorthWhatTheBreathDoesFromIt() {
        Combatant one = hero("one", 13, 5);
        Combatant two = hero("two", 13, 7);
        Combatant kobold = monster("kobold", 12, 5);
        EventLog log = turnOf(FIELD, new Combatant(dragon(1, breath(Cost.ACTION, new Area.Cone(30))).speedFt(60).build()), one, two, kobold);
        assertThat(deedOrMove(log)).isInstanceOfSatisfying(CombatEvent.Move.class,
                move -> assertThat(move.to()).isEqualTo(new Cell(12, 3)));
        assertThat(log.of(CombatEvent.AbilityUse.class)).singleElement()
                .extracting(CombatEvent.AbilityUse::targets, CombatEvent.AbilityUse::damage).containsExactly(2, 56);
        assertThat(List.of(isHurt(one), isHurt(two), isHurt(kobold))).containsExactly(true, true, false);
    }

    /**
     * What it would do instead is worth nothing where it stands, and where it walks to for its breath it is worth that much: it is
     * asked again there, and the breath is kept if it is now worth no less than the breath.
     */
    @ParameterizedTest
    @CsvSource({"0, 1", "1000, 0"})
    void whatItWouldDoInsteadIsAskedAgainWhereItWalkedTo(double there, int uses) {
        Cell start = new Cell(10, 5);
        Combatant dragon = new Combatant(dragon(1, breath(Cost.ACTION, new Area.Emanation(15))).build());
        Combatant[] heroes = {hero("one", 13, 5), hero("two", 13, 10)};
        TurnPolicy breathe = api -> SaveActionTactics.usedForAction(api, new MovementTactics(api, TacticsWeights.DEFAULT),
                heroes[0], () -> api.self().position().equals(start) ? 0 : there);
        EventLog log = new EventLog();
        Encounter.builder(FIELD, List.of(dragon, heroes[0], heroes[1]), new LabeledRandom(7))
                .policyFor(c -> c == dragon ? breathe : TurnPolicy.IDLE).sink(log).build().runRound();
        assertThat(log.of(CombatEvent.Move.class)).isNotEmpty();
        assertThat(log.of(CombatEvent.AbilityUse.class)).hasSize(uses);
    }

    private static CombatEvent deedOrMove(EventLog log) {
        return log.events().stream().filter(e -> e instanceof CombatEvent.Move || e instanceof CombatEvent.AbilityUse).findFirst().orElseThrow();
    }

    /** From where it stands a burst about the dragon takes one of the two heroes, two cells aside both, though nobody is in its way. */
    @Test
    void aDragonGoesWhereItCatchesASecondHero() {
        Combatant one = hero("one", 13, 5);
        Combatant two = hero("two", 13, 10);
        EventLog log = turnOf(FIELD, new Combatant(dragon(1, breath(Cost.ACTION, new Area.Emanation(15))).build()), one, two);
        assertThat(deedOrMove(log)).isInstanceOfSatisfying(CombatEvent.Move.class, move -> assertThat(move.costFt()).isEqualTo(10));
        assertThat(List.of(isHurt(one), isHurt(two))).containsExactly(true, true);
    }

    /** Two heroes 15 ft apart are more than a cone of 15 ft takes from anywhere: it breathes at one from where it stands. */
    @Test
    void itDoesNotGoWhereNoPlaceCatchesBoth() {
        Combatant one = hero("one", 12, 5);
        Combatant two = hero("two", 12, 8);
        EventLog log = turnOf(FIELD, new Combatant(dragon(1, breath(Cost.ACTION, new Area.Cone(15))).build()), one, two);
        assertThat(deedOrMove(log)).isInstanceOf(CombatEvent.AbilityUse.class);
        assertThat(isHurt(one) && isHurt(two)).isFalse();
    }
}
