package org.omnomnom.dnd.sim.domain.ai;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.junit.jupiter.params.provider.Arguments.arguments;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.omnomnom.dnd.sim.domain.combat.AttackKind;
import org.omnomnom.dnd.sim.domain.combat.AttackProfile;
import org.omnomnom.dnd.sim.domain.combat.AttackRoutine;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.CombatantSpec;
import org.omnomnom.dnd.sim.domain.combat.EffectSpec;
import org.omnomnom.dnd.sim.domain.combat.Encounter;
import org.omnomnom.dnd.sim.domain.combat.Ending;
import org.omnomnom.dnd.sim.domain.combat.ExtraDamage;
import org.omnomnom.dnd.sim.domain.combat.Limits;
import org.omnomnom.dnd.sim.domain.combat.Rider;
import org.omnomnom.dnd.sim.domain.combat.SaveAction;
import org.omnomnom.dnd.sim.domain.combat.SpellMark;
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
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Area;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.grid.Grid;
import org.omnomnom.dnd.sim.domain.rng.LabeledRandom;
import org.omnomnom.dnd.sim.testsupport.HalfSaves;

/**
 * What a turn of a creature is worth, by which the others choose whom to attack and whose turns to deny: the more of its
 * attacks, six in ten of which hit, and of the damage spell that is expected to do most to one creature. For what it is worth to
 * deny, the breaths and the spells of a monster count too.
 */
class WorthOfATurnTest {

    private static final double CLOSE = 1e-12;
    private static final int AC = 12;
    private static final String MONSTER = "monster";
    private static final String WIZARD = "wizard";
    private static final String FIGHTER = "fighter";

    private static final Combatant ASKER = new Combatant(creature("asker", Side.ENEMY, 1, 1).build());

    /** In the eyes of an opponent that nothing sets apart from another. */
    private static double worthOfATurn(Combatant c) {
        return TacticalPolicy.worthOfATurn(c, ASKER);
    }

    private static CombatantSpec.Builder hero(String id, int x, int y) {
        return creature(id, Side.PARTY, x, y);
    }

    private static CombatantSpec.Builder creature(String id, Side side, int x, int y) {
        return CombatantSpec.builder(id, id, side, 5, AbilityScores.of(10, 10, 10, 16, 10, 16), AC, 100).position(new Cell(x, y));
    }

    private static AttackProfile sword(int damage) {
        return SureBlow.usual(AC, "Sword", AttackKind.MELEE, damage, DamageType.SLASHING).reachFt(5).build();
    }

    /** A level 5 fighter with two attacks for 11 each. */
    private static Combatant fighter(int x, int y) {
        return new Combatant(hero(FIGHTER, x, y).attacks(List.of(sword(11))).extraAttacks(1).build());
    }

    /** A caster with a staff for 4, one slot of each of these levels, and these cantrips and spells. */
    private static Combatant caster(CombatantSpec.Builder spec, int highestSlot, List<Spell> cantrips, Spell... spells) {
        List<SpellcastingSpec.Slot> slots = IntStream.rangeClosed(1, highestSlot).mapToObj(level -> new SpellcastingSpec.Slot(level, 1)).toList();
        return new Combatant(spec.attacks(List.of(sword(4)))
                .spellcasting(new SpellcastingSpec(Ability.INT, slots, cantrips, List.of(spells), false)).build());
    }

    private static Combatant wizard(int highestSlot) {
        return caster(hero(WIZARD, 5, 5), highestSlot, List.of(SpellCatalog.FIRE_BOLT),
                SpellCatalog.BURNING_HANDS, SpellCatalog.SCORCHING_RAY, SpellCatalog.FIREBALL);
    }

    /**
     * The spells of a wizard of level 5 one after the other: a Fireball for 28 from a slot of level 3, and 31.5 from one of 4,
     * three quarters of which get through; three rays for 7 and then Burning Hands for 10.5 when that slot is gone; and the
     * Fire Bolt for 11 when all are.
     */
    @ParameterizedTest
    @CsvSource({"4, 23.625", "3, 21", "2, 12.6", "1, 7.875", "0, 6.6"})
    void aCastersTurnIsWorthItsBestSpellFromTheHighestSlotLeft(int highestSlot, double worth) {
        assertThat(worthOfATurn(wizard(highestSlot))).isCloseTo(worth, within(CLOSE));
    }

