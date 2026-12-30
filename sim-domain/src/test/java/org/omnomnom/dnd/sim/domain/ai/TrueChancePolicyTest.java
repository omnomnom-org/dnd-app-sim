package org.omnomnom.dnd.sim.domain.ai;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.omnomnom.dnd.sim.domain.combat.AttackKind;
import org.omnomnom.dnd.sim.domain.combat.AttackProfile;
import org.omnomnom.dnd.sim.domain.combat.AttackRoutine;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.CombatantSpec;
import org.omnomnom.dnd.sim.domain.combat.CombatantTestAccess;
import org.omnomnom.dnd.sim.domain.combat.Encounter;
import org.omnomnom.dnd.sim.domain.combat.Feature;
import org.omnomnom.dnd.sim.domain.combat.FeatureFactory;
import org.omnomnom.dnd.sim.domain.combat.LegendaryOption;
import org.omnomnom.dnd.sim.domain.combat.Rider;
import org.omnomnom.dnd.sim.domain.combat.SaveAction;
import org.omnomnom.dnd.sim.domain.combat.SpellMark;
import org.omnomnom.dnd.sim.domain.combat.TurnPolicy;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.event.EventLog;
import org.omnomnom.dnd.sim.domain.combat.spell.Spell;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellKind;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellcastingSpec;
import org.omnomnom.dnd.sim.domain.content.feature.EvasionFeature;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterTraits;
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

/**
 * That the policy weighs what a save can do by how likely the one that would save is to fail it, in every place where it has
 * somebody in mind. A save bonus of -50 fails whatever the d20 shows and one of +50 never does, and the numbers are set so that a
 * policy that counted half of the time would choose otherwise in one of the two. An attack of a creature is expected to hit six
 * times in ten ({@link SureBlow#usual}) unless a test says half.
 */
class TrueChancePolicyTest {

    private static final int AC = 15;
    private static final int STURDY = 1000;
    private static final int FAILS = -50;
    private static final int SAVES = 50;
    private static final Grid FIELD = Grid.open(40, 40);
    private static final Cell HERE = new Cell(20, 20);
    private static final Cell EAST = new Cell(22, 20);
    private static final Cell WEST = new Cell(18, 20);
    /** Out of everybody's reach. */
    private static final Cell AFAR = new Cell(30, 20);
    private static final String SHOT = "Shot";
    private static final String CLAW = "Claw";
    private static final String BREATH = "Breath";
    private static final String SPELL = "Spell";
    private static final String ACTOR = "actor";

    private static CombatantSpec.Builder spec(String id, Side side, Cell at) {
        return CombatantSpec.builder(id, id, side, 5, AbilityScores.allTens(), AC, STURDY).position(at);
    }

    private static Combatant saver(String id, Cell at, int bonus, Feature... features) {
        return new Combatant(spec(id, Side.PARTY, at).saveBonuses(Map.of(Ability.DEX, bonus, Ability.WIS, bonus))
                .features(Stream.of(features).<FeatureFactory>map(feature -> () -> feature).toList()).build());
    }

    private static Combatant foe(Cell at, int bonus, Feature... features) {
        return new Combatant(spec("foe", Side.ENEMY, at).saveBonuses(Map.of(Ability.DEX, bonus, Ability.WIS, bonus))
                .attacks(List.of(SureBlow.usual(AC, "Sword", AttackKind.MELEE, 20, DamageType.SLASHING).reachFt(5).build()))
                .features(Stream.of(features).<FeatureFactory>map(feature -> () -> feature).toList()).build());
    }

    private static Combatant swordsman(String id, Cell at, int damage, int bonus, Feature... features) {
        return new Combatant(spec(id, Side.ENEMY, at).saveBonuses(Map.of(Ability.WIS, bonus))
                .attacks(List.of(SureBlow.usual(AC, "Sword", AttackKind.MELEE, damage, DamageType.SLASHING).reachFt(5).build()))
                .features(Stream.of(features).<FeatureFactory>map(feature -> () -> feature).toList()).build());
    }

    private static AttackProfile bow(int damage) {
        return SureBlow.usual(AC, SHOT, AttackKind.RANGED, damage, DamageType.PIERCING).rangeFt(150).build();
    }

