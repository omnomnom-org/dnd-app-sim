package org.omnomnom.dnd.sim.domain.ai;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.omnomnom.dnd.sim.domain.combat.AttackKind;
import org.omnomnom.dnd.sim.domain.combat.AttackProfile;
import org.omnomnom.dnd.sim.domain.combat.AttackRoutine;
import org.omnomnom.dnd.sim.domain.combat.AttackWhen;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.CombatantSpec;
import org.omnomnom.dnd.sim.domain.combat.EffectSpec;
import org.omnomnom.dnd.sim.domain.combat.Encounter;
import org.omnomnom.dnd.sim.domain.combat.Ending;
import org.omnomnom.dnd.sim.domain.combat.ExtraDamage;
import org.omnomnom.dnd.sim.domain.combat.LegendaryOption;
import org.omnomnom.dnd.sim.domain.combat.Limits;
import org.omnomnom.dnd.sim.domain.combat.ResourceIds;
import org.omnomnom.dnd.sim.domain.combat.ResourceSpec;
import org.omnomnom.dnd.sim.domain.combat.Rider;
import org.omnomnom.dnd.sim.domain.combat.SaveAction;
import org.omnomnom.dnd.sim.domain.combat.SaveAction.Usage;
import org.omnomnom.dnd.sim.domain.combat.TurnPolicy;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.event.EventLog;
import org.omnomnom.dnd.sim.domain.combat.spell.Spell;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellKind;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellcastingSpec;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterTraits;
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
import org.omnomnom.dnd.sim.domain.rng.LabeledRandom;

/**
 * Damage of a type that cannot hurt the target counts nothing when a creature chooses what to do to it: a weapon, a spell
 * or a save action, a hero's or a monster's. And a creature that strikes better at whom it holds takes hold first.
 */
class HarmlessDamagePolicyTest {

    /** Everybody's Armor Class. By what the policy counts {@link SureBlow#usual} hits it six times in ten. */
    private static final int AC = 12;
    private static final Grid FIELD = Grid.open(30, 12);
    private static final Cell HERE = new Cell(5, 5);
    private static final Cell BESIDE = new Cell(6, 5);
    private static final String FIRE_BOLT = "Fire Bolt";
    private static final String FROST = "Ray of Frost";
    private static final String FIREBALL = "Fireball";
    private static final String STAFF = "Staff";
    private static final String HAMMER = "Hammer";
    private static final String GRAB = "Grab";

    /** Each of these goes from the caster's hands, so that it catches the one beside it and not the caster. */
    private static final Spell FLAMES = new Spell("fireball", FIREBALL, 3, Spell.CastingTime.ACTION, 30, false,
            ((SpellKind.SaveDamage) SpellCatalog.FIREBALL.kind()).over(new Area.Cone(30)));
    private static final Spell PATTERN = new Spell("hypnotic-pattern", "Hypnotic Pattern", 3, Spell.CastingTime.ACTION, 30, true,
            new SpellKind.Control(Ability.WIS, Condition.INCAPACITATED, 10, false, new Area.Cone(30), null, Condition.CHARMED).endingOnDamage());

    private static AttackProfile melee(String name, int damage, DamageType type) {
        return SureBlow.usual(AC, name, AttackKind.MELEE, damage, type).reachFt(5).build();
    }

    private static CombatantSpec.Builder spec(String id, Side side, Cell at, AttackProfile... attacks) {
        return CombatantSpec.builder(id, id, side, 5, AbilityScores.allTens(), AC, 1000).position(at).attacks(List.of(attacks));
    }

    private static Combatant foe(String id, Cell at, DamageType... immuneTo) {
        CombatantSpec.Builder foe = spec(id, Side.ENEMY, at);
        for (DamageType type : immuneTo) {
            foe.damageResponses(Map.of(type, DamageResponse.IMMUNE));
        }
        return new Combatant(foe.build());
    }

    private static CombatantSpec.Builder caster(AttackProfile weapon, List<Spell> cantrips, Spell... spells) {
        CombatantSpec.Builder caster = weapon == null ? spec("caster", Side.PARTY, HERE) : spec("caster", Side.PARTY, HERE, weapon);
        return caster.spellcasting(new SpellcastingSpec(Ability.INT, List.of(new SpellcastingSpec.Slot(3, 2)), cantrips, List.of(spells), false));
    }

    /** A round in which {@code active} plays and everybody else stands still. */
    private static EventLog round(Combatant active, Combatant... others) {
        List<Combatant> all = new ArrayList<>(List.of(active));
        all.addAll(List.of(others));
        EventLog log = new EventLog();
        Encounter fight = Encounter.builder(FIELD, all, new LabeledRandom(7))
                .policyFor(c -> c == active ? TacticalPolicy.DEFAULT : TurnPolicy.IDLE).sink(log).build();
        fight.rollInitiative();
        fight.runRound();
        return log;
    }

    /** What {@code active} does in a round in which everybody else stands still: its attacks and spells by name. */
    private static List<String> does(Combatant active, Combatant... others) {
        EventLog log = round(active, others);
        List<String> done = new ArrayList<>();
        for (CombatEvent event : log.events()) {
            if (event instanceof CombatEvent.Attack attack && attack.attacker().equals(active.id())) {
                done.add(attack.weapon());
            } else if (event instanceof CombatEvent.SpellCast cast) {
                done.add(cast.spell());
            } else if (event instanceof CombatEvent.AbilityUse use) {
                done.add(use.ability());
            }
        }
        return done;
    }