    /** A slot that has been spent is seen to be. */
    @Test
    void aSpentSlotIsKnown() {
        Combatant wizard = wizard(3);
        assertThat(wizard.spendSlot(3)).isTrue();

        assertThat(worthOfATurn(wizard)).isCloseTo(12.6, within(CLOSE));
    }

    /** Each beam of an Eldritch Blast is an attack roll and adds the caster's modifier: two of them for 8.5. A flame that a save evades counts half. */
    @Test
    void aCantripIsWorthEveryRayOfItAndHalfWhenASaveEvadesIt() {
        assertThat(worthOfATurn(caster(hero("warlock", 5, 5), 0, List.of(SpellCatalog.ELDRITCH_BLAST)))).isCloseTo(10.2, within(CLOSE));
        assertThat(worthOfATurn(caster(hero("cleric", 5, 5), 0, List.of(SpellCatalog.SACRED_FLAME)))).isCloseTo(4.5, within(CLOSE));
    }

    @Test
    void aFightersTurnIsWorthItsAttacksAndThatOfACreatureWithNothingNothing() {
        assertThat(worthOfATurn(fighter(5, 5))).isCloseTo(13.2, within(CLOSE));
        assertThat(worthOfATurn(new Combatant(hero("bystander", 5, 5).build()))).isZero();
    }

    /** What is no damage spell does not count, whatever slots there are for it: the staff is what this one is feared for. */
    @Test
    void aCasterWithoutADamageSpellIsWorthItsWeapon() {
        Combatant enchanter = caster(hero("enchanter", 5, 5), 3, List.of(), SpellCatalog.HYPNOTIC_PATTERN, SpellCatalog.CURE_WOUNDS,
                SpellCatalog.HASTE, SpellCatalog.HEX);

        assertThat(worthOfATurn(enchanter)).isCloseTo(2.4, within(CLOSE));
    }

    /** In the form of a Beast a druid casts nothing, whatever slots it has: it is worth the Beast's attacks until it leaves the form. */
    @Test
    void aDruidInTheFormOfABeastIsWorthItsAttacks() {
        Combatant druid = caster(hero("druid", 5, 5), 3, List.of(SpellCatalog.FIRE_BOLT), SpellCatalog.FIREBALL);
        AttackProfile rend = SureBlow.usual(AC, "Rend", AttackKind.MELEE, 7, DamageType.SLASHING).reachFt(5).build();
        AttackRoutine.Slot one = new AttackRoutine.Slot(List.of(rend));

        druid.enterForm(creature("lion", Side.PARTY, 5, 5).attacks(List.of(rend)).extraAttacks(1).routines(List.of(new AttackRoutine(List.of(one, one)))).build());
        assertThat(worthOfATurn(druid)).isCloseTo(8.4, within(CLOSE));

        druid.clearForm();
        assertThat(worthOfATurn(druid)).isCloseTo(21, within(CLOSE));
    }

    /** One that knows only spells it has no slot for is worth its weapon too. */
    @Test
    void aSpellWithoutASlotForItIsWorthNothing() {
        assertThat(worthOfATurn(caster(hero(WIZARD, 5, 5), 2, List.of(), SpellCatalog.FIREBALL))).isCloseTo(2.4, within(CLOSE));
    }

    // ---- whom it is attacked for ---------------------------------------------------------------

    private static List<String> attackedBy(Combatant monster, Combatant... heroes) {
        return turnOf(monster, heroes).of(CombatEvent.Attack.class).stream().map(CombatEvent.Attack::target).toList();
    }

    private static EventLog turnOf(Combatant actor, Combatant... others) {
        List<Combatant> all = new ArrayList<>(List.of(actor));
        all.addAll(List.of(others));
        EventLog log = new EventLog();
        Encounter fight = Encounter.builder(Grid.open(20, 12), all, new LabeledRandom(11))
                .policyFor(c -> c == actor ? HalfSaves.told(TacticalPolicy.DEFAULT) : TurnPolicy.IDLE).sink(log).build();
        fight.rollInitiative();
        fight.runRound();
        return log;
    }

    private static Combatant monster() {
        return new Combatant(CombatantSpec.builder(MONSTER, MONSTER, Side.ENEMY, 5, AbilityScores.allTens(), AC, 100)
                .position(new Cell(6, 5)).attacks(List.of(sword(5))).build());
    }

