package org.omnomnom.dnd.sim.domain.ai;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.omnomnom.dnd.sim.adapter.out.content.SqliteContentSource;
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
import org.omnomnom.dnd.sim.domain.combat.Feature;
import org.omnomnom.dnd.sim.domain.combat.FeatureFactory;
import org.omnomnom.dnd.sim.domain.combat.Limits;
import org.omnomnom.dnd.sim.domain.combat.ResourceIds;
import org.omnomnom.dnd.sim.domain.combat.ResourceSpec;
import org.omnomnom.dnd.sim.domain.combat.Rider;
import org.omnomnom.dnd.sim.domain.combat.SaveAction;
import org.omnomnom.dnd.sim.domain.combat.TurnPolicy;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.event.EventLog;
import org.omnomnom.dnd.sim.domain.combat.spell.Spell;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellcastingSpec;
import org.omnomnom.dnd.sim.domain.content.build.SpellCatalog;
import org.omnomnom.dnd.sim.domain.content.feature.DivineSmiteFeature;
import org.omnomnom.dnd.sim.domain.content.feature.FrenzyFeature;
import org.omnomnom.dnd.sim.domain.content.feature.RageFeature;
import org.omnomnom.dnd.sim.domain.content.feature.RecklessAttackFeature;
import org.omnomnom.dnd.sim.domain.content.feature.SneakAttackFeature;
import org.omnomnom.dnd.sim.domain.content.feature.SteadyAimFeature;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterCatalog;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Area;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.grid.Grid;
import org.omnomnom.dnd.sim.domain.opt.genome.Genomes;
import org.omnomnom.dnd.sim.domain.opt.genome.MartialCatalog;
import org.omnomnom.dnd.sim.domain.rng.LabeledRandom;
import org.omnomnom.dnd.sim.testsupport.ReferenceBuilds;

/**
 * What a feature, a mark or an attack's own text adds to a hit counts in what a turn is worth, for whoever asks: whom to attack,
 * whose turn to deny, whom to wake, and what to do with a turn of one's own.
 */
class WhatAHitAddsTest {

    private static final double CLOSE = 1e-12;
    private static final int AC = 12;
    private static final String HERO = "hero";
    private static final String MONSTER = "monster";
    private static final String BARBARIAN = "barbarian";
    private static final String FIGHTER = "fighter";
    private static final int RAGE = 2;
    private static final int LEVEL = 5;

    private static final Combatant ASKER = new Combatant(creature("asker", Side.ENEMY, 1, 1).build());

    private static CombatantSpec.Builder creature(String id, Side side, int x, int y) {
        return CombatantSpec.builder(id, id, side, LEVEL, AbilityScores.of(10, 10, 10, 10, 10, 10), AC, 100).position(new Cell(x, y));
    }

    /** A blow that the policy expects to hit six times in ten, made with Strength. */
    private static AttackProfile blow(int damage) {
        return SureBlow.usual(AC, "Blow", AttackKind.MELEE, damage, DamageType.SLASHING).reachFt(5)
                .wielding(Ability.STR, AttackProfile.Hold.IN_HAND).build();
    }

    private static Combatant fighter(Side side, int x, int y, int damage) {
        return new Combatant(creature(FIGHTER, side, x, y).attacks(List.of(blow(damage))).extraAttacks(1).build());
    }

    private static CombatantSpec.Builder barbarian(Side side, int x, int y, int rages) {
        return creature(BARBARIAN, side, x, y).attacks(List.of(blow(10))).extraAttacks(1)
                .features(List.of(() -> new RageFeature(RAGE, false), RecklessAttackFeature::new, () -> new FrenzyFeature(RAGE)))
                .resources(List.of(ResourceSpec.longRest(ResourceIds.RAGE, rages)));
    }

    private static CombatantSpec.Builder casting(CombatantSpec.Builder spec, int slots, List<Spell> cantrips, Spell... spells) {
        return spec.spellcasting(new SpellcastingSpec(Ability.INT, List.of(new SpellcastingSpec.Slot(1, slots)), cantrips, List.of(spells), false));
    }