    /** A caster whose spells are saved against DC 11. */
    private static CombatantSpec.Builder caster(List<Spell> cantrips, Spell... spells) {
        return spec(ACTOR, Side.PARTY, HERE).spellcasting(new SpellcastingSpec(Ability.WIS,
                List.of(new SpellcastingSpec.Slot(1, 2), new SpellcastingSpec.Slot(2, 2), new SpellcastingSpec.Slot(3, 2)), cantrips,
                List.of(spells), false));
    }

    private static Combatant mage(int shot, List<Spell> cantrips, Spell... spells) {
        return new Combatant(caster(cantrips, spells).attacks(List.of(bow(shot))).build());
    }

    private static Spell bolt(int damage, SpellKind.OnSuccess onSuccess) {
        return new Spell("bolt", SPELL, 0, Spell.CastingTime.ACTION, 120, false,
                SpellKind.SaveDamage.of(Ability.DEX, (slot, level) -> Dice.of(0, 1, damage), DamageType.FIRE, onSuccess));
    }

    /** What the actor does with its actions in one round, each attack, spell and ability by name. */
    private static List<String> deeds(Combatant actor, Combatant... others) {
        return deeds(turnOf(actor, others), actor.id());
    }

    private static List<String> deeds(EventLog log, String actor) {
        return log.events().stream().flatMap(event -> switch (event) {
            case CombatEvent.Attack a when a.attacker().equals(actor) -> Stream.of(a.weapon());
            case CombatEvent.SpellCast s when s.caster().equals(actor) -> Stream.of(s.spell());
            case CombatEvent.AbilityUse u when u.source().equals(actor) -> Stream.of(u.ability());
            default -> Stream.<String>empty();
        }).toList();
    }

    private static EventLog turnOf(Combatant actor, Combatant... others) {
        List<Combatant> all = new ArrayList<>(List.of(actor));
        all.addAll(List.of(others));
        EventLog log = new EventLog();
        Encounter fight = Encounter.builder(FIELD, all, new LabeledRandom(7))
                .policyFor(c -> c == actor ? TacticalPolicy.DEFAULT : TurnPolicy.IDLE).sink(log).build();
        fight.rollInitiative();
        fight.runRound();
        return log;
    }

    // ---- a hero's spells ----------------------------------------------------------------------------

    /** The bolt deals 10 to one that fails: more than the 7.2 of the one shot and, at no chance, less than the 3.6 of the other. */
    @ParameterizedTest
    @CsvSource({"-50, 12, Spell", "50, 6, Shot"})
    void aDamageSpellIsWorthTheChanceThatItsSaveIsFailed(int save, int shot, String deed) {
        assertThat(deeds(mage(shot, List.of(bolt(10, SpellKind.OnSuccess.NONE))), foe(AFAR, save))).containsExactly(deed);
    }

    /** An area of 28 that a success halves, less 4.5 for its slot: 23.5 at one that fails and 9.5 at one that saves. */
    @ParameterizedTest
    @CsvSource({"-50, 30, Spell", "50, 20, Shot"})
    void anAreaSpellIsWorthTheChanceThatEachFails(int save, int shot, String deed) {
        Spell ball = new Spell("ball", SPELL, 3, Spell.CastingTime.ACTION, 150, false,
                SpellKind.SaveDamage.of(Ability.DEX, (slot, level) -> Dice.of(0, 1, 28), DamageType.FIRE, SpellKind.OnSuccess.HALF)
                        .over(new Area.Sphere(20, 150)));
        assertThat(deeds(mage(shot, List.of(), ball), foe(AFAR, save))).containsExactly(deed);
    }

    /** With Evasion a failure takes half of the 20 and a success nothing. */
    @ParameterizedTest
    @CsvSource({"true, 20, Shot", "false, 20, Spell", "true, 12, Spell"})
    void evasionTakesFromWhatASpellIsWorth(boolean evasion, int shot, String deed) {
        Feature[] features = evasion ? new Feature[] {new EvasionFeature()} : new Feature[0];
        assertThat(deeds(mage(shot, List.of(bolt(20, SpellKind.OnSuccess.HALF))), foe(AFAR, FAILS, features))).containsExactly(deed);
    }