    /** Between a wizard and a fighter it takes the wizard, while there is more to fear of a spell than of two blows. */
    @ParameterizedTest
    @CsvSource({"3, wizard", "2, fighter", "0, fighter"})
    void itAttacksTheWizardUntilTheGreatSpellsAreSpent(int highestSlot, String attacked) {
        assertThat(attackedBy(monster(), fighter(7, 5), wizard(highestSlot))).containsExactly(attacked);
    }

    /**
     * Two that are as dangerous as each other are equal to the last bit, one by a spell attack and one by a blow, whatever the
     * number: the first of them is attacked, on either side of the monster and in either order.
     */
    @ParameterizedTest
    @ValueSource(ints = {7, 11, 14, 27, 28})
    void aSpellAttackAndABlowThatDealTheSameAreEqual(int damage) {
        Spell ray = new Spell("ray", "Ray", 0, Spell.CastingTime.ACTION, 60, false,
                SpellKind.AttackDamage.of((slot, level) -> Dice.of(0, 1, damage), DamageType.FIRE));

        assertThat(attackedBy(monster(), swordsman(damage), caster(hero(WIZARD, 5, 5), 0, List.of(ray)))).containsExactly(FIGHTER);
        assertThat(attackedBy(monster(), caster(hero(WIZARD, 5, 5), 0, List.of(ray)), swordsman(damage))).containsExactly(WIZARD);
    }

    private static Combatant swordsman(int damage) {
        return new Combatant(hero(FIGHTER, 7, 5).attacks(List.of(sword(damage))).build());
    }

    /**
     * From 50 a turn on, if all of it hits, nobody is feared the more: of two such the nearer is attacked. Below that the more dangerous one is
     * attacked, a step or two farther off. The monster is great enough to take the strike for walking there.
     */
    @ParameterizedTest
    @CsvSource({"30, 40, far", "49, 52, near", "50, 90, near", "40, 41, near", "40, 45, far"})
    void beyondACertainDangerTheNearerIsAttacked(int damageOfTheNear, int damageOfTheFar, String attacked) {
        Combatant near = new Combatant(hero("near", 7, 5).attacks(List.of(sword(damageOfTheNear))).build());
        Combatant far = new Combatant(hero("far", 3, 5).attacks(List.of(sword(damageOfTheFar))).build());

        Combatant giant = new Combatant(CombatantSpec.builder(MONSTER, MONSTER, Side.ENEMY, 5, AbilityScores.allTens(), AC, 1000)
                .position(new Cell(6, 5)).attacks(List.of(sword(5))).build());

        assertThat(attackedBy(giant, far, near)).containsExactly(attacked);
    }

    // ---- what it is worth to deny ---------------------------------------------------------------

    /** The knight has the better arm and the mage the better turn, until its slot of level 3 is spent. */
    @ParameterizedTest
    @CsvSource({"3, mage", "2, knight"})
    void aHoldGoesToWhoeverHasTheBetterTurn(int highestSlot, String held) {
        Combatant cleric = caster(hero("cleric", 5, 5), 2, List.of(), SpellCatalog.HOLD_PERSON);
        Map<Ability, Integer> neverSaves = Map.of(Ability.WIS, -50);
        Combatant knight = new Combatant(creature("knight", Side.ENEMY, 9, 4).attacks(List.of(sword(30))).saveBonuses(neverSaves).build());
        Combatant mage = caster(creature("mage", Side.ENEMY, 9, 6).saveBonuses(neverSaves), highestSlot, List.of(),
                SpellCatalog.SCORCHING_RAY, SpellCatalog.FIREBALL);

        turnOf(cleric, knight, mage);

        assertThat(List.of(knight, mage)).filteredOn(c -> c.hasCondition(Condition.PARALYZED)).extracting(Combatant::id).containsExactly(held);
    }