    private static EventLog turnOf(Combatant actor, Combatant... others) {
        List<Combatant> all = new ArrayList<>(List.of(actor));
        all.addAll(List.of(others));
        EventLog log = new EventLog();
        Encounter fight = Encounter.builder(Grid.open(20, 12), all, new LabeledRandom(11))
                .policyFor(c -> c == actor ? TacticalPolicy.DEFAULT : TurnPolicy.IDLE).sink(log).build();
        fight.rollInitiative();
        fight.runRound();
        return log;
    }

    private static List<String> attackedBy(Combatant actor, Combatant... others) {
        return turnOf(actor, others).of(CombatEvent.Attack.class).stream().map(CombatEvent.Attack::target).distinct().toList();
    }

    /** One that is struck by {@code caster}'s mark or curse, as if it had been cast on it. */
    private static void mark(Combatant caster, Combatant target) {
        Encounter fight = Encounter.builder(Grid.open(20, 12), List.of(caster, target), new LabeledRandom(1))
                .policyFor(c -> c == caster ? api -> api.castSpell(SpellCatalog.HEX, target) : TurnPolicy.IDLE).build();
        fight.rollInitiative();
        fight.runRound();
        assertThat(caster.markedTarget()).isEqualTo(target.id());
    }

    // ---- the measure ---------------------------------------------------------------------------

    /**
     * Two blows for 10 that hit six times in ten, 2 more with each in a Rage, and once the 7 of Frenzy if one of the two hits, which
     * is 0.84 of the time. Without a Rage to begin it is the blows alone.
     */
    @Test
    void whatComesOnceATurnCountsAtTheChanceThatOneBlowHits() {
        assertThat(TacticalPolicy.worthOfATurn(new Combatant(barbarian(Side.PARTY, 5, 5, 1).build()), ASKER))
                .isCloseTo(2 * 0.6 * (10 + RAGE) + 0.84 * 7, within(CLOSE));
        assertThat(TacticalPolicy.worthOfATurn(new Combatant(barbarian(Side.PARTY, 5, 5, 0).build()), ASKER)).isCloseTo(12, within(CLOSE));
    }

    /** In a routine it comes with the first hit of an attack that it is for: the second and the third here, not the club. */
    @Test
    void inARoutineItComesWithTheAttacksThatItIsFor() {
        AttackProfile rapier = SureBlow.usual(AC, "Rapier", AttackKind.MELEE, 10, DamageType.PIERCING).finesse(true).build();
        AttackProfile club = SureBlow.usual(AC, "Club", AttackKind.MELEE, 10, DamageType.BLUDGEONING).build();
        List<AttackRoutine.Slot> slots = List.of(new AttackRoutine.Slot(List.of(club)), new AttackRoutine.Slot(List.of(rapier)), new AttackRoutine.Slot(List.of(rapier)));
        Combatant assassin = new Combatant(creature("assassin", Side.PARTY, 5, 5).attacks(List.of(rapier, club))
                .routines(List.of(new AttackRoutine(slots))).features(List.of(() -> new SneakAttackFeature(2), SteadyAimFeature::new)).build());

        assertThat(TacticalPolicy.worthOfATurn(assassin, ASKER)).isCloseTo(3 * 6 + 0.84 * 7, within(CLOSE));
    }

    /** What a Haste or a Bless has to work with is the blows by themselves: it does not say at whom they will go. */
    @Test
    void whatABuffWorksWithIsTheBlowsAlone() {
        assertThat(TacticalPolicy.threatOf(new Combatant(barbarian(Side.PARTY, 5, 5, 1).build()))).isEqualTo(20);
    }

    /** Two rays for 5.5 each carry a Hex twice, a blow for 12 once; and it is there for the one that is cursed only. */
    @Test
    void aMarkIsToBeFearedByWhoeverBearsIt() {
        Combatant warlock = new Combatant(casting(creature(HERO, Side.PARTY, 5, 5), 1, List.of(SpellCatalog.ELDRITCH_BLAST), SpellCatalog.HEX).build());
        Combatant cursed = new Combatant(creature("cursed", Side.ENEMY, 6, 5).build());
        assertThat(TacticalPolicy.worthOfATurn(warlock, cursed)).isCloseTo(2 * 5.5 * 0.6, within(CLOSE));

        mark(warlock, cursed);

        assertThat(TacticalPolicy.worthOfATurn(warlock, cursed)).isCloseTo(2 * (5.5 + 3.5) * 0.6, within(CLOSE));
        assertThat(TacticalPolicy.worthOfATurn(warlock, ASKER)).isCloseTo(2 * 5.5 * 0.6, within(CLOSE));
    }