    /**
     * Vicious Mockery: 7 damage, and two fifths of what is expected of the foe's blow of 20, which hits six times in ten, taken from
     * it. Against one that fails that is 11.8: more than the 10.8 of a shot for 18 and less than the 13.2 of one for 22. Against one
     * that saves it is nothing, less than the 3.6 of a shot for 6.
     */
    @ParameterizedTest
    @CsvSource({"-50, 18, Vicious Mockery", "-50, 22, Shot", "50, 6, Shot"})
    void viciousMockeryIsWorthTheChanceThatItLands(int save, int shot, String deed) {
        assertThat(deeds(mage(shot, List.of(SpellCatalog.VICIOUS_MOCKERY)), foe(AFAR, save))).containsExactly(deed);
    }

    /** A turn of the foe is worth 12 and a hold two of them, less 3 for the slot: 21 against one that fails. */
    @ParameterizedTest
    @CsvSource({"-50, 25, Hold Person", "50, 10, Shot"})
    void aHoldIsWorthTheChanceThatItTakesHold(int save, int shot, String deed) {
        assertThat(deeds(mage(shot, List.of(), SpellCatalog.HOLD_PERSON), foe(AFAR, save))).containsExactly(deed);
    }

    /**
     * A hold at the one with the stronger sword, which fails two saves in five, is worth 16.2, and at the other, which fails twice as
     * often, 25.8: between them a shot for 35 is worth 21.
     */
    @Test
    void aHoldGoesAtTheOneAgainstWhomItIsWorthMostAndNotAtTheMostDangerous() {
        Combatant strong = swordsman("strong", AFAR, 40, 2);
        Combatant weak = swordsman("weak", new Cell(30, 22), 30, -6);
        EventLog log = turnOf(mage(35, List.of(), SpellCatalog.HOLD_PERSON), strong, weak);
        assertThat(deeds(log, ACTOR)).containsExactly("Hold Person");
        assertThat(weak.hasCondition(Condition.PARALYZED)).isTrue();
    }

    /** The more dangerous one gets nothing from a failure while it has a Legendary Resistance left, so the hold goes past it. */
    @ParameterizedTest
    @CsvSource({"1, false, true", "0, true, false"})
    void aHoldGoesPastOneWithLegendaryResistanceLeft(int uses, boolean strongHeld, boolean weakHeld) {
        Combatant strong = swordsman("strong", AFAR, 40, FAILS, new MonsterTraits.LegendaryResistance(uses));
        Combatant weak = swordsman("weak", new Cell(30, 22), 30, FAILS);
        EventLog log = turnOf(mage(20, List.of(), SpellCatalog.HOLD_PERSON), strong, weak);
        assertThat(deeds(log, ACTOR)).containsExactly("Hold Person");
        assertThat(List.of(strong.hasCondition(Condition.PARALYZED), weak.hasCondition(Condition.PARALYZED)))
                .containsExactly(strongHeld, weakHeld);
    }

    /** With a use left the failure is turned into a success, and the hold is worth nothing; with none left it is worth 21. */
    @ParameterizedTest
    @CsvSource({"1, Shot", "0, Hold Person"})
    void aHoldIsNotThrownAtALegendaryResistanceThatIsLeft(int uses, String deed) {
        assertThat(deeds(mage(10, List.of(), SpellCatalog.HOLD_PERSON), foe(AFAR, FAILS, new MonsterTraits.LegendaryResistance(uses))))
                .containsExactly(deed);
    }

    /** Legendary Resistance does nothing about damage in what the policy counts. */
    @Test
    void legendaryResistanceTakesNothingFromWhatDamageIsWorth() {
        Combatant foe = foe(AFAR, FAILS, new MonsterTraits.LegendaryResistance(3));
        assertThat(deeds(mage(12, List.of(bolt(10, SpellKind.OnSuccess.NONE))), foe)).containsExactly(SPELL);
    }

    // ---- what a creature does that has nothing worth doing --------------------------------------------

    /** The bolt is worth nothing against one that never fails: it shoots. */
    @Test
    void oneWhoseSpellIsWorthNothingAttacks() {
        assertThat(deeds(mage(1, List.of(bolt(10, SpellKind.OnSuccess.NONE))), foe(AFAR, SAVES))).containsExactly(SHOT);
    }