    // ---- weapons -----------------------------------------------------------------------------------

    /** The ochre jelly is immune to Slashing damage: the lighter weapon is the better one. */
    @Test
    void aSwordsmanTakesTheWeaponThatHurtsTheTarget() {
        CombatantSpec hero = spec("hero", Side.PARTY, HERE, melee("Sword", 12, DamageType.SLASHING), melee("Spear", 7, DamageType.PIERCING)).build();
        assertThat(does(new Combatant(hero), foe("ogre", BESIDE))).containsExactly("Sword");
        assertThat(does(new Combatant(hero), foe("jelly", BESIDE, DamageType.SLASHING))).containsExactly("Spear");
    }

    /** Of a weapon with two kinds of damage only the part that hurts counts; and one with nothing better swings all the same. */
    @Test
    void eachPartOfAHitIsWeighedByItsOwnType() {
        AttackProfile flaming = SureBlow.usual(AC, "Flaming Sword", AttackKind.MELEE, 5, DamageType.SLASHING).reachFt(5)
                .extraDamage(List.of(new ExtraDamage(Dice.of(0, 1, 10), DamageType.FIRE))).build();
        Combatant salamander = foe("salamander", BESIDE, DamageType.FIRE);
        assertThat(flaming.averageDamageTo(salamander)).isEqualTo(5);
        assertThat(flaming.averageDamageTo(foe("jelly", BESIDE, DamageType.SLASHING))).isEqualTo(10);
        CombatantSpec hero = spec("hero", Side.PARTY, HERE, flaming, melee("Axe", 6, DamageType.SLASHING)).build();
        assertThat(does(new Combatant(hero), salamander)).containsExactly("Axe");
        assertThat(does(new Combatant(hero), foe("ogre", BESIDE))).containsExactly("Flaming Sword");
        CombatantSpec onlyAxe = spec("hero", Side.PARTY, HERE, melee("Axe", 6, DamageType.SLASHING)).build();
        assertThat(does(new Combatant(onlyAxe), foe("jelly", BESIDE, DamageType.SLASHING))).containsExactly("Axe");
    }

    /** A monster's routine: of the attacks it may choose among, the one that hurts whom it attacks. */
    @Test
    void aRoutineIsMadeWithTheAttacksThatHurtTheTarget() {
        AttackProfile bite = melee("Bite", 12, DamageType.POISON);
        AttackProfile claw = melee("Claw", 5, DamageType.SLASHING);
        AttackRoutine.Slot either = new AttackRoutine.Slot(List.of(bite, claw));
        CombatantSpec beast = spec("beast", Side.PARTY, HERE, bite, claw).routines(List.of(new AttackRoutine(List.of(either, either)))).extraAttacks(1).build();
        assertThat(does(new Combatant(beast), foe("ogre", BESIDE))).containsExactly("Bite", "Bite");
        assertThat(does(new Combatant(beast), foe("ghoul", BESIDE, DamageType.POISON))).containsExactly("Claw", "Claw");
    }

    /** Of two routines the one that hurts the target, though the other is the stronger; and at a distance too. */
    @ParameterizedTest
    @ValueSource(ints = {6, 12})
    void ofTwoRoutinesItTakesTheOneThatHurtsTheTarget(int x) {
        AttackProfile spit = SureBlow.usual(AC, "Spit", AttackKind.RANGED, 30, DamageType.POISON).rangeFt(60).build();
        AttackProfile rock = SureBlow.usual(AC, "Rock", AttackKind.RANGED, 4, DamageType.BLUDGEONING).rangeFt(60).build();
        CombatantSpec beast = spec("beast", Side.PARTY, HERE, spit, rock)
                .routines(List.of(routine(spit), routine(rock))).build();
        assertThat(does(new Combatant(beast), foe("ogre", new Cell(x, 5)))).containsExactly("Spit");
        assertThat(does(new Combatant(beast), foe("ghoul", new Cell(x, 5), DamageType.POISON))).containsExactly("Rock");
    }

    private static AttackRoutine routine(AttackProfile attack) {
        return new AttackRoutine(List.of(new AttackRoutine.Slot(List.of(attack))));
    }

    // ---- spells ------------------------------------------------------------------------------------

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void aWizardThrowsFrostAtWhatFireDoesNotHurt(boolean absorbs) {
        CombatantSpec wizard = caster(null, List.of(SpellCatalog.FIRE_BOLT, SpellCatalog.RAY_OF_FROST)).build();
        Combatant proof = absorbs
                ? new Combatant(spec("golem", Side.ENEMY, BESIDE).features(List.of(() -> new MonsterTraits.Absorption(DamageType.FIRE))).build())
                : foe("hound", BESIDE, DamageType.FIRE);
        assertThat(does(new Combatant(wizard), foe("ogre", BESIDE))).containsExactly(FIRE_BOLT);
        assertThat(does(new Combatant(wizard), proof)).containsExactly(FROST);
    }