    // ---- whom a monster attacks ----------------------------------------------------------------

    private static Combatant monster() {
        return new Combatant(creature(MONSTER, Side.ENEMY, 6, 5).attacks(List.of(blow(5))).build());
    }

    /** A fighter with two blows for 13 is worth more than a barbarian with two for 10, until that one rages. */
    @ParameterizedTest
    @CsvSource({"1, barbarian", "0, fighter"})
    void aMonsterGoesForTheBarbarianThatCanRage(int rages, String attacked) {
        assertThat(attackedBy(monster(), fighter(Side.PARTY, 7, 5, 13), new Combatant(barbarian(Side.PARTY, 5, 5, rages).build()))).containsExactly(attacked);
    }

    /** The one that an archer has marked goes for it, and another of its side does not. */
    @ParameterizedTest
    @CsvSource({"true, hexer", "false, fighter"})
    void aMonsterGoesForWhoeverHasMarkedIt(boolean marked, String attacked) {
        Combatant hexer = new Combatant(casting(creature("hexer", Side.PARTY, 5, 5), 1, List.of(), SpellCatalog.HEX)
                .attacks(List.of(blow(10))).extraAttacks(1).build());
        Combatant monster = monster();
        mark(hexer, marked ? monster : new Combatant(creature("another", Side.ENEMY, 6, 6).build()));

        assertThat(attackedBy(monster, fighter(Side.PARTY, 7, 5, 12), hexer)).containsExactly(attacked);
    }

    /**
     * The paladin of the reference builds beside a monster and the wizard 20 ft behind it, their smites cast and the wizard's slots all
     * there. With its blade alone the paladin is worth 1.9 of the wizard's 3 at level 10, and 2.8 with the Radiant Strikes of level
     * 11; the way to the wizard costs 0.4.
     */
    @ParameterizedTest
    @CsvSource({"10, wizard", "11, paladin"})
    void aMonsterTurnsFromTheWizardToThePaladinAtLevelEleven(int level, String attacked) {
        try (SqliteContentSource source = SqliteContentSource.open()) {
            MartialCatalog catalog = MartialCatalog.load(source, MonsterCatalog.load(source), level);
            Combatant paladin = reference("paladin", catalog, new Cell(7, 5));
            while (paladin.resourceCount(ResourceIds.FREE_DIVINE_SMITE) > 0) {
                paladin.spendResource(ResourceIds.FREE_DIVINE_SMITE, 1);
            }
            paladin.availableSlotLevels().forEach(slot -> {
                while (paladin.slotCount(slot) > 0) {
                    paladin.spendSlot(slot);
                }
            });

            Combatant archer = new Combatant(creature(MONSTER, Side.ENEMY, 6, 5)
                    .attacks(List.of(SureBlow.usual(AC, "Spit", AttackKind.MELEE, 5, DamageType.ACID).reachFt(30).build())).build());

            assertThat(attackedBy(archer, reference("wizard", catalog, new Cell(11, 5)), paladin)).containsExactly(attacked);
        }
    }

    private static Combatant reference(String name, MartialCatalog catalog, Cell at) {
        ReferenceBuilds.Build build = ReferenceBuilds.ALL.stream().filter(b -> b.name().equals(name)).findFirst().orElseThrow();
        Combatant hero = Genomes.build(Genomes.repair(build.genome(), catalog), catalog, name);
        hero.setPosition(at);
        return hero;
    }

    // ---- whom a hero attacks -------------------------------------------------------------------