    /** With nothing to attack with it casts it all the same: it costs nothing, and the save is rolled. */
    @Test
    void oneWithNothingButASpellWorthNothingStillCastsIt() {
        Combatant unarmed = new Combatant(caster(List.of(bolt(10, SpellKind.OnSuccess.NONE))).build());
        assertThat(deeds(unarmed, foe(AFAR, SAVES))).containsExactly(SPELL);
    }

    // ---- a stat block's save actions -------------------------------------------------------------------

    private static SaveAction action(String name, SaveAction.Cost cost, Area area, int damage, boolean half, Rider... onFail) {
        return new SaveAction(name, cost, area, Ability.DEX, 15, damage == 0 ? null : Dice.of(0, 1, damage),
                damage == 0 ? null : DamageType.FIRE, List.of(), half, false, new SaveAction.Usage.AtWill(), List.of(onFail), null, null);
    }

    private static SaveAction breath(int damage, boolean half) {
        return action(BREATH, SaveAction.Cost.ACTION, new Area.Cone(30), damage, half);
    }

    private static CombatantSpec.Builder dragonSpec() {
        return spec(ACTOR, Side.ENEMY, HERE);
    }

    private static AttackProfile claw(int damage) {
        return SureBlow.even(AC, CLAW, AttackKind.MELEE, damage, DamageType.SLASHING).reachFt(10).build();
    }

    private static Combatant dragon(int claw, SaveAction action) {
        return new Combatant(dragonSpec().attacks(List.of(claw(claw))).saveActions(List.of(action)).build());
    }

    /** A claw for 20 is worth 10, and one for 30, 15. */
    @ParameterizedTest
    @CsvSource({"-50, 12, 20, Breath", "50, 30, 20, Claw"})
    void aBreathIsWorthTheChanceThatItsSaveIsFailed(int save, int breath, int claw, String deed) {
        assertThat(deeds(dragon(claw, breath(breath, false)), saver("hero", EAST, save))).containsExactly(deed);
    }

    /** A turn of a hero with an axe for 50 is worth 30: what a stun for one turn takes from one that fails. */
    @ParameterizedTest
    @CsvSource({"-50, 50, 0, Stun", "50, 20, 0, Claw", "-50, 20, 1, Claw"})
    void aStunIsWorthTheChanceThatItTakesHold(int save, int claw, int resistances, String deed) {
        Combatant hero = new Combatant(spec("hero", Side.PARTY, EAST).saveBonuses(Map.of(Ability.DEX, save))
                .attacks(List.of(SureBlow.usual(AC, "Axe", AttackKind.MELEE, 50, DamageType.SLASHING).build()))
                .features(List.of(() -> new MonsterTraits.LegendaryResistance(resistances))).build());
        SaveAction stun = action("Stun", SaveAction.Cost.ACTION, new Area.Single(60), 0, false,
                Rider.of(Condition.STUNNED, Rider.Until.END_OF_TARGET_TURN));
        assertThat(deeds(dragon(claw, stun), hero)).containsExactly(deed);
    }

    /**
     * A shove for 5 and a claw worth 9.6. Restrained, the hero's attacks are hindered, and the shove is worth more; knocked Prone it
     * stands up again before it attacks, and the shove is worth its damage alone.
     */
    @ParameterizedTest
    @CsvSource({"RESTRAINED, Shove", "PRONE, Claw"})
    void toKnockDownHindersNobodysAttacks(Condition condition, String deed) {
        Combatant hero = new Combatant(spec("hero", Side.PARTY, EAST).saveBonuses(Map.of(Ability.DEX, FAILS))
                .attacks(List.of(SureBlow.usual(AC, "Axe", AttackKind.MELEE, 50, DamageType.SLASHING).build())).build());
        SaveAction shove = action("Shove", SaveAction.Cost.ACTION, new Area.Single(60), 5, false, Rider.of(condition, Rider.Until.OPEN));
        assertThat(deeds(dragon(16, shove), hero)).containsExactly(deed);
    }