    /** With nothing but fire it strikes with its staff; without one it does nothing, and feeds nobody. */
    @Test
    void aCasterWithNothingThatHurtsStrikesWithItsWeaponOrDoesNothing() {
        List<Spell> fire = List.of(SpellCatalog.FIRE_BOLT);
        AttackProfile staff = melee(STAFF, 1, DamageType.BLUDGEONING);
        assertThat(does(new Combatant(caster(staff, fire, FLAMES).build()), foe("hound", BESIDE, DamageType.FIRE)))
                .containsExactly(STAFF);
        assertThat(does(new Combatant(caster(null, fire, FLAMES).build()), foe("hound", BESIDE, DamageType.FIRE))).isEmpty();
        assertThat(does(new Combatant(caster(staff, fire, FLAMES).build()), foe("ogre", BESIDE))).containsExactly(FIREBALL);
    }

    /** The same for a cantrip that asks for a save: Sacred Flame, 4.5 Radiant damage on average, and a staff for 1. */
    @Test
    void aClericCallsNoFlameOnWhatItDoesNotHurt() {
        CombatantSpec cleric = caster(melee(STAFF, 1, DamageType.BLUDGEONING), List.of(SpellCatalog.SACRED_FLAME)).build();
        assertThat(does(new Combatant(cleric), foe("ogre", BESIDE))).containsExactly("Sacred Flame");
        assertThat(does(new Combatant(cleric), foe("angel", BESIDE, DamageType.RADIANT))).containsExactly(STAFF);
    }

    /** A Fireball over a crowd is worth what it does to those of them it hurts. */
    @ParameterizedTest
    @CsvSource({"false, Fireball", "true, Ray of Frost"})
    void anAreaCountsOnlyThoseItHurts(boolean theOthersAreProof, String cast) {
        DamageType[] ward = theOthersAreProof ? new DamageType[] {DamageType.FIRE} : new DamageType[0];
        // The nearest is the one attacked. One creature caught is 21 Fire damage on average for a slot of level 3; the
        // ray 9 for none. Two and three in the ball are always worth more than the ray, and nobody hurt never is.
        Combatant wizard = new Combatant(caster(null, List.of(SpellCatalog.RAY_OF_FROST), FLAMES).build());
        assertThat(does(wizard, foe("a", BESIDE, ward), foe("b", new Cell(7, 5), ward), foe("c", new Cell(8, 5), ward))).containsExactly(cast);
    }

    /** Fire does not wake a sleeper that it cannot hurt: the most dangerous of them is no reason to keep the Fireball. */
    @Test
    void anAreaDoesNotWakeThoseItDoesNotHurt() {
        CombatantSpec wizard = caster(null, List.of(SpellCatalog.RAY_OF_FROST), FLAMES).build();
        assertThat(does(new Combatant(wizard), foe("ogre", BESIDE), asleep())).containsExactly(FROST);
        assertThat(does(new Combatant(wizard), foe("ogre", BESIDE), asleep(DamageType.FIRE))).containsExactly(FIREBALL);
    }

    private static Combatant asleep(DamageType... immuneTo) {
        CombatantSpec.Builder giant = spec("giant", Side.ENEMY, new Cell(7, 5), melee("Axe", 100, DamageType.SLASHING));
        for (DamageType type : immuneTo) {
            giant.damageResponses(Map.of(type, DamageResponse.IMMUNE));
        }
        Combatant asleep = new Combatant(giant.build());
        asleep.applyEffect(EffectSpec.of("somebody", "Hypnotic Pattern", new Ending.Rounds(10), Condition.INCAPACITATED)
                .limiting(Limits.NONE.withSpeed(Limits.Speed.ZERO).endingOnDamage()).heldBy("somebody"));
        return asleep;
    }

    /** The first bolt fells the ogre. The second goes at whom it hurts, though the hound is nearer; and at the hound alone not at all. */
    @Test
    void theSecondCantripGoesOnToSomebodyItHurts() {
        ResourceSpec points = ResourceSpec.longRest(ResourceIds.SORCERY, 2);
        CombatantSpec sorcerer = caster(null, List.of(SpellCatalog.FIRE_BOLT)).resources(List.of(points)).build();
        Combatant ogre = foe("ogre", new Cell(12, 5));
        assertThat(fireBoltsAfterAKill(sorcerer, ogre)).isEqualTo(2);
        assertThat(ogre.hp()).isLessThan(1000);
        assertThat(fireBoltsAfterAKill(sorcerer, foe("fiend", new Cell(12, 5), DamageType.FIRE))).isEqualTo(1);
    }

    private static long fireBoltsAfterAKill(CombatantSpec sorcerer, Combatant far) {
        Combatant weak = new Combatant(CombatantSpec.builder("weak", "Weak", Side.ENEMY, 5, AbilityScores.allTens(), 1, 1).position(BESIDE).build());
        return does(new Combatant(sorcerer), weak, foe("hound", new Cell(7, 5), DamageType.FIRE), far).stream().filter(FIRE_BOLT::equals).count();
    }

    /** The first ray fells the one it is aimed at. The other two pass the hound by, which is nearer, for one they hurt. */
    @Test
    void theRaysThatAreLeftGoOnToSomebodyTheyHurt() {
        Spell rays = new Spell("rays", "Rays", 0, Spell.CastingTime.ACTION, 120, false,
                SpellKind.AttackDamage.of((slot, level) -> Dice.of(0, 1, 10), DamageType.FIRE).withRays(3));
        Combatant weak = new Combatant(CombatantSpec.builder("weak", "Weak", Side.ENEMY, 5, AbilityScores.allTens(), 1, 1).position(BESIDE).build());
        Combatant ogre = foe("ogre", new Cell(12, 5));
        assertThat(does(new Combatant(caster(null, List.of(rays)).build()), weak, foe("hound", new Cell(7, 5), DamageType.FIRE), ogre)).containsExactly("Rays");
        assertThat(weak.isConscious()).isFalse();
        assertThat(ogre.hp()).isLessThan(1000);
    }