    /** The beak deals the Bloodied 20 in the place of 10: a hero that has lost half its Hit Points goes for the hawk, not for the wolf. */
    @ParameterizedTest
    @CsvSource({"49, wolf", "50, hawk"})
    void aBloodiedHeroGoesForTheHawkThatSmellsBlood(int lost, String attacked) {
        AttackProfile beak = SureBlow.usual(AC, "Beak", AttackKind.MELEE, 10, DamageType.PIERCING)
                .conditionalDamage(List.of(new AttackProfile.Conditional(new ExtraDamage(Dice.of(0, 1, 20), DamageType.PIERCING), AttackWhen.TARGET_BLOODIED, true)))
                .build();
        Combatant hawk = new Combatant(creature("hawk", Side.ENEMY, 7, 5).attacks(List.of(beak)).build());
        Combatant wolf = new Combatant(creature("wolf", Side.ENEMY, 5, 5).attacks(List.of(blow(15))).build());
        Combatant hero = new Combatant(creature(HERO, Side.PARTY, 6, 5).attacks(List.of(blow(5))).build());
        hero.takeDamage(lost);

        assertThat(attackedBy(hero, hawk, wolf)).containsExactly(attacked);
    }

    /** Two blows with the bonus and Frenzy are expected to deal 20.28: enough for the ogre with 20 left, and 12 is not. */
    @ParameterizedTest
    @CsvSource({"1, weak", "0, strong"})
    void aBarbarianKnowsWhomItsRageWillFell(int rages, String attacked) {
        Combatant weak = new Combatant(CombatantSpec.builder("weak", "weak", Side.ENEMY, LEVEL, AbilityScores.allTens(), AC, 20).position(new Cell(7, 5)).build());
        Combatant strong = fighter(Side.ENEMY, 5, 5, 10);

        assertThat(turnOf(new Combatant(barbarian(Side.PARTY, 6, 5, rages).build()), weak, strong).of(CombatEvent.Attack.class).getFirst().target())
                .isEqualTo(attacked.equals("weak") ? "weak" : FIGHTER);
    }

    // ---- whose turn to deny, and whom to wake ----------------------------------------------------

    /** Of two that will fail its Hold the cleric takes the one whose turn is worth more: the barbarian's, if it has a Rage. */
    @ParameterizedTest
    @CsvSource({"1, barbarian", "0, fighter"})
    void aHoldGoesToTheBarbarianThatCanRage(int rages, String held) {
        Map<Ability, Integer> neverSaves = Map.of(Ability.WIS, -50);
        Combatant barbarian = new Combatant(barbarian(Side.ENEMY, 9, 4, rages).saveBonuses(neverSaves).build());
        Combatant fighter = new Combatant(creature(FIGHTER, Side.ENEMY, 9, 6).attacks(List.of(blow(13))).extraAttacks(1).saveBonuses(neverSaves).build());

        turnOf(holder(), fighter, barbarian);

        assertThat(List.of(barbarian, fighter)).filteredOn(c -> c.hasCondition(Condition.PARALYZED)).extracting(Combatant::id).containsExactly(held);
    }

    private static Combatant holder() {
        return new Combatant(creature("cleric", Side.PARTY, 5, 5).spellcasting(new SpellcastingSpec(
                Ability.INT, List.of(new SpellcastingSpec.Slot(2, 1)), List.of(), List.of(SpellCatalog.HOLD_PERSON), false)).build());
    }

    /** Whoever has cursed the cleric has its blows for 10 made worth 13.5 to it, and to nobody else. */
    @ParameterizedTest
    @CsvSource({"true, hexer", "false, fighter"})
    void aHoldGoesToWhoeverHasCursedTheCaster(boolean cursed, String held) {
        Map<Ability, Integer> neverSaves = Map.of(Ability.WIS, -50);
        Combatant hexer = new Combatant(casting(creature("hexer", Side.ENEMY, 9, 4), 1, List.of(), SpellCatalog.HEX)
                .attacks(List.of(blow(10))).extraAttacks(1).saveBonuses(neverSaves).build());
        Combatant fighter = new Combatant(creature(FIGHTER, Side.ENEMY, 9, 6).attacks(List.of(blow(12))).extraAttacks(1).saveBonuses(neverSaves).build());
        Combatant cleric = holder();
        mark(hexer, cursed ? cleric : new Combatant(creature("another", Side.PARTY, 5, 6).build()));

        turnOf(cleric, fighter, hexer);

        assertThat(List.of(hexer, fighter)).filteredOn(c -> c.hasCondition(Condition.PARALYZED)).extracting(Combatant::id).containsExactly(held);
    }

