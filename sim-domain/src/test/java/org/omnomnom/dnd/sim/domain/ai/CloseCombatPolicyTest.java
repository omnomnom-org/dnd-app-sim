package org.omnomnom.dnd.sim.domain.ai;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.omnomnom.dnd.sim.domain.combat.ActiveForm;
import org.omnomnom.dnd.sim.domain.combat.AttackKind;
import org.omnomnom.dnd.sim.domain.combat.AttackProfile;
import org.omnomnom.dnd.sim.domain.combat.AttackRoutine;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.CombatantSpec;
import org.omnomnom.dnd.sim.domain.combat.EffectSpec;
import org.omnomnom.dnd.sim.domain.combat.Encounter;
import org.omnomnom.dnd.sim.domain.combat.Ending;
import org.omnomnom.dnd.sim.domain.combat.Limits;
import org.omnomnom.dnd.sim.domain.combat.TurnPolicy;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.event.EventLog;
import org.omnomnom.dnd.sim.domain.combat.spell.Spell;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellKind;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellcastingSpec;
import org.omnomnom.dnd.sim.domain.content.build.SpellCatalog;
import org.omnomnom.dnd.sim.domain.content.feature.SteadyAimFeature;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.grid.Grid;
import org.omnomnom.dnd.sim.domain.rng.LabeledRandom;

/**
 * What a creature attacks with when an enemy stands at arm's length: a ranged attack has Disadvantage there and counts for
 * its usual worth times the assumed chance to hit, 0.6 by default. The bow and the Bolt here deal 10, and so are worth 6.
 */
class CloseCombatPolicyTest {

    private static final Grid FIELD = Grid.open(40, 12);
    private static final String ACTOR = "actor";
    private static final String NEAR = "near";
    private static final String FAR = "far";
    private static final String BLADE = "Blade";
    private static final String BOW = "Bow";
    private static final String BOLT = "Bolt";
    private static final String FLAME = "Flame";
    /** Beside the actor, and 25 ft from it. */
    private static final int BESIDE = 6;
    private static final int OFF = 10;

    private static Cell at(int x) {
        return new Cell(x, 5);
    }

    private static Dice flat(int amount) {
        return Dice.of(0, 1, amount);
    }

    private static AttackProfile aBlade(int damage) {
        return aBlade(damage, 5);
    }

    private static AttackProfile aBlade(int damage, int reachFt) {
        return AttackProfile.builder(BLADE, AttackKind.MELEE, 20, flat(damage), DamageType.SLASHING).reachFt(reachFt).build();
    }

    private static AttackProfile aBow() {
        return AttackProfile.builder(BOW, AttackKind.RANGED, 20, flat(10), DamageType.PIERCING).rangeFt(80).rangeLongFt(320).build();
    }

    private static CombatantSpec.Builder spec(String id, Side side, Cell at, int hp) {
        return CombatantSpec.builder(id, id, side, 5, AbilityScores.allTens(), 1, hp).position(at);
    }

    /** An opponent of the actor whose one attack deals {@code damage}; the more, the rather it is attacked. */
    private static Combatant hero(String id, int x, int hp, int damage) {
        return new Combatant(spec(id, Side.PARTY, at(x), hp).attacks(List.of(aBlade(damage))).build());
    }

    /** An attack that may be made with any of these. */
    private static AttackRoutine.Slot any(AttackProfile... options) {
        return new AttackRoutine.Slot(List.of(options));
    }

    private static Combatant monster(AttackRoutine... routines) {
        List<AttackProfile> attacks = Arrays.stream(routines).flatMap(r -> r.slots().stream()).flatMap(s -> s.options().stream())
                .distinct().toList();
        return new Combatant(spec(ACTOR, Side.ENEMY, at(5), 100).attacks(attacks).extraAttacks(routines[0].slots().size() - 1)
                .routines(List.of(routines)).build());
    }

    /** A creature with these weapons and no routine, that knows these spells and has a slot of level 1. */
    private static Combatant caster(List<AttackProfile> weapons, Spell... known) {
        return new Combatant(casterSpec(weapons, known).build());
    }

    private static CombatantSpec.Builder casterSpec(List<AttackProfile> weapons, Spell... known) {
        List<Spell> cantrips = Arrays.stream(known).filter(s -> s.level() == 0).toList();
        List<Spell> levelled = Arrays.stream(known).filter(s -> s.level() > 0).toList();
        return spec(ACTOR, Side.ENEMY, at(5), 100).attacks(weapons)
                .spellcasting(new SpellcastingSpec(Ability.CHA, List.of(new SpellcastingSpec.Slot(1, 1)), cantrips, levelled, false));
    }