    /** The second cantrip of a sorcerer is one that hurts, or none. */
    @Test
    void aSorcererQuickensNoFireAtWhatItDoesNotHurt() {
        ResourceSpec points = ResourceSpec.longRest(ResourceIds.SORCERY, 6);
        AttackProfile staff = melee(STAFF, 1, DamageType.BLUDGEONING);
        CombatantSpec fireOnly = caster(staff, List.of(SpellCatalog.FIRE_BOLT)).resources(List.of(points)).build();
        assertThat(does(new Combatant(fireOnly), foe("ogre", BESIDE))).containsExactly(FIRE_BOLT, FIRE_BOLT);
        assertThat(does(new Combatant(fireOnly), foe("hound", BESIDE, DamageType.FIRE))).containsExactly(STAFF);
        CombatantSpec both = caster(staff, List.of(SpellCatalog.FIRE_BOLT, SpellCatalog.RAY_OF_FROST)).resources(List.of(points)).build();
        assertThat(does(new Combatant(both), foe("hound", BESIDE, DamageType.FIRE))).containsExactly(FROST, FROST);
    }

    // ---- magic that cannot reach its target ----------------------------------------------------------

    /** A creature that succeeds on every save that magic forces, and that the attack rolls of spells miss. */
    private static Combatant rakshasa(Cell at) {
        return new Combatant(spec("rakshasa", Side.ENEMY, at).features(List.of(MonsterTraits.GreaterMagicResistance::new)).build());
    }

    /** Neither an attack roll nor a save that leaves nothing on a success: with a staff for 1 it strikes, whatever its slots. */
    @ParameterizedTest
    @CsvSource({"fire-bolt", "sacred-flame", "vicious-mockery", "scorching-ray", "hypnotic-pattern"})
    void whatMagicCannotReachIsStruckWithTheStaff(String spell) {
        Spell one = Stream.of(SpellCatalog.FIRE_BOLT, SpellCatalog.SACRED_FLAME, SpellCatalog.VICIOUS_MOCKERY, SpellCatalog.SCORCHING_RAY,
                PATTERN).filter(s -> s.id().equals(spell)).findFirst().orElseThrow();
        AttackProfile staff = melee(STAFF, 1, DamageType.BLUDGEONING);
        CombatantSpec bard = (one.level() == 0 ? caster(staff, List.of(one)) : caster(staff, List.of(), one)).build();
        // Two of them, both armed: Hypnotic Pattern is no use on the last enemy that can act.
        Combatant ogre = new Combatant(spec("ogre", Side.ENEMY, BESIDE, melee("Club", 30, DamageType.BLUDGEONING)).build());
        assertThat(does(new Combatant(bard), ogre, foe("goblin", new Cell(20, 5)))).containsExactly(one.name());
        assertThat(does(new Combatant(bard), proof("rakshasa", BESIDE), proof("other", new Cell(20, 5)))).containsExactly(STAFF);
    }

    /** One that magic cannot reach, armed like the ogre above. */
    private static Combatant proof(String id, Cell at) {
        return new Combatant(spec(id, Side.ENEMY, at, melee("Claw", 30, DamageType.SLASHING))
                .features(List.of(MonsterTraits.GreaterMagicResistance::new)).build());
    }

    /**
     * A Fireball does half to it: 14 on average, and 21 to anybody else at even odds, less 4.5 for the slot. So it is worth
     * more than a staff for 14 at a chance of 0.6 on either, and more than a staff for 20 only on the ogre.
     */
    @ParameterizedTest
    @CsvSource({"14, Fireball", "20, Staff"})
    void aFireballIsWorthTheHalfThatASuccessLeaves(int staffDamage, String onTheRakshasa) {
        CombatantSpec wizard = caster(melee(STAFF, staffDamage, DamageType.BLUDGEONING), List.of(SpellCatalog.FIRE_BOLT), FLAMES).build();
        assertThat(does(new Combatant(wizard), foe("ogre", BESIDE))).containsExactly(FIREBALL);
        assertThat(does(new Combatant(wizard), rakshasa(BESIDE))).containsExactly(onTheRakshasa);
    }

    /** With nothing that reaches it a caster without a weapon does nothing. */
    @Test
    void noSlotIsSpentOnWhatMagicCannotReach() {
        CombatantSpec wizard = caster(null, List.of(SpellCatalog.FIRE_BOLT), SpellCatalog.SCORCHING_RAY).build();
        assertThat(does(new Combatant(wizard), rakshasa(BESIDE))).isEmpty();
    }

    /** Nor is a second cantrip of the turn paid for that it is sure to save against. */
    @Test
    void aSorcererQuickensNothingAtWhatMagicCannotReach() {
        CombatantSpec sorcerer = caster(melee(STAFF, 1, DamageType.BLUDGEONING), List.of(SpellCatalog.SACRED_FLAME))
                .resources(List.of(ResourceSpec.longRest(ResourceIds.SORCERY, 6))).build();
        assertThat(does(new Combatant(sorcerer), foe("ogre", BESIDE))).containsExactly("Sacred Flame", "Sacred Flame");
        assertThat(does(new Combatant(sorcerer), rakshasa(BESIDE))).containsExactly(STAFF);
    }