    /**
     * A Roar that stuns half of those it catches for a turn: 10.14 of the 20.28 of a barbarian that can rage, or 6 of its 12, against a
     * claw for 8.4.
     */
    @ParameterizedTest
    @CsvSource({"1, 1", "0, 0"})
    void aRoarIsWorthTheRageItDenies(int rages, int roars) {
        SaveAction roar = new SaveAction("Roar", SaveAction.Cost.ACTION, new Area.Emanation(30), Ability.WIS, 15, null, null, List.of(),
                false, false, new SaveAction.Usage.AtWill(), List.of(Rider.of(Condition.STUNNED, Rider.Until.END_OF_SOURCE_TURN)), null);
        AttackProfile claw = SureBlow.usual(AC, "Claw", AttackKind.MELEE, 14, DamageType.SLASHING).build();
        Combatant beast = new Combatant(creature("beast", Side.ENEMY, 6, 5).attacks(List.of(claw)).saveActions(List.of(roar)).build());

        assertThat(turnOf(beast, new Combatant(barbarian(Side.PARTY, 5, 5, rages).build())).of(CombatEvent.AbilityUse.class)).hasSize(roars);
    }

    /** A blow for 25 is worth 15 to the hero, and the sleeper's turn 12, or 20.28 when it can rage. */
    @ParameterizedTest
    @CsvSource({"1, false", "0, true"})
    void theBarbarianThatCanRageIsWorthWaking(int rages, boolean sleepsOn) {
        Combatant sleeper = new Combatant(barbarian(Side.PARTY, 4, 5, rages).build());
        sleeper.applyEffect(EffectSpec.of("mage", "Hypnotic Pattern", new Ending.Rounds(10), Condition.INCAPACITATED)
                .limiting(Limits.NONE.withSpeed(Limits.Speed.ZERO).endingOnDamage().endingOn(Limits.EndedBy.WAKING)).heldBy("mage"));
        Combatant hero = new Combatant(creature(HERO, Side.PARTY, 5, 5).attacks(List.of(blow(25))).build());

        turnOf(hero, sleeper, new Combatant(creature(MONSTER, Side.ENEMY, 6, 5).build()));

        assertThat(sleeper.heldUntilDamaged()).isEqualTo(sleepsOn);
    }

    // ---- what to do with a turn of its own -------------------------------------------------------

    /** Spends the Bonus Action of its owner's turn before anything else. */
    private static final class Busy implements Feature {
        @Override
        public String id() {
            return "busy";
        }

        @Override
        public boolean startAsBonusAction(Combatant self) {
            return true;
        }
    }

    /**
     * A Fire Bolt for 11 is worth 6.6. A blow for 3 is worth 1.8, and 7.2 with a smite that costs nothing; the slot that another takes
     * is priced at 0.9 of that, and a smite that there is no Bonus Action for does not count.
     */
    @ParameterizedTest
    @CsvSource({"3, 1, false, Blow", "3, 0, false, Fire Bolt", "4, 0, false, Blow", "4, 0, true, Fire Bolt", "3, 1, true, Fire Bolt"})
    void aPaladinWeighsItsSmiteWithThePriceOfItsSlot(int damage, int freeOnes, boolean bonusActionSpent, String does) {
        List<FeatureFactory> features = bonusActionSpent ? List.of(Busy::new, DivineSmiteFeature::new) : List.of(DivineSmiteFeature::new);
        Combatant paladin = new Combatant(casting(creature(HERO, Side.PARTY, 5, 5), 1, List.of(SpellCatalog.FIRE_BOLT))
                .attacks(List.of(blow(damage))).features(features)
                .resources(List.of(ResourceSpec.longRest(ResourceIds.FREE_DIVINE_SMITE, freeOnes))).build());
        Combatant target = new Combatant(creature(MONSTER, Side.ENEMY, 8, 5).build());

        EventLog log = turnOf(paladin, target);

        List<String> done = new ArrayList<>(log.of(CombatEvent.SpellCast.class).stream().map(CombatEvent.SpellCast::spell).toList());
        done.addAll(log.of(CombatEvent.Attack.class).stream().map(CombatEvent.Attack::weapon).toList());
        assertThat(done).startsWith(does);
    }
}