    /**
     * The hero to the west is listed first and would be the first of equals; with Evasion it takes half as much of a breath that a
     * success halves, and the cone turns to the other. They stand 40 ft apart, so that no cone of 30 ft takes both.
     */
    @ParameterizedTest
    @CsvSource({"true, true, 1000, 988", "false, true, 988, 1000", "true, false, 988, 1000"})
    void theBreathTurnsFromTheOneWithEvasion(boolean evasion, boolean half, int rogue, int other) {
        Combatant west = saver("rogue", new Cell(16, 20), FAILS, evasion ? new Feature[] {new EvasionFeature()} : new Feature[0]);
        Combatant east = saver("other", new Cell(24, 20), FAILS);
        turnOf(dragon(2, breath(12, half)), west, east);
        assertThat(List.of(west.hp(), east.hp())).containsExactly(rogue, other);
    }

    /** Hit or miss, the arrow bursts for 24: the arrow is worth 10, and the burst 24 more at one that fails it and nothing else. */
    @ParameterizedTest
    @CsvSource({"-50, 60, true", "50, 30, false"})
    void theBurstOfAShotCountsAtTheChanceThatItsSaveIsFailed(int save, int claw, boolean shoots) {
        SaveAction burst = new SaveAction(SPELL, SaveAction.Cost.ACTION, new Area.Sphere(5, 60), Ability.DEX, 15, Dice.of(0, 1, 24),
                DamageType.COLD, List.of(), false, false, new SaveAction.Usage.AtWill(), List.of(), null, SpellMark.at(2));
        AttackProfile arrow = SureBlow.even(AC, SPELL, AttackKind.RANGED, 20, DamageType.ACID).rangeFt(60)
                .casting(new AttackProfile.Casting(SpellMark.at(2), 1, false, burst)).build();
        Combatant dragon = new Combatant(dragonSpec().attacks(List.of(claw(claw)))
                .routines(List.of(new AttackRoutine(List.of(new AttackRoutine.Slot(List.of(claw(claw), arrow)))))).build());
        assertThat(deeds(dragon, saver("hero", EAST, save))).containsExactly(shoots ? SPELL : CLAW);
    }

    // ---- a friend in the way ---------------------------------------------------------------------------

    /**
     * A breath for 28 that a success halves, two heroes that fail it and a kobold with 28 Hit Points and a sword beside them. A kobold
     * that fails is dropped, and costs its turns: the breath is then worth less than nothing. One that saves loses 14 and stays up,
     * and the breath is worth 42. So it is with a kobold that fails and has Evasion.
     */
    @ParameterizedTest
    @CsvSource({"-50, false, 2, Claw", "50, false, 60, Breath", "-50, true, 60, Breath"})
    void aFriendIsCountedAtTheChanceThatItFails(int save, boolean evasion, int claw, String deed) {
        // It does not walk to where the cone would miss the kobold.
        Combatant dragon = new Combatant(dragonSpec().speedFt(0).attacks(List.of(claw(claw))).saveActions(List.of(breath(28, true))).build());
        Combatant kobold = new Combatant(spec("kobold", Side.ENEMY, new Cell(23, 20)).saveBonuses(Map.of(Ability.DEX, save))
                .features(evasion ? List.of(EvasionFeature::new) : List.of())
                .attacks(List.of(SureBlow.usual(AC, "Sword", AttackKind.MELEE, 30, DamageType.SLASHING).reachFt(5).build())).build());
        CombatantTestAccess.setHp(kobold, 28);
        assertThat(deeds(dragon, saver("a", new Cell(21, 20), FAILS), saver("b", EAST, FAILS), kobold)).containsExactly(deed);
    }