    /** The most dangerous enemy cannot be held by magic: the spell goes at the one that can. */
    @Test
    void aSpellThatHoldsGoesAtWhomItCanHold() {
        Combatant bandit = new Combatant(spec("bandit", Side.ENEMY, new Cell(9, 5), melee("Sword", 10, DamageType.SLASHING))
                .saveBonuses(Map.of(Ability.WIS, -50)).build());
        CombatantSpec bard = caster(melee(STAFF, 1, DamageType.BLUDGEONING), List.of(), SpellCatalog.HOLD_PERSON).build();
        assertThat(does(new Combatant(bard), proof("rakshasa", BESIDE), bandit)).containsExactly("Hold Person");
        assertThat(bandit.hasCondition(Condition.PARALYZED)).isTrue();
    }

    // ---- whom it goes at ---------------------------------------------------------------------------

    /**
     * Damage that would finish a creature draws it on, unless that creature is immune to it. Otherwise immunities have no part
     * in the choice: of two that are out of its power it takes the nearer.
     */
    @Test
    void itGoesToFinishOnlyWhomItsWeaponHurts() {
        CombatantSpec swordsman = spec("hero", Side.PARTY, HERE, melee("Sword", 12, DamageType.SLASHING)).build();
        Combatant hero = new Combatant(swordsman);
        assertThat(TacticalPolicy.scoreTarget(hero, true, weak("ogre", BESIDE), TacticsWeights.DEFAULT)
                - TacticalPolicy.scoreTarget(hero, true, weak("jelly", BESIDE, DamageType.SLASHING), TacticsWeights.DEFAULT))
                .isEqualTo(TacticsWeights.DEFAULT.finishBonus());
        Combatant jelly = weak("jelly", BESIDE, DamageType.SLASHING);
        assertThat(attacked(hero, jelly, weak("ogre", new Cell(4, 5)))).containsExactly("ogre");
        assertThat(attacked(new Combatant(swordsman), foe("jelly", BESIDE, DamageType.SLASHING), foe("ogre", new Cell(8, 5)))).containsExactly("jelly");
    }

    private static Combatant weak(String id, Cell at, DamageType... immuneTo) {
        CombatantSpec.Builder weak = CombatantSpec.builder(id, id, Side.ENEMY, 5, AbilityScores.allTens(), AC, 5).position(at);
        for (DamageType type : immuneTo) {
            weak.damageResponses(Map.of(type, DamageResponse.IMMUNE));
        }
        return new Combatant(weak.build());
    }

    private static List<String> attacked(Combatant hero, Combatant... others) {
        return round(hero, others).of(CombatEvent.Attack.class).stream().map(CombatEvent.Attack::target).toList();
    }

    /**
     * It cannot walk, and its touch does not reach the wounded creature it would rather hurt. Its staff reaches only a jelly
     * that no blow hurts, so it is worth nothing there, and less than a poor cantrip at the other.
     */
    @Test
    void whatReachesIsWeighedByWhatItDoesToWhomItReaches() {
        Spell touch = cantrip("Touch", 30, DamageType.BLUDGEONING, 5);
        Spell spark = cantrip("Spark", 2, DamageType.FORCE, 120);
        CombatantSpec witch = caster(melee(STAFF, 6, DamageType.BLUDGEONING), List.of(touch, spark)).speedFt(0).build();
        Combatant wounded = foe("wounded", new Cell(12, 5));
        wounded.takeDamage(900);
        assertThat(does(new Combatant(witch), foe("jelly", BESIDE, DamageType.BLUDGEONING), wounded)).containsExactly("Spark");
    }

    private static Spell cantrip(String name, int damage, DamageType type, int rangeFt) {
        return new Spell(name.toLowerCase(Locale.ROOT), name, 0, Spell.CastingTime.ACTION, rangeFt, false,
                SpellKind.AttackDamage.of((slot, level) -> Dice.of(0, 1, damage), type));
    }

    // ---- save actions and legendary actions ----------------------------------------------------------

    private static SaveAction breath(SaveAction.Cost cost) {
        return new SaveAction("Breath", cost, new Area.Cone(30), Ability.DEX, 15, Dice.of(0, 1, 60), DamageType.FIRE, List.of(), true, false,
                new Usage.AtWill(), List.of(), null, null);
    }

    @Test
    void aBreathThatHurtsNobodyIsNotBreathed() {
        CombatantSpec dragon = spec("dragon", Side.ENEMY, HERE, melee("Claw", 5, DamageType.SLASHING)).saveActions(List.of(breath(SaveAction.Cost.ACTION))).build();
        Combatant plain = new Combatant(spec("hero", Side.PARTY, BESIDE).build());
        Combatant proof = new Combatant(spec("hero", Side.PARTY, BESIDE).damageResponses(Map.of(DamageType.FIRE, DamageResponse.IMMUNE)).build());
        assertThat(does(new Combatant(dragon), plain)).containsExactly("Breath");
        assertThat(does(new Combatant(dragon), proof)).containsExactly("Claw");
    }