    /**
     * A Roar that stuns for a turn whoever fails the save, half of them, against a claw that hits six times in ten. The
     * wizard's turn is worth 21 with its Fireball and 6.6 without: the Roar 10.5 or 3.3, and a claw for 17 or 18 just less or
     * just more than 10.5.
     */
    @ParameterizedTest
    @CsvSource({"3, 17, true", "3, 18, false", "0, 17, false", "0, 5, true", "0, 6, false"})
    void anActionThatStunsIsWorthTheTurnsItDenies(int highestSlot, int claw, boolean roars) {
        SaveAction roar = new SaveAction("Roar", SaveAction.Cost.ACTION, new Area.Emanation(30), Ability.WIS, 15, null, null, List.of(),
                false, false, new SaveAction.Usage.AtWill(), List.of(Rider.of(Condition.STUNNED, Rider.Until.END_OF_SOURCE_TURN)), null, null);
        Combatant beast = new Combatant(creature("beast", Side.ENEMY, 6, 5).attacks(List.of(sword(claw))).saveActions(List.of(roar)).build());

        EventLog log = turnOf(beast, wizard(highestSlot));

        assertThat(log.of(CombatEvent.AbilityUse.class)).hasSize(roars ? 1 : 0);
        assertThat(log.of(CombatEvent.Attack.class)).hasSize(roars ? 0 : 1);
    }

    /** A Glare that frightens for a minute whoever fails, half of them: worth two fifths of two turns of the victim's attacks, half the time. */
    private static boolean glaresRatherThanClaws(int claw, Combatant victim) {
        SaveAction glare = new SaveAction("Glare", SaveAction.Cost.ACTION, new Area.Emanation(30), Ability.WIS, 15, null, null, List.of(),
                false, false, new SaveAction.Usage.AtWill(), List.of(Rider.of(Condition.FRIGHTENED, Rider.Until.MINUTE)), null, null);
        Combatant beast = new Combatant(creature("beast", Side.ENEMY, 6, 5).attacks(List.of(sword(claw))).saveActions(List.of(glare)).build());
        return turnOf(beast, victim).of(CombatEvent.Attack.class).isEmpty();
    }

    /**
     * Fear takes nothing from a Fireball, which asks for a save: of a wizard that has nothing else there is the staff to spoil, 2.4 a
     * turn. A Fire Bolt is an attack, 6.6, and so are the four rays that the slot of the Fireball would pay for, 16.8. The glare is
     * worth two fifths of that, and the claw it is weighed against hits six times in ten.
     */
    @ParameterizedTest
    @CsvSource({"Fireball, 1, 2", "Fire Bolt, 4, 5", "Scorching Ray, 11, 12"})
    void whatHindersAttacksIsWorthNothingAgainstASpellThatAsksForASave(String best, int less, int more) {
        List<Spell> cantrips = best.equals("Fireball") ? List.of() : List.of(SpellCatalog.FIRE_BOLT);
        Spell[] spells = best.equals("Scorching Ray") ? new Spell[] {SpellCatalog.FIREBALL, SpellCatalog.SCORCHING_RAY} : new Spell[] {SpellCatalog.FIREBALL};

        assertThat(glaresRatherThanClaws(less, caster(hero(WIZARD, 5, 5), 3, cantrips, spells))).isTrue();
        assertThat(glaresRatherThanClaws(more, caster(hero(WIZARD, 5, 5), 3, cantrips, spells))).isFalse();
    }

    /**
     * A Fireball at a fighter that would wake the wizard asleep beside it does 42 for a slot of 4.5. It costs the two rounds
     * the wizard would have slept: 42 while that one has a Fireball itself, and 13.2 when it has its Fire Bolt left. The
     * fighter stands in a corner of the field, the sleeper a step nearer to its middle, so that no point takes him alone.
     */
    @ParameterizedTest
    @CsvSource({"3, Fire Bolt", "0, Fireball"})
    void aSleepingCasterIsLeftAsleepForWhatItWouldCast(int sleepersSlots, String cast) {
        Combatant mage = caster(creature("mage", Side.ENEMY, 15, 5), 3, List.of(SpellCatalog.FIRE_BOLT), SpellCatalog.FIREBALL);
        Combatant sleeper = wizard(sleepersSlots);
        sleeper.setPosition(new Cell(1, 1));
        sleeper.applyEffect(EffectSpec.of("mage", "Hypnotic Pattern", new Ending.Rounds(10), Condition.INCAPACITATED)
                .limiting(Limits.NONE.withSpeed(Limits.Speed.ZERO).endingOnDamage()).heldBy("mage"));

        EventLog log = turnOf(mage, fighter(0, 0), sleeper);

        assertThat(log.of(CombatEvent.SpellCast.class)).extracting(CombatEvent.SpellCast::spell).containsExactly(cast);
    }