    private static Spell aBolt(int level, int rangeFt) {
        return new Spell("bolt", BOLT, level, Spell.CastingTime.ACTION, rangeFt, false,
                SpellKind.AttackDamage.of((slot, casterLevel) -> flat(10), DamageType.FIRE));
    }

    /** It asks for a saving throw, half of which are assumed to fail. */
    private static Spell aFlame(int damage) {
        return new Spell("flame", FLAME, 0, Spell.CastingTime.ACTION, 120, false,
                SpellKind.SaveDamage.of(Ability.WIS, (slot, level) -> flat(damage), DamageType.FIRE, SpellKind.OnSuccess.NONE));
    }

    /** What the actor does on its turn, played by the policy with this assumed chance to hit: its attacks and casts, in order. */
    private static List<String> deeds(double assumedHitChance, Combatant actor, Combatant... others) {
        return deeds(log(assumedHitChance, actor, others));
    }

    private static List<String> deeds(Combatant actor, Combatant... others) {
        return deeds(log(0.6, actor, others));
    }

    private static List<String> deeds(EventLog log) {
        List<String> deeds = new ArrayList<>();
        for (CombatEvent event : log.events()) {
            if (event instanceof CombatEvent.Attack attack) {
                deeds.add(attack.weapon() + " at " + attack.target());
            } else if (event instanceof CombatEvent.SpellCast cast) {
                deeds.add(cast.spell());
            }
        }
        return deeds;
    }

    private static EventLog log(double assumedHitChance, Combatant actor, Combatant... others) {
        List<Combatant> all = new ArrayList<>(List.of(actor));
        all.addAll(List.of(others));
        EventLog log = new EventLog();
        TurnPolicy policy = TacticalPolicy.create(new TacticsWeights(2, 1, 0.1, 5, assumedHitChance));
        Encounter e = Encounter.builder(FIELD, all, new LabeledRandom(11))
                .policyFor(c -> c == actor ? policy : TurnPolicy.IDLE).sink(log).build();
        e.rollInitiative();
        e.runRound();
        return log;
    }

    // ---- a stat block's routine ----------------------------------------------------------------

    /** The bow is worth 6 there: a blade of 7 is better, one of 6 is not. At an assumed 0.5 it is worth 5, and 6 is better. */
    @ParameterizedTest
    @CsvSource({"0.6, 7, Blade", "0.6, 6, Bow", "0.5, 6, Blade", "0.5, 5, Bow"})
    void anArcherWithAnEnemyBesideItAttacksWithWhateverIsWorthMoreThere(double assumedHitChance, int bladeDeals, String weapon) {
        Combatant archer = monster(new AttackRoutine(List.of(any(aBow(), aBlade(bladeDeals)))));

        assertThat(deeds(assumedHitChance, archer, hero(NEAR, BESIDE, 100, 5))).containsExactly(weapon + " at near");
    }

    @Test
    void anArcherWithNobodyBesideItShoots() {
        assertThat(deeds(monster(new AttackRoutine(List.of(any(aBow(), aBlade(9))))), hero(FAR, OFF, 100, 5))).containsExactly("Bow at far");
    }

    /** An enemy that cannot act or cannot see hinders no shot. */
    @ParameterizedTest
    @EnumSource(value = Condition.class, names = {"BLINDED", "INCAPACITATED", "STUNNED"})
    void anArcherBesideAnEnemyThatDoesNotWatchShoots(Condition condition) {
        Combatant hero = hero(NEAR, BESIDE, 100, 5);
        hero.addCondition(condition);

        assertThat(deeds(monster(new AttackRoutine(List.of(any(aBow(), aBlade(9))))), hero)).containsExactly("Bow at near");
    }

    /** Of two routines the one that is worth more there, though the other is the stronger. */
    @ParameterizedTest
    @CsvSource({"6, Blade", "10, Bow"})
    void ofTwoRoutinesItTakesTheOneThatIsWorthMoreThere(int x, String weapon) {
        AttackRoutine shots = new AttackRoutine(List.of(any(aBow()), any(aBow())));
        AttackRoutine cuts = new AttackRoutine(List.of(any(aBlade(7)), any(aBlade(7))));

        assertThat(deeds(monster(shots, cuts), hero("hero", x, 100, 5))).containsExactly(weapon + " at hero", weapon + " at hero");
    }