    /** At the end of the hero's turn the boss acts: its burst for 60 Fire, unless that hurts nobody; then its claw for 5. */
    @Test
    void aBossTakesTheLegendaryOptionThatHurts() {
        CombatantSpec boss = spec("boss", Side.ENEMY, HERE).legendaryActions(1)
                .legendaryOptions(List.of(
                        LegendaryOption.of(breath(SaveAction.Cost.LEGENDARY), false),
                        new LegendaryOption("Pounce", List.of(melee("Claw", 5, DamageType.SLASHING)), 0, false, null, false)))
                .build();
        assertThat(legendaryOf(boss, new Combatant(spec("hero", Side.PARTY, BESIDE).build()))).isEmpty();
        assertThat(legendaryOf(boss, new Combatant(spec("hero", Side.PARTY, BESIDE)
                .damageResponses(Map.of(DamageType.FIRE, DamageResponse.IMMUNE)).build()))).hasSize(1);
    }

    /** Of two legendary attacks the one that hurts more counts by what it does to this hero. */
    @Test
    void aBossTakesTheLegendaryAttackThatHurts() {
        CombatantSpec boss = spec("boss", Side.ENEMY, HERE).legendaryActions(1).legendaryOptions(List.of(new LegendaryOption("Strike",
                List.of(melee("Stinger", 12, DamageType.POISON), melee("Claw", 5, DamageType.SLASHING)), 0, false, null, false))).build();
        assertThat(legendaryOf(boss, new Combatant(spec("hero", Side.PARTY, BESIDE).build())))
                .extracting(CombatEvent.Legendary::damage).containsExactly(12);
        assertThat(legendaryOf(boss, new Combatant(spec("hero", Side.PARTY, BESIDE)
                .damageResponses(Map.of(DamageType.POISON, DamageResponse.IMMUNE)).build())))
                .extracting(CombatEvent.Legendary::damage).containsExactly(5);
    }

    /** With nothing else to do it keeps its legendary action: a burst that hurts nobody and does nothing else is not used. */
    @Test
    void aBossKeepsALegendaryActionThatHurtsNobody() {
        CombatantSpec boss = spec("boss", Side.ENEMY, HERE).legendaryActions(1)
                .legendaryOptions(List.of(LegendaryOption.of(breath(SaveAction.Cost.LEGENDARY), false))).build();
        assertThat(bossRound(boss, new Combatant(spec("hero", Side.PARTY, BESIDE).build())).of(CombatEvent.AbilityUse.class)).hasSize(1);
        assertThat(bossRound(boss, new Combatant(spec("hero", Side.PARTY, BESIDE)
                .damageResponses(Map.of(DamageType.FIRE, DamageResponse.IMMUNE)).build())).of(CombatEvent.AbilityUse.class)).isEmpty();
    }

    private static List<CombatEvent.Legendary> legendaryOf(CombatantSpec boss, Combatant hero) {
        return bossRound(boss, hero).of(CombatEvent.Legendary.class);
    }

    private static EventLog bossRound(CombatantSpec boss, Combatant hero) {
        EventLog log = new EventLog();
        Encounter fight = Encounter.builder(FIELD, List.of(new Combatant(boss), hero), new LabeledRandom(7)).policyFor(c -> TurnPolicy.IDLE).sink(log).build();
        fight.rollInitiative();
        fight.runRound();
        return log;
    }

    // ---- taking hold first -------------------------------------------------------------------------

    private static final Rider HOLD = new Rider(Set.of(Condition.GRAPPLED), Rider.Until.OPEN, null,
            Limits.NONE.withHold(new Limits.Hold(12, false, 10, 1, null)), null, false);

    private static CombatantSpec bugbear(AttackWhen hammersAdvantage) {
        AttackProfile grab = SureBlow.usual(AC, GRAB, AttackKind.MELEE, 9, DamageType.BLUDGEONING).reachFt(10).onHit(HOLD).build();
        AttackProfile hammer = SureBlow.usual(AC, HAMMER, AttackKind.MELEE, 10, DamageType.BLUDGEONING).reachFt(10)
                .advantageWhen(hammersAdvantage).build();
        return spec("bugbear", Side.ENEMY, HERE, hammer, grab)
                .routines(List.of(new AttackRoutine(List.of(new AttackRoutine.Slot(List.of(hammer, grab)))))).build();
    }

    /** "With Advantage if the target is Grappled by the bugbear": the weaker Grab first, and the hammer on whom it holds. */
    @Test
    void aBugbearGrabsFirstAndThenSwingsItsHammer() {
        Combatant bugbear = new Combatant(bugbear(AttackWhen.TARGET_HELD));
        Combatant hero = new Combatant(spec("hero", Side.PARTY, BESIDE).build());
        assertThat(does(bugbear, hero)).containsExactly(GRAB);
        assertThat(hero.isHeldBy(bugbear)).isTrue();
        assertThat(does(bugbear, hero)).containsExactly(HAMMER);
    }

    /** It has its Advantage already against a hero that it holds in some other way, though the Grab would do something new to it. */
    @Test
    void whomItHoldsInAnotherWayItDoesNotGrab() {
        Combatant bugbear = new Combatant(bugbear(AttackWhen.TARGET_HELD));
        Combatant hero = new Combatant(spec("hero", Side.PARTY, BESIDE).build());
        hero.applyEffect(heldBy("bugbear", "Net", Condition.RESTRAINED));
        assertThat(does(bugbear, hero)).containsExactly(HAMMER);
    }