    // ---- a turn that a breath or a monster's spell makes dear ------------------------------------

    private static final SaveAction.Usage AT_WILL = new SaveAction.Usage.AtWill();
    private static final String DRAKE = "drake";
    private static final String KNIGHT = "knight";

    /** An action of its own at whoever is within 60 ft, for that much Fire damage or half of it. */
    private static SaveAction breath(int damage, SaveAction.Cost cost, boolean half, SaveAction.Usage usage, SaveAction.TargetState needs, SpellMark mark) {
        return new SaveAction("Breath", cost, new Area.Single(60), Ability.DEX, 15, Dice.of(0, 1, damage), DamageType.FIRE, List.of(),
                half, false, usage, List.of(), needs, mark);
    }

    private static SaveAction breath(int damage) {
        return breath(damage, SaveAction.Cost.ACTION, true, AT_WILL, null, null);
    }

    private static SpellMark andLater(int damage) {
        return SpellMark.at(4).hurtingLater(new ExtraDamage(Dice.of(0, 1, damage), DamageType.ACID));
    }

    /** What to compare with: the knight beside it hits for 30, and is worth 18 a turn. */
    private static Stream<Arguments> breaths() {
        SaveAction.Cost action = SaveAction.Cost.ACTION;
        return Stream.of(
                arguments("three quarters of 23", breath(23), KNIGHT),
                arguments("three quarters of 25", breath(25), DRAKE),
                arguments("half of 35, which a success avoids", breath(35, action, false, AT_WILL, null, null), KNIGHT),
                arguments("half of 37, which a success avoids", breath(37, action, false, AT_WILL, null, null), DRAKE),
                arguments("three quarters of 23, and half of 1 later", breath(23, action, true, AT_WILL, null, andLater(1)), KNIGHT),
                arguments("three quarters of 23, and half of 2 later", breath(23, action, true, AT_WILL, null, andLater(2)), DRAKE),
                arguments("one beside its action", breath(60, SaveAction.Cost.BONUS_ACTION, true, AT_WILL, null, null), KNIGHT),
                arguments("one for somebody Prone", breath(60, action, true, AT_WILL, SaveAction.TargetState.PRONE, null), KNIGHT));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("breaths")
    void aHoldGoesToTheDrakeWhoseBreathIsWorthMoreThanTheKnightsSword(String what, SaveAction breath, String held) {
        Combatant knight = unwise(creature(KNIGHT, Side.ENEMY, 9, 4).attacks(List.of(sword(30))));
        Combatant drake = unwise(creature(DRAKE, Side.ENEMY, 9, 6).attacks(List.of(sword(10))).saveActions(List.of(breath)));

        turnOf(caster(hero("cleric", 5, 5), 2, List.of(), SpellCatalog.HOLD_PERSON), knight, drake);

        assertThat(List.of(knight, drake)).filteredOn(c -> c.hasCondition(Condition.PARALYZED)).extracting(Combatant::id).containsExactly(held);
    }

    /** The last it lists is the weakest. */
    @Test
    void theBestOfItsBreathsCounts() {
        SaveAction puff = new SaveAction("Puff", SaveAction.Cost.ACTION, new Area.Single(60), Ability.DEX, 15, Dice.of(0, 1, 5), DamageType.COLD, List.of(),
                true, false, AT_WILL, List.of(), null, null);
        Combatant knight = unwise(creature(KNIGHT, Side.ENEMY, 9, 4).attacks(List.of(sword(30))));
        Combatant drake = unwise(creature(DRAKE, Side.ENEMY, 9, 6).attacks(List.of(sword(10))).saveActions(List.of(breath(25), puff)));

        turnOf(caster(hero("cleric", 5, 5), 2, List.of(), SpellCatalog.HOLD_PERSON), knight, drake);

        assertThat(drake.hasCondition(Condition.PARALYZED)).isTrue();
    }

    private static Combatant unwise(CombatantSpec.Builder creature) {
        return new Combatant(creature.saveBonuses(Map.of(Ability.WIS, -50)).build());
    }

    /** The drake breathes before the cleric's turn. What it can do again on its next turn is what it is held for, and a breath of once a day is over. */
    @ParameterizedTest
    @CsvSource({"true, drake", "false, knight"})
    void aBreathThatIsSpentIsNotFeared(boolean again, String held) {
        SaveAction breath = breath(40, SaveAction.Cost.ACTION, true, again ? AT_WILL : new SaveAction.Usage.PerDay(1), null, null);
        Combatant knight = unwise(creature(KNIGHT, Side.ENEMY, 9, 4).attacks(List.of(sword(30))));
        Combatant drake = unwise(CombatantSpec.builder(DRAKE, DRAKE, Side.ENEMY, 5, AbilityScores.of(10, 200, 10, 10, 10, 10), AC, 100)
                .position(new Cell(9, 6)).attacks(List.of(sword(10))).saveActions(List.of(breath)));
        Combatant cleric = caster(hero("cleric", 5, 5), 2, List.of(), SpellCatalog.HOLD_PERSON);
        TurnPolicy breathes = api -> api.useSaveAction(breath, cleric.position());
        Map<String, TurnPolicy> policies = Map.of(DRAKE, breathes, "cleric", HalfSaves.told(TacticalPolicy.DEFAULT));
        EventLog log = new EventLog();
        Encounter fight = Encounter.builder(Grid.open(20, 12), List.of(cleric, knight, drake), new LabeledRandom(11))
                .policyFor(c -> policies.getOrDefault(c.id(), TurnPolicy.IDLE)).sink(log).build();
        fight.rollInitiative();

        fight.runRound();

        assertThat(log.of(CombatEvent.AbilityUse.class)).extracting(CombatEvent.AbilityUse::source).containsExactly(DRAKE);
        assertThat(List.of(knight, drake)).filteredOn(c -> c.hasCondition(Condition.PARALYZED)).extracting(Combatant::id).containsExactly(held);
    }

    /** Nor does fear take anything from a breath: the drake that bites for 6 a turn and breathes for 30 is glared at for its bite. */
    @Test
    void whatHindersAttacksIsWorthNothingAgainstABreath() {
        assertThat(glaresRatherThanClaws(3, drakeThatBreathes())).isTrue();
        assertThat(glaresRatherThanClaws(5, drakeThatBreathes())).isFalse();
    }

    private static Combatant drakeThatBreathes() {
        return new Combatant(hero(DRAKE, 5, 5).attacks(List.of(sword(10))).saveActions(List.of(breath(40))).build());
    }

    /** Whom to attack is asked of its attacks and the spells it has slots for alone: the knight, though the drake breathes for more. */
    @Test
    void noBreathMakesAnybodyATarget() {
        Combatant knight = new Combatant(creature(KNIGHT, Side.ENEMY, 7, 5).attacks(List.of(sword(20))).build());
        Combatant drake = new Combatant(creature(DRAKE, Side.ENEMY, 5, 5).attacks(List.of(sword(10))).saveActions(List.of(breath(100))).build());

        assertThat(attackedBy(new Combatant(hero(FIGHTER, 6, 5).attacks(List.of(sword(5))).build()), drake, knight)).containsExactly(KNIGHT);
    }

    /**
     * A Fireball at a knight does 42 and costs a slot, 4.5. The drake that sleeps beside it would breathe for 30 a turn, or bite for 6.
     * The knight stands in a corner of the field, the drake a step nearer to its middle, so that no point takes the knight alone.
     */
    @ParameterizedTest
    @CsvSource({"true, Fire Bolt", "false, Fireball"})
    void aSleepingDrakeIsLeftAsleepForItsBreath(boolean breathes, String cast) {
        Combatant wizard = caster(hero(WIZARD, 15, 5), 3, List.of(SpellCatalog.FIRE_BOLT), SpellCatalog.FIREBALL);
        Combatant drake = new Combatant(creature(DRAKE, Side.ENEMY, 1, 1).attacks(List.of(sword(10)))
                .saveActions(breathes ? List.of(breath(40)) : List.of()).build());
        drake.applyEffect(EffectSpec.of(WIZARD, "Hypnotic Pattern", new Ending.Rounds(10), Condition.INCAPACITATED)
                .limiting(Limits.NONE.withSpeed(Limits.Speed.ZERO).endingOnDamage()).heldBy(WIZARD));
        Combatant knight = new Combatant(creature(KNIGHT, Side.ENEMY, 0, 0).attacks(List.of(sword(30))).build());

        assertThat(turnOf(wizard, knight, drake).of(CombatEvent.SpellCast.class)).extracting(CombatEvent.SpellCast::spell).containsExactly(cast);
    }
}