    /** The blade drops the hero beside it. The next is in its reach of 10 ft too, but nobody hinders a shot any more. */
    @Test
    void theNextAttackIsWeighedAnewWhenTheEnemyBesideItHasDropped() {
        AttackRoutine.Slot either = any(aBow(), aBlade(9, 10));

        assertThat(deeds(monster(new AttackRoutine(List.of(either, either))), hero(NEAR, BESIDE, 5, 30), hero(FAR, 7, 100, 1)))
                .containsExactly("Blade at near", "Bow at far");
    }

    /** Under a limit of either an action or a Bonus Action it chooses in the same way. */
    @Test
    void anArcherWithOneOfTheTwoWeighsItAsWell() {
        Combatant archer = monster(new AttackRoutine(List.of(any(aBow(), aBlade(9)))));
        archer.applyEffect(EffectSpec.of("dretch", "Fetid Cloud", Ending.OPEN).limiting(Limits.NONE.withActionOrBonus()));

        assertThat(deeds(archer, hero(NEAR, BESIDE, 100, 5))).containsExactly("Blade at near");
    }

    /** The dangerous hero is out of the blade's reach: it is shot at all the same, and nobody walks up to it with the blade. */
    @Test
    void whomItAttacksAndWhereItStandsDoNotChange() {
        EventLog log = log(0.6, monster(new AttackRoutine(List.of(any(aBow(), aBlade(9))))), hero(NEAR, BESIDE, 100, 1), hero(FAR, OFF, 100, 40));

        assertThat(deeds(log)).containsExactly("Bow at far");
        assertThat(log.of(CombatEvent.Move.class)).isEmpty();
    }

    // ---- heroes, and what is not weighed -------------------------------------------------------

    private static Combatant monster(String id, int x, int hp, AttackProfile attack) {
        return new Combatant(spec(id, Side.ENEMY, at(x), hp).attacks(List.of(attack)).build());
    }

    /** A hero weighs it as a monster does, its weapons and its cantrips. */
    @ParameterizedTest
    @CsvSource({"6, Blade at ogre, Blade at ogre", "10, Bow at ogre, Bolt"})
    void aHeroWeighsItToo(int x, String ofTwoWeapons, String ofABladeAndACantrip) {
        Combatant ranger = new Combatant(spec(ACTOR, Side.PARTY, at(5), 100).attacks(List.of(aBow(), aBlade(9))).build());
        Combatant wizard = new Combatant(spec(ACTOR, Side.PARTY, at(5), 100).attacks(List.of(aBlade(9)))
                .spellcasting(new SpellcastingSpec(Ability.INT, List.of(), List.of(aBolt(0, 120)), List.of(), false)).build());

        assertThat(deeds(ranger, monster("ogre", x, 100, aBlade(5)))).containsExactly(ofTwoWeapons);
        assertThat(deeds(wizard, monster("ogre", x, 100, aBlade(5)))).containsExactly(ofABladeAndACantrip);
    }

    /** The archer beside the hero shoots at Disadvantage and is the greater threat all the same: 10 against a blade of 8, not 6. */
    @Test
    void howDangerousAnArcherIsDoesNotHangOnWhoStandsBesideIt() {
        Combatant hero = new Combatant(spec(ACTOR, Side.PARTY, at(5), 100).attacks(List.of(aBlade(9))).build());

        assertThat(deeds(hero, monster("swordsman", 6, 100, aBlade(8)), monster("archer", 4, 100, aBow()))).containsExactly("Blade at archer");
    }

    /** It is expected to deal 6 with its bow, enough for the far one's last 6 Hit Points, though a shot at Disadvantage is worth 3.6. */
    @ParameterizedTest
    @CsvSource({"6, Bow at far", "7, Bow at near"})
    void whomItCanFinishDoesNotHangOnWhoStandsBesideIt(int hp, String deed) {
        Combatant hero = new Combatant(spec(ACTOR, Side.PARTY, at(5), 100).attacks(List.of(aBow())).build());

        assertThat(deeds(hero, monster(NEAR, 6, 100, aBlade(20)), monster(FAR, 10, hp, aBlade(1)))).containsExactly(deed);
    }