    /** Grappled by another bugbear, the hero is not Grappled by this one, and gives it no Advantage: it takes hold as well. */
    @Test
    void whomAnotherHoldsItGrabsAllTheSame() {
        Combatant bugbear = new Combatant(bugbear(AttackWhen.TARGET_HELD));
        Combatant hero = new Combatant(spec("hero", Side.PARTY, BESIDE).build());
        Combatant other = new Combatant(spec("other", Side.ENEMY, new Cell(7, 5)).build());
        hero.applyEffect(grabbedBy(other.id()));
        assertThat(does(bugbear, hero, other)).containsExactly(GRAB);
        assertThat(hero.isHeldBy(bugbear)).isTrue();
        assertThat(hero.isHeldBy(other)).isTrue();
        assertThat(does(bugbear, hero, other)).containsExactly(HAMMER);
    }

    /** Its one hand is full: with one hero held, a Grab at another could hold nobody, and the hammer does more. */
    @Test
    void withItsHandFullItSwingsItsHammerAtSomebodyElse() {
        Combatant bugbear = new Combatant(bugbear(AttackWhen.TARGET_HELD));
        Combatant held = new Combatant(spec("held", Side.PARTY, new Cell(7, 5)).build());
        Combatant hero = new Combatant(spec("hero", Side.PARTY, BESIDE).build());
        held.applyEffect(grabbedBy("bugbear"));
        hero.takeDamage(500); // the more wounded of the two is the one it goes for
        assertThat(does(bugbear, hero, held)).containsExactly(HAMMER);
        assertThat(hero.isHeld()).isFalse();
        assertThat(held.isHeldBy(bugbear)).isTrue();
    }

    /** What it holds with something else leaves the hand free for the Grab. */
    @Test
    void whoIsHeldWithSomethingElseTakesNoHand() {
        Combatant bugbear = new Combatant(bugbear(AttackWhen.TARGET_HELD));
        Combatant netted = new Combatant(spec("netted", Side.PARTY, new Cell(7, 5)).build());
        Combatant hero = new Combatant(spec("hero", Side.PARTY, BESIDE).build());
        netted.applyEffect(heldBy("bugbear", "Net", Condition.RESTRAINED));
        hero.takeDamage(500);
        assertThat(does(bugbear, hero, netted)).containsExactly(GRAB);
        assertThat(hero.isHeldBy(bugbear)).isTrue();
    }

    // ---- the same with a Bonus Action --------------------------------------------------------------

    private static final String QUICK_GRAPPLE = "Quick Grapple";
    private static final String JAVELIN = "Javelin";
    private static final String MORNINGSTAR = "Morningstar";

    /** A bugbear stalker: a Javelin of 13, a Morningstar of 12 with Advantage against whom it holds, and a grapple nobody is safe from. */
    private static CombatantSpec stalker(AttackWhen morningstarsAdvantage, Rider... onFail) {
        AttackProfile javelin = SureBlow.usual(AC, JAVELIN, AttackKind.MELEE, 13, DamageType.PIERCING).reachFt(10).build();
        AttackProfile morningstar = SureBlow.usual(AC, MORNINGSTAR, AttackKind.MELEE, 12, DamageType.PIERCING).reachFt(10)
                .advantageWhen(morningstarsAdvantage).build();
        AttackRoutine.Slot either = new AttackRoutine.Slot(List.of(javelin, morningstar));
        return spec("stalker", Side.ENEMY, HERE, javelin, morningstar).routines(List.of(new AttackRoutine(List.of(either, either)))).extraAttacks(1)
                .saveActions(List.of(new SaveAction(QUICK_GRAPPLE, SaveAction.Cost.BONUS_ACTION, new Area.Single(10), Ability.DEX, 60, null, null,
                        List.of(), false, false, new Usage.AtWill(), List.of(onFail), null, null))).build();
    }

    /** It takes hold before it attacks, and the weaker weapon, which now has Advantage, is the better one. */
    @Test
    void aStalkerTakesHoldWithItsBonusActionBeforeItAttacks() {
        Combatant stalker = new Combatant(stalker(AttackWhen.TARGET_HELD, HOLD));
        Combatant hero = new Combatant(spec("hero", Side.PARTY, new Cell(10, 5)).build());
        assertThat(does(stalker, hero)).as("it walks up first").containsExactly(QUICK_GRAPPLE, MORNINGSTAR, MORNINGSTAR);
        assertThat(does(stalker, hero)).as("it holds the hero already").containsExactly(MORNINGSTAR, MORNINGSTAR);
    }

    /** "Either an action or a Bonus Action": it keeps the attacks. */
    @Test
    void aStalkerThatMayDoOnlyOneOfTheTwoAttacks() {
        Combatant stalker = new Combatant(stalker(AttackWhen.TARGET_HELD, HOLD));
        stalker.applyEffect(EffectSpec.of("dretch", "Fetid Cloud", Ending.OPEN).limiting(Limits.NONE.withActionOrBonus()));
        Combatant hero = new Combatant(spec("hero", Side.PARTY, BESIDE).build());
        assertThat(does(stalker, hero)).containsExactly(JAVELIN, JAVELIN);
        assertThat(hero.isHeld()).isFalse();
    }