    /**
     * A ball of 28 that a success halves, two ogres in a corner that fail it, and before them a fighter with 20 Hit Points and a sword.
     * A fighter that never fails loses 14: the ball is worth 37.5, more than the 24 of a shot for 40. One that always fails is dropped:
     * the ball is worth less than nothing.
     */
    @ParameterizedTest
    @CsvSource({"50, 40, Spell", "-50, 10, Shot"})
    void aFriendInTheWayOfASpellIsCountedAtTheChanceThatItFails(int save, int shot, String deed) {
        Spell ball = new Spell("ball", SPELL, 3, Spell.CastingTime.ACTION, 150, false,
                SpellKind.SaveDamage.of(Ability.DEX, (slot, level) -> Dice.of(0, 1, 28), DamageType.FIRE, SpellKind.OnSuccess.HALF)
                        .over(new Area.Sphere(20, 150)));
        Combatant fighter = new Combatant(spec("fighter", Side.PARTY, new Cell(38, 1)).saveBonuses(Map.of(Ability.DEX, save))
                .attacks(List.of(SureBlow.usual(AC, "Sword", AttackKind.MELEE, 30, DamageType.SLASHING).reachFt(5).build())).build());
        CombatantTestAccess.setHp(fighter, 20);
        assertThat(deeds(mage(shot, List.of(), ball), ogre("first", new Cell(39, 0)), ogre("second", new Cell(39, 1)), fighter))
                .containsExactly(deed);
    }

    /** One of the other side that fails every Dexterity save. */
    private static Combatant ogre(String id, Cell at) {
        return new Combatant(spec(id, Side.ENEMY, at).saveBonuses(Map.of(Ability.DEX, FAILS)).build());
    }

    // ---- a boss between turns ---------------------------------------------------------------------------

    /** A claw for 30 is worth 15. The gaze, 40, is worth that to one that fails and 2 to one that saves on a 2. */
    @ParameterizedTest
    @CsvSource({"-50, Gaze", "13, Claw"})
    void aLegendaryOptionIsChosenByTheChanceThatItsSaveIsFailed(int save, String taken) {
        SaveAction gaze = action("Gaze", SaveAction.Cost.LEGENDARY, new Area.Single(60), 40, false);
        Combatant boss = new Combatant(dragonSpec().legendaryActions(1)
                .legendaryOptions(List.of(new LegendaryOption(CLAW, List.of(claw(30)), 0, false), LegendaryOption.of(gaze, false)))
                .build());
        EventLog log = new EventLog();
        Encounter fight = Encounter.builder(FIELD, List.of(saver("hero", EAST, save), boss), new LabeledRandom(7))
                .policyFor(c -> c == boss ? TacticalPolicy.DEFAULT : TurnPolicy.IDLE).sink(log).build();
        fight.runRound();
        List<String> deeds = log.events().stream().flatMap(event -> switch (event) {
            case CombatEvent.Legendary attack -> Stream.of(CLAW);
            case CombatEvent.AbilityUse use -> Stream.of(use.ability());
            default -> Stream.<String>empty();
        }).toList();
        assertThat(deeds).containsExactly(taken);
    }

    // ---- what is coming at me ---------------------------------------------------------------------------

    /**
     * A badly hurt healer whose Cure Wounds restores 9 heals when that is at least what the enemy is expected to deal to it in a turn:
     * nothing from a bolt that it never fails to save against, and all 14 of one that it always fails.
     */
    @ParameterizedTest
    @CsvSource({"50, 40, Cure Wounds", "-50, 14, Shot"})
    void aHealWeighsWhatTheEnemysSpellWouldDoToTheHealer(int save, int damage, String deed) {
        Combatant healer = new Combatant(caster(List.of(), SpellCatalog.CURE_WOUNDS).attacks(List.of(bow(5)))
                .saveBonuses(Map.of(Ability.DEX, save)).build());
        CombatantTestAccess.setHp(healer, 10);
        Combatant enemy = new Combatant(spec("enemy", Side.ENEMY, AFAR)
                .spellcasting(new SpellcastingSpec(Ability.INT, List.of(), List.of(bolt(damage, SpellKind.OnSuccess.NONE)), List.of(), false))
                .build());
        assertThat(deeds(healer, enemy)).containsExactly(deed);
    }

    /** Where nobody in particular saves, half of the time it is: a turn of a creature with that bolt for 30 is worth 15. */
    @Test
    void whatATurnOfSomebodyIsWorthAsksForNobodysSave() {
        Combatant wizard = new Combatant(caster(List.of(bolt(30, SpellKind.OnSuccess.NONE))).build());
        assertThat(TacticalPolicy.worthOfATurn(wizard, foe(AFAR, FAILS))).isEqualTo(15);
    }
}