    /** A strike at it on its way takes the last of the beast's Hit Points, and the druid that arrives has the mace in hand. */
    @ParameterizedTest
    @CsvSource({"1, Blade at far", "2, Bite at far"})
    void aDruidWhoseBeastFormEndsOnTheWayStrikesWithItsOwnWeapon(int beastHp, String deed) {
        Combatant druid = new Combatant(spec(ACTOR, Side.PARTY, at(5), 100).attacks(List.of(aBlade(5))).build());
        druid.grantTempHp(beastHp);
        druid.enterForm(new ActiveForm(1, AttackProfile.builder("Bite", AttackKind.MELEE, 20, flat(12), DamageType.PIERCING).reachFt(5).build()));
        Combatant guard = monster("guard", 4, 100, aBlade(1));
        // the far one is the one worth attacking: it is nearly dead
        Combatant wounded = monster(FAR, 9, 100, aBlade(30));
        wounded.takeDamage(97);

        EventLog log = log(0.6, druid, guard, wounded);

        assertThat(log.of(CombatEvent.Opportunity.class)).extracting(CombatEvent.Opportunity::damage).containsExactly(1);
        assertThat(deeds(log)).containsExactly(deed);
    }

    // ---- weapons and spells --------------------------------------------------------------------

    @ParameterizedTest
    @CsvSource({"6, 7, Blade", "6, 5, Bow", "10, 9, Bow"})
    void ofItsWeaponsACreatureWithoutARoutineTakesTheOneThatIsWorthMoreThere(int x, int bladeDeals, String weapon) {
        Combatant archer = new Combatant(spec(ACTOR, Side.ENEMY, at(5), 100).attacks(List.of(aBow(), aBlade(bladeDeals))).build());

        assertThat(deeds(archer, hero("hero", x, 100, 5))).containsExactly(weapon + " at hero");
    }

    /**
     * The dangerous hero is out of the blade's reach. A creature without a routine shoots past the one beside it only when a
     * shot at Disadvantage is worth more than its blade: 6 against 5, and not against 7. (One with a routine shoots past it
     * either way: {@link #whomItAttacksAndWhereItStandsDoNotChange}.)
     */
    @ParameterizedTest
    @CsvSource({"5, Bow at far", "6, Bow at far", "7, Blade at near"})
    void aCreatureWithoutARoutineStrikesTheEnemyBesideItWhenItsBladeIsWorthMore(int bladeDeals, String deed) {
        Combatant archer = new Combatant(spec(ACTOR, Side.ENEMY, at(5), 100).attacks(List.of(aBow(), aBlade(bladeDeals))).build());

        assertThat(deeds(archer, hero(NEAR, BESIDE, 100, 1), hero(FAR, OFF, 100, 40))).containsExactly(deed);
    }

    /** Whoever has aimed attacks with the weapon that is worth more from there against the enemy it has aimed at. */
    @ParameterizedTest
    @CsvSource({"1, Blade at near", "40, Bow at far"})
    void aRogueThatHasAimedAttacksWithTheWeaponThatIsWorthMoreThere(int farOneDeals, String deed) {
        Combatant rogue = new Combatant(spec(ACTOR, Side.ENEMY, at(5), 100).attacks(List.of(aBow(), aBlade(9)))
                .features(List.of(SteadyAimFeature::new)).build());

        EventLog log = log(0.6, rogue, hero(NEAR, BESIDE, 100, 5), hero(FAR, OFF, 100, farOneDeals));

        assertThat(log.of(CombatEvent.AbilityUse.class)).hasSize(1);
        assertThat(deeds(log)).containsExactly(deed);
    }

    /** A bow against the Flame, which is worth 4: 6 with nobody beside it, and 3.6 there, whether or not a routine has the shot. */
    @ParameterizedTest
    @CsvSource({"6, false, Flame", "10, false, Bow at hero", "6, true, Flame", "10, true, Bow at hero"})
    void aShotIsWorthLessThereThanASpellThatAsksForASavingThrow(int x, boolean routine, String deed) {
        CombatantSpec.Builder archer = casterSpec(List.of(aBow()), aFlame(8));
        if (routine) {
            archer.routines(List.of(new AttackRoutine(List.of(any(aBow())))));
        }

        assertThat(deeds(new Combatant(archer.build()), hero("hero", x, 100, 5))).containsExactly(deed);
    }