    /** Nothing is gained by a hold that gives no Advantage, by a save action that does not hold, nor by one at somebody immune to it. */
    @Test
    void aStalkerTakesHoldOnlyForTheAdvantageItGets() {
        Rider slowed = new Rider(Set.of(), Rider.Until.OPEN, null, Limits.NONE.withSpeed(Limits.Speed.ZERO), null, false);
        assertThat(does(new Combatant(stalker(null, HOLD)), new Combatant(spec("hero", Side.PARTY, BESIDE).build()))).containsExactly(JAVELIN, JAVELIN);
        assertThat(does(new Combatant(stalker(AttackWhen.TARGET_HELD, slowed)), new Combatant(spec("hero", Side.PARTY, BESIDE).build())))
                .containsExactly(JAVELIN, JAVELIN);
        Combatant cannotBeHeld = new Combatant(spec("hero", Side.PARTY, BESIDE).conditionImmunities(Set.of(Condition.GRAPPLED)).build());
        assertThat(does(new Combatant(stalker(AttackWhen.TARGET_HELD, HOLD)), cannotBeHeld)).containsExactly(JAVELIN, JAVELIN);
    }

    /** A hold that costs the action would cost it the attacks it is taken for. */
    @Test
    void aStalkerWhoseHoldCostsTheActionAttacks() {
        CombatantSpec quick = stalker(AttackWhen.TARGET_HELD, HOLD);
        SaveAction slow = quick.saveActions().getFirst().at(SaveAction.Cost.ACTION);
        assertThat(does(new Combatant(quick.toBuilder().saveActions(List.of(slow)).build()), new Combatant(spec("hero", Side.PARTY, BESIDE).build())))
                .containsExactly(JAVELIN, JAVELIN);
    }

    /** Its hand is full while it holds one hero: it does not try at a second. */
    @Test
    void aStalkerWithItsHandFullTakesHoldOfNobodyElse() {
        Combatant stalker = new Combatant(stalker(AttackWhen.TARGET_HELD, HOLD));
        Combatant held = new Combatant(spec("held", Side.PARTY, new Cell(7, 5)).build());
        Combatant hero = new Combatant(spec("hero", Side.PARTY, BESIDE).build());
        held.applyEffect(heldBy("stalker", QUICK_GRAPPLE, Condition.GRAPPLED));
        hero.takeDamage(500);
        assertThat(does(stalker, hero, held)).containsExactly(JAVELIN, JAVELIN);
    }

    /** Whom another holds gives it no Advantage: with its own hand full it keeps to the stronger weapon. */
    @Test
    void whomOnlyAnotherHoldsItStrikesAsAnybody() {
        Combatant stalker = new Combatant(stalker(AttackWhen.TARGET_HELD, HOLD));
        Combatant held = new Combatant(spec("held", Side.PARTY, new Cell(7, 5)).build());
        Combatant hero = new Combatant(spec("hero", Side.PARTY, BESIDE).build());
        Combatant other = new Combatant(spec("other", Side.ENEMY, new Cell(6, 6)).build());
        held.applyEffect(heldBy("stalker", QUICK_GRAPPLE, Condition.GRAPPLED));
        hero.applyEffect(grabbedBy(other.id()));
        hero.takeDamage(500);
        assertThat(does(stalker, hero, held, other)).containsExactly(JAVELIN, JAVELIN);
        assertThat(hero.isHeldBy(other)).isTrue();
    }

    /** The hold reaches farther than the weapon that would gain by it, and the creature stands where its stronger one reaches. */
    @Test
    void aHoldIsForAWeaponThatReachesTheTarget() {
        CombatantSpec stalker = stalker(AttackWhen.TARGET_HELD, HOLD);
        AttackProfile javelin = stalker.attacks().getFirst();
        AttackProfile shorter = SureBlow.usual(AC, MORNINGSTAR, AttackKind.MELEE, 12, DamageType.PIERCING).reachFt(5)
                .advantageWhen(AttackWhen.TARGET_HELD).build();
        AttackRoutine.Slot either = new AttackRoutine.Slot(List.of(javelin, shorter));
        CombatantSpec shortArmed = stalker.toBuilder().attacks(List.of(javelin, shorter)).routines(List.of(new AttackRoutine(List.of(either, either)))).build();
        assertThat(does(new Combatant(shortArmed), new Combatant(spec("hero", Side.PARTY, new Cell(7, 5)).build()))).containsExactly(JAVELIN, JAVELIN);
        assertThat(does(new Combatant(shortArmed), new Combatant(spec("hero", Side.PARTY, BESIDE).build())))
                .containsExactly(QUICK_GRAPPLE, MORNINGSTAR, MORNINGSTAR);
    }

    private static EffectSpec grabbedBy(String holder) {
        return heldBy(holder, GRAB, Condition.GRAPPLED);
    }

    private static EffectSpec heldBy(String holder, String with, Condition condition) {
        return EffectSpec.of(holder, with, Ending.OPEN, condition).limiting(Limits.NONE.withHold(new Limits.Hold(12, false, 10, 1, null)));
    }

    /** Whoever cannot be Grappled, or gives no Advantage for it, is struck. */
    @Test
    void itGrabsOnlyForTheAdvantageItGets() {
        assertThat(does(new Combatant(bugbear(null)), new Combatant(spec("hero", Side.PARTY, BESIDE).build()))).containsExactly(HAMMER);
        assertThat(does(new Combatant(bugbear(AttackWhen.FIRST_ROUND)), new Combatant(spec("hero", Side.PARTY, BESIDE).build()))).containsExactly(HAMMER);
        Combatant cannotBeHeld = new Combatant(spec("hero", Side.PARTY, BESIDE).conditionImmunities(Set.of(Condition.GRAPPLED)).build());
        assertThat(does(new Combatant(bugbear(AttackWhen.TARGET_HELD)), cannotBeHeld)).containsExactly(HAMMER);
    }
}