    /** A cantrip with an attack roll against the blade: 10 at Disadvantage against 7, and 10 against 7 with nobody beside it. */
    @ParameterizedTest
    @CsvSource({"6, 7, Blade at hero", "6, 5, Bolt", "10, 7, Bolt"})
    void aCantripWithAnAttackRollIsWorthLessThereThanTheBlade(int x, int bladeDeals, String deed) {
        assertThat(deeds(caster(List.of(aBlade(bladeDeals)), aBolt(0, 120)), hero("hero", x, 100, 5))).containsExactly(deed);
    }

    /** Half the saves against the Flame are assumed to fail: 4 of its 8, against 6 of the Bolt and 3.6 of it at Disadvantage. */
    @ParameterizedTest
    @CsvSource({"6, Flame", "10, Bolt"})
    void aSpellThatAsksForASavingThrowIsWorthWhatItAlwaysIs(int x, String spell) {
        assertThat(deeds(caster(List.of(), aBolt(0, 120), aFlame(8)), hero("hero", x, 100, 5))).containsExactly(spell);
    }

    /**
     * A levelled spell is worth what it always is: 6 less 1.5 for its slot, against 4 of the Flame or a blade of 7, which is
     * expected to deal 4.2. At Disadvantage it would be 2.1.
     */
    @ParameterizedTest
    @ValueSource(ints = {BESIDE, OFF})
    void aLevelledSpellWithAnAttackRollIsWorthWhatItAlwaysIs(int x) {
        assertThat(deeds(caster(List.of(), aBolt(1, 120), aFlame(8)), hero("hero", x, 100, 5))).containsExactly(BOLT);
        assertThat(deeds(caster(List.of(aBlade(7)), aBolt(1, 120)), hero("hero", x, 100, 5))).containsExactly(BOLT);
    }

    /**
     * A cleric of level 5 spends its slot on a Guiding Bolt (8.4 less 1.5 for the slot) and not its action on a Sacred Flame
     * (4.5), wherever the enemy stands. Without a slot it has two cantrips: at a distance the Starry Wisp is worth 5.4, and
     * beside an enemy 3.24.
     */
    @ParameterizedTest
    @CsvSource({"6, 1, Guiding Bolt", "10, 1, Guiding Bolt", "6, 0, Sacred Flame", "10, 0, Starry Wisp"})
    void aClericBesideAnEnemyStillSpendsItsSlotButWeighsItsCantrips(int x, int slots, String spell) {
        Combatant cleric = new Combatant(spec(ACTOR, Side.ENEMY, at(5), 100)
                .spellcasting(new SpellcastingSpec(Ability.WIS, List.of(new SpellcastingSpec.Slot(1, slots)),
                        List.of(SpellCatalog.SACRED_FLAME, SpellCatalog.STARRY_WISP), List.of(SpellCatalog.GUIDING_BOLT), false))
                .build());

        assertThat(deeds(cleric, hero("hero", x, 100, 5))).containsExactly(spell);
    }

    /**
     * It means to hold the giant, which is out of the Hold's reach this turn. The Hold takes no hold of the hero beside it, so it
     * falls back on what does something to that one, by the same measure: a blade of 7 rather than the Bolt.
     */
    @ParameterizedTest
    @CsvSource({"7, Blade at near", "5, Bolt"})
    void theFallBackWeighsItAsWell(int bladeDeals, String deed) {
        assertThat(fallingBack(aBlade(bladeDeals), aBolt(0, 30))).containsExactly(deed);
    }

    /** A levelled Bolt keeps its worth in the fallback as well: 4.5 against 4.2 of the blade. */
    @Test
    void theFallBackKeepsTheWorthOfALevelledSpell() {
        assertThat(fallingBack(aBlade(7), aBolt(1, 30))).containsExactly(BOLT);
    }

    /** And so with a bow, 3.6 against 4 of the Flame. */
    @Test
    void theFallBackWeighsAShotAsWell() {
        assertThat(fallingBack(aBow(), aFlame(8))).containsExactly(FLAME);
    }

    private static List<String> fallingBack(AttackProfile weapon, Spell cantrip) {
        Spell hold = new Spell("hold", "Hold", 0, Spell.CastingTime.ACTION, 5, false,
                new SpellKind.Control(Ability.WIS, Condition.PARALYZED, 10, true, null, "giant"));
        Combatant giant = new Combatant(spec(FAR, Side.PARTY, at(25), 100).attacks(List.of(aBlade(60))).creatureType("giant").build());
        return deeds(caster(List.of(weapon), cantrip, hold), hero(NEAR, BESIDE, 100, 1), giant);
    }
}
