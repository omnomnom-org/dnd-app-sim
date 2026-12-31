package org.omnomnom.dnd.sim.domain.ai;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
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
import org.omnomnom.dnd.sim.domain.combat.SpellMark;
import org.omnomnom.dnd.sim.domain.combat.TurnPolicy;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.event.EventLog;
import org.omnomnom.dnd.sim.domain.combat.spell.Spell;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellKind;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellcastingSpec;
import org.omnomnom.dnd.sim.domain.content.feature.ColossusSlayerFeature;
import org.omnomnom.dnd.sim.domain.content.feature.DivineSmiteFeature;
import org.omnomnom.dnd.sim.domain.content.feature.FrenzyFeature;
import org.omnomnom.dnd.sim.domain.content.feature.MartialArtsFeature;
import org.omnomnom.dnd.sim.domain.content.feature.RageFeature;
import org.omnomnom.dnd.sim.domain.content.feature.RecklessAttackFeature;
import org.omnomnom.dnd.sim.domain.content.feature.SneakAttackFeature;
import org.omnomnom.dnd.sim.domain.content.feature.SteadyAimFeature;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterCatalog;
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
import org.omnomnom.dnd.sim.domain.opt.genome.Genomes;
import org.omnomnom.dnd.sim.domain.opt.genome.MartialCatalog;
import org.omnomnom.dnd.sim.domain.rng.LabeledRandom;
import org.omnomnom.dnd.sim.testsupport.HalfSaves;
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
    private static final String MONK = "monk";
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
                .policyFor(c -> c == actor ? HalfSaves.told(TacticalPolicy.DEFAULT) : TurnPolicy.IDLE).sink(log).build();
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

    /** Whoever asks, a turn is spent on nobody in particular: it is not worth less for the armor of the one that asks. */
    @Test
    void theArmorOfTheOneThatAsksDoesNotCount() {
        Combatant armored = new Combatant(CombatantSpec.builder("armored", "armored", Side.ENEMY, LEVEL, AbilityScores.allTens(), AC + 8, 100).build());

        assertThat(TacticalPolicy.worthOfATurn(new Combatant(barbarian(Side.PARTY, 5, 5, 1).build()), armored))
                .isCloseTo(2 * 0.6 * (10 + RAGE) + 0.84 * 7, within(CLOSE));
    }

    private static CombatantSpec.Builder monk(Side side, int x, int y, int focus, AttackProfile... attacks) {
        return creature(MONK, side, x, y).attacks(List.of(attacks)).features(List.of(() -> new MartialArtsFeature(2)))
                .resources(List.of(ResourceSpec.longRest(ResourceIds.FOCUS, focus)));
    }

    /** Beside its one blow a monk strikes twice while it has Focus Points for a Flurry, else once, and that is its Bonus Action. */
    @ParameterizedTest
    @CsvSource({"5, false, 3", "2, false, 3", "1, false, 2", "0, false, 2", "5, true, 1"})
    void theStrikesOfAMonkCountBesideItsAttack(int focus, boolean oneOfActionAndBonusAction, int blows) {
        Combatant monk = new Combatant(monk(Side.PARTY, 5, 5, focus, blow(10)).build());
        if (oneOfActionAndBonusAction) {
            monk.applyEffect(EffectSpec.of(MONSTER, "Fetid Cloud", Ending.OPEN).limiting(Limits.NONE.withActionOrBonus()));
        }

        assertThat(TacticalPolicy.worthOfATurn(monk, ASKER)).isCloseTo(blows * 0.6 * 10, within(CLOSE));
        assertThat(TacticalPolicy.worthOfItsAttacks(monk, ASKER)).as("what there is to hinder").isCloseTo(blows * 0.6 * 10, within(CLOSE));
        assertThat(TacticalPolicy.threatOf(monk)).as("what a Haste has to work with").isEqualTo(10);
    }

    /** A monk whose Bonus Action has gone to something else does not count on them: one blow for 6 does not fell somebody with 15 left. */
    @Test
    void withoutItsBonusActionAMonkHasNoStrikesToCountOn() {
        Combatant monk = new Combatant(monk(Side.PARTY, 6, 5, 5, blow(10)).build());
        Combatant weak = new Combatant(CombatantSpec.builder("weak", "weak", Side.ENEMY, LEVEL, AbilityScores.allTens(), AC, 15).position(new Cell(7, 5)).build());

        assertThat(TacticalPolicy.scoreTarget(monk, true, weak, TacticsWeights.DEFAULT) - TacticalPolicy.scoreTarget(monk, false, weak, TacticsWeights.DEFAULT))
                .isCloseTo(TacticsWeights.DEFAULT.finishBonus(), within(CLOSE));
    }

    /** They count beside a melee weapon only: one that shoots or throws stands where they reach nobody. */
    @ParameterizedTest
    @CsvSource({"12, false", "10, true"})
    void aMonkThatShootsHasNoStrikesToCountOn(int bowDamage, boolean fightsHandToHand) {
        AttackProfile bow = SureBlow.usual(AC, "Bow", AttackKind.RANGED, bowDamage, DamageType.PIERCING).rangeFt(80).build();
        Combatant monk = new Combatant(monk(Side.PARTY, 5, 5, 0, blow(10), bow).build());

        assertThat(TacticalPolicy.worthOfATurn(monk, ASKER)).isCloseTo(0.6 * (fightsHandToHand ? 2 * 10 : bowDamage), within(CLOSE));
    }

    /** Nor is it worth less because the one that asks is immune to the blows: they are for whoever it will attack. */
    @Test
    void anImmunityOfTheOneThatAsksDoesNotCount() {
        Combatant ghost = new Combatant(creature("ghost", Side.ENEMY, 1, 1)
                .damageResponses(Map.of(DamageType.SLASHING, DamageResponse.IMMUNE)).build());

        assertThat(TacticalPolicy.worthOfATurn(fighter(Side.PARTY, 5, 5, 10), ghost)).isCloseTo(12, within(CLOSE));
    }

    /** The slot is seen, and its price is the paladin's affair: 9 for two dice at the chance that its one blow hits. */
    @Test
    void theSmiteOfAnotherIsFearedInFull() {
        Combatant paladin = new Combatant(casting(creature(HERO, Side.PARTY, 5, 5), 1, List.of())
                .attacks(List.of(blow(10))).features(List.of(DivineSmiteFeature::new)).build());
        assertThat(TacticalPolicy.worthOfATurn(paladin, ASKER)).isCloseTo(0.6 * (10 + 9), within(CLOSE));

        assertThat(paladin.spendSlot(1)).isTrue();
        assertThat(TacticalPolicy.worthOfATurn(paladin, ASKER)).isCloseTo(6, within(CLOSE));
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

    private static Combatant weakened(Combatant c) {
        c.applyEffect(EffectSpec.of(MONSTER, "Weakening Breath", Ending.OPEN)
                .limiting(Limits.NONE.withPenalties(new Limits.Penalties(0, null, false, true, Dice.of(1, 6)))));
        return c;
    }

    /** 3.5 off each damage roll: of two blows for 10, of two rays for 5.5, and of the one roll of a Burning Hands for 10.5; and never below nothing. */
    @Test
    void whoeverIsWeakenedIsLessToBeFeared() {
        assertThat(TacticalPolicy.worthOfATurn(weakened(fighter(Side.PARTY, 5, 5, 10)), ASKER)).isCloseTo(2 * 0.6 * 6.5, within(CLOSE));
        assertThat(TacticalPolicy.worthOfATurn(weakened(fighter(Side.PARTY, 5, 5, 3)), ASKER)).isZero();
        assertThat(TacticalPolicy.worthOfATurn(
                weakened(new Combatant(casting(creature(HERO, Side.PARTY, 5, 5), 0, List.of(SpellCatalog.ELDRITCH_BLAST)).build())), ASKER))
                .isCloseTo(2 * 0.6 * 2, within(CLOSE));
        assertThat(TacticalPolicy.worthOfATurn(
                weakened(new Combatant(casting(creature(HERO, Side.PARTY, 5, 5), 1, List.of(), SpellCatalog.BURNING_HANDS).build())), ASKER))
                .isCloseTo(0.75 * 7, within(CLOSE));
    }

    private static AttackProfile.Builder spell(String name, int damage) {
        return SureBlow.usual(AC, name, AttackKind.RANGED, damage, DamageType.ACID).rangeFt(60);
    }

    private static Combatant drakeWith(AttackProfile spell) {
        return new Combatant(creature("drake", Side.ENEMY, 5, 5).attacks(List.of(spell))
                .routines(List.of(new AttackRoutine(List.of(new AttackRoutine.Slot(List.of(spell)))))).build());
    }

    /**
     * An attack that is a spell has more to it than its hit: an arrow for 10 and 4 later splashes for 5 on a miss, a shard for 6 bursts into
     * 8 that half of those it catches avoid, and each of three rays is one. All of it counts once.
     */
    @Test
    void theSpellAttackOfAMonsterCountsWithAllThatItDoes() {
        SpellMark later = SpellMark.at(3).hurtingLater(new ExtraDamage(Dice.of(0, 1, 4), DamageType.ACID));
        AttackProfile arrow = spell("Arrow", 10).casting(new AttackProfile.Casting(later, 1, true, null)).build();
        SaveAction burst = new SaveAction("Shard", SaveAction.Cost.NOTHING, new Area.Sphere(5, 60), Ability.DEX, 15, Dice.of(0, 1, 8), DamageType.COLD,
                List.of(), false, false, new SaveAction.Usage.AtWill(), List.of(), null, SpellMark.at(1));
        AttackProfile shard = spell("Shard", 6).casting(new AttackProfile.Casting(SpellMark.at(1), 1, false, burst)).build();
        AttackProfile rays = spell("Rays", 5).casting(new AttackProfile.Casting(SpellMark.at(2), 3)).build();

        assertThat(TacticalPolicy.worthOfATurn(drakeWith(arrow), ASKER)).isCloseTo(0.6 * 14 + 0.4 * 5, within(CLOSE));
        assertThat(TacticalPolicy.worthOfATurn(drakeWith(shard), ASKER)).isCloseTo(0.6 * 6 + 0.5 * 8, within(CLOSE));
        assertThat(TacticalPolicy.worthOfATurn(drakeWith(rays), ASKER)).isCloseTo(0.6 * 15, within(CLOSE));
        assertThat(TacticalPolicy.worthOfATurn(weakened(drakeWith(rays)), ASKER)).isCloseTo(0.6 * 3 * 1.5, within(CLOSE));
    }

    /** What spoils its attacks spoils what comes with them, and what it would do without an attack roll not. */
    @Test
    void whatIsThereToHinderIsTheAttacksWithAllThatComesOnTop() {
        assertThat(TacticalPolicy.worthOfItsAttacks(new Combatant(barbarian(Side.PARTY, 5, 5, 1).build()), ASKER))
                .isCloseTo(2 * 0.6 * (10 + RAGE) + 0.84 * 7, within(CLOSE));
    }

    /**
     * A breath that hinders Strength for a minute takes two fifths of two turns from half of those it catches: 8.1 of a barbarian that can rage and
     * 4.8 of one that cannot, against a claw for 6.
     */
    @ParameterizedTest
    @CsvSource({"1, 1", "0, 0"})
    void aBreathThatWeakensIsWorthTheRageItHinders(int rages, int breaths) {
        Rider weakens = new Rider(Set.of(), Rider.Until.MINUTE, null, Limits.NONE.withPenalties(new Limits.Penalties(0, null, false, true, null)), null, false);
        SaveAction breath = new SaveAction("Breath", SaveAction.Cost.ACTION, new Area.Emanation(30), Ability.STR, 15, null, null, List.of(),
                false, false, new SaveAction.Usage.AtWill(), List.of(weakens), null, null);
        Combatant beast = new Combatant(creature("beast", Side.ENEMY, 6, 5)
                .attacks(List.of(SureBlow.usual(AC, "Claw", AttackKind.MELEE, 10, DamageType.SLASHING).build())).saveActions(List.of(breath)).build());
        assertThat(turnOf(beast, new Combatant(barbarian(Side.PARTY, 5, 5, rages).build())).of(CombatEvent.AbilityUse.class)).hasSize(breaths);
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
     * The paladin of the reference builds beside a monster and the wizard 50 ft from it, the smites cast and the wizard down to
     * a Fireball from a slot of level 3. With its blade alone the paladin counts for 1.9 at level 10, and for 2.8 with the Radiant
     * Strikes of level 11; the wizard for 3.5, less 1 for the way to it.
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
            spendSlotsAbove(0, paladin);
            Combatant wizard = reference("wizard", catalog, new Cell(16, 5));
            spendSlotsAbove(3, wizard);

            Combatant archer = new Combatant(creature(MONSTER, Side.ENEMY, 6, 5)
                    .attacks(List.of(SureBlow.usual(AC, "Spit", AttackKind.MELEE, 5, DamageType.ACID).reachFt(60).build())).build());

            assertThat(attackedBy(archer, wizard, paladin)).containsExactly(attacked);
        }
    }

    private static void spendSlotsAbove(int slotLevel, Combatant caster) {
        caster.availableSlotLevels().stream().filter(level -> level > slotLevel).toList().forEach(level -> {
            while (caster.slotCount(level) > 0) {
                caster.spendSlot(level);
            }
        });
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

    /** A blow for 10 and two strikes are more than the fighter's two blows for 12; a blow and one strike are less. */
    @ParameterizedTest
    @CsvSource({"5, monk", "1, fighter"})
    void aMonsterGoesForTheMonkThatHasItsFlurry(int focus, String attacked) {
        Combatant monster = new Combatant(creature(MONSTER, Side.ENEMY, 6, 5).attacks(List.of(blow(5))).build());

        assertThat(attackedBy(monster, fighter(Side.PARTY, 5, 5, 12), new Combatant(monk(Side.PARTY, 7, 5, focus, blow(10)).build())))
                .containsExactly(attacked);
    }

    /** A blow and a strike are expected to deal 12, and three 18: enough for the weak one with 15 left. */
    @ParameterizedTest
    @CsvSource({"5, weak", "1, fighter"})
    void aMonkKnowsWhomItsFlurryWillFell(int focus, String attacked) {
        Combatant weak = new Combatant(CombatantSpec.builder("weak", "weak", Side.ENEMY, LEVEL, AbilityScores.allTens(), AC, 15).position(new Cell(7, 5)).build());

        assertThat(turnOf(new Combatant(monk(Side.PARTY, 6, 5, focus, blow(10)).build()), weak, fighter(Side.ENEMY, 5, 5, 10))
                .of(CombatEvent.Attack.class).getFirst().target()).isEqualTo(attacked);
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

    /**
     * A blow for 10 and a smite are expected to deal 11.4, enough for the weak one with 11 left. A paladin that is badly hurt lays its hands
     * on itself first, and with the Bonus Action gone there is no smite: the 6 of the blow fell nobody, so it goes for the dangerous one.
     */
    @ParameterizedTest
    @CsvSource({"0, weak", "80, strong"})
    void aPaladinThatHasLaidOnHandsKnowsWhomItWillNotFell(int lost, String attacked) {
        Combatant weak = new Combatant(CombatantSpec.builder("weak", "weak", Side.ENEMY, LEVEL, AbilityScores.allTens(), AC, 11).position(new Cell(7, 5)).build());
        Combatant strong = new Combatant(creature("strong", Side.ENEMY, 5, 5).attacks(List.of(blow(20))).build());
        Combatant paladin = new Combatant(casting(creature(HERO, Side.PARTY, 6, 5), 1, List.of())
                .attacks(List.of(blow(10))).features(List.of(DivineSmiteFeature::new))
                .resources(List.of(ResourceSpec.longRest(ResourceIds.LAY_ON_HANDS, 5))).build());
        paladin.takeDamage(lost);

        assertThat(attackedBy(paladin, weak, strong)).containsExactly(attacked);
        assertThat(paladin.resourceCount(ResourceIds.LAY_ON_HANDS)).isEqualTo(lost == 0 ? 5 : 0);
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

    /** A Hold is worth one of the hexer's turns less 3 for its slot, so 9, or 13.2 to a cleric that is cursed; its own blow is worth 11.4. */
    @ParameterizedTest
    @CsvSource({"true, Hold Person", "false, Blow"})
    void aHoldIsWorthMoreToTheOneThatIsCursed(boolean cursed, String does) {
        Combatant hexer = new Combatant(casting(creature("hexer", Side.ENEMY, 8, 5), 1, List.of(), SpellCatalog.HEX)
                .attacks(List.of(blow(10))).extraAttacks(1).build());
        Combatant cleric = new Combatant(creature("cleric", Side.PARTY, 5, 5).attacks(List.of(blow(19))).spellcasting(new SpellcastingSpec(
                Ability.INT, List.of(new SpellcastingSpec.Slot(2, 1)), List.of(), List.of(SpellCatalog.HOLD_PERSON), false)).build());
        mark(hexer, cursed ? cleric : new Combatant(creature("another", Side.PARTY, 5, 6).build()));

        assertThat(done(turnOf(cleric, hexer))).startsWith(does);
    }

    private static Combatant beast(int claw) {
        SaveAction roar = new SaveAction("Roar", SaveAction.Cost.ACTION, new Area.Emanation(30), Ability.WIS, 15, null, null, List.of(),
                false, false, new SaveAction.Usage.AtWill(), List.of(Rider.of(Condition.STUNNED, Rider.Until.END_OF_SOURCE_TURN)), null, null);
        return new Combatant(creature("beast", Side.ENEMY, 6, 5)
                .attacks(List.of(SureBlow.usual(AC, "Claw", AttackKind.MELEE, claw, DamageType.SLASHING).build())).saveActions(List.of(roar)).build());
    }

    /**
     * A Roar that stuns half of those it catches for a turn: 10.14 of the 20.28 of a barbarian that can rage, or 6 of its 12, against a
     * claw for 8.4.
     */
    @ParameterizedTest
    @CsvSource({"1, 1", "0, 0"})
    void aRoarIsWorthTheRageItDenies(int rages, int roars) {
        assertThat(turnOf(beast(14), new Combatant(barbarian(Side.PARTY, 5, 5, rages).build())).of(CombatEvent.AbilityUse.class)).hasSize(roars);
    }

    /** 8.1 of the 16.2 of a hexer that has cursed the beast, or 6 of its 12, against a claw for 7.2. */
    @ParameterizedTest
    @CsvSource({"true, 1", "false, 0"})
    void aRoarIsWorthMoreToTheOneThatIsCursed(boolean cursed, int roars) {
        Combatant hexer = new Combatant(casting(creature("hexer", Side.PARTY, 5, 5), 1, List.of(), SpellCatalog.HEX)
                .attacks(List.of(blow(10))).extraAttacks(1).build());
        Combatant beast = beast(12);
        mark(hexer, cursed ? beast : new Combatant(creature("another", Side.ENEMY, 6, 6).build()));

        assertThat(turnOf(beast, hexer).of(CombatEvent.AbilityUse.class)).hasSize(roars);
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

    /**
     * A Fireball at a fighter and at the ranger that sleeps beside it does 42 for a slot of 4.5, and a Fire Bolt 6.6. To wake the ranger
     * costs two of its turns: 24 to a mage that is unhurt, and 31.56 to one that has a Colossus Slayer to fear. The fighter stands in
     * a corner of the field, the ranger a step nearer to its middle, so that no point of the Fireball takes him alone.
     */
    @ParameterizedTest
    @CsvSource({"0, Fireball", "1, Fire Bolt"})
    void aSleeperIsLeftAsleepForWhatItWouldDoToTheOneThatAsks(int lost, String cast) {
        Combatant mage = new Combatant(creature("mage", Side.ENEMY, 15, 5).spellcasting(new SpellcastingSpec(Ability.INT,
                List.of(new SpellcastingSpec.Slot(3, 1)), List.of(SpellCatalog.FIRE_BOLT), List.of(SpellCatalog.FIREBALL), false)).build());
        mage.takeDamage(lost);
        Combatant sleeper = new Combatant(creature("ranger", Side.PARTY, 1, 1).attacks(List.of(blow(10))).extraAttacks(1)
                .features(List.of(ColossusSlayerFeature::new)).build());
        sleeper.applyEffect(EffectSpec.of("mage", "Hypnotic Pattern", new Ending.Rounds(10), Condition.INCAPACITATED)
                .limiting(Limits.NONE.withSpeed(Limits.Speed.ZERO).endingOnDamage()).heldBy("mage"));

        assertThat(done(turnOf(mage, fighter(Side.PARTY, 0, 0, 10), sleeper))).containsExactly(cast);
    }

    /** A Cure Wounds for 9 is more than two rays for 5.5 are expected to do, 6.6, and less than the 10.8 of a warlock that has cursed the cleric. */
    @ParameterizedTest
    @CsvSource({"true, Blow", "false, Cure Wounds"})
    void aHealerFearsTheRaysOfTheOneThatHasCursedIt(boolean cursed, String does) {
        Combatant warlock = new Combatant(casting(creature("warlock", Side.ENEMY, 6, 5), 1, List.of(SpellCatalog.ELDRITCH_BLAST), SpellCatalog.HEX).build());
        Combatant cleric = new Combatant(casting(creature("cleric", Side.PARTY, 5, 5), 1, List.of(), SpellCatalog.CURE_WOUNDS).attacks(List.of(blow(5))).build());
        cleric.takeDamage(70);
        mark(warlock, cursed ? cleric : new Combatant(creature("another", Side.PARTY, 5, 6).build()));

        assertThat(done(turnOf(cleric, warlock))).startsWith(does);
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

        assertThat(done(log)).startsWith(does);
    }

    /**
     * It means to hold a giant that is out of the Hold's reach, and falls back on what does something to the monster beside it: the
     * blow for 3 with its free smite, 7.2, and without one the Fire Bolt, worth 3.96 beside an enemy.
     */
    @ParameterizedTest
    @CsvSource({"1, Blow", "0, Fire Bolt"})
    void theSmiteCountsInWhatItFallsBackOnAsWell(int freeOnes, String does) {
        Spell hold = new Spell("hold", "Hold", 0, Spell.CastingTime.ACTION, 5, false,
                new SpellKind.Control(Ability.WIS, Condition.PARALYZED, 10, true, null, "giant"));
        Combatant paladin = new Combatant(casting(creature(HERO, Side.PARTY, 2, 5), 0, List.of(SpellCatalog.FIRE_BOLT, hold))
                .attacks(List.of(blow(3))).features(List.of(DivineSmiteFeature::new))
                .resources(List.of(ResourceSpec.longRest(ResourceIds.FREE_DIVINE_SMITE, freeOnes))).build());
        Combatant giant = new Combatant(creature("giant", Side.ENEMY, 19, 5).attacks(List.of(blow(60))).creatureType("giant").build());

        assertThat(done(turnOf(paladin, giant, new Combatant(creature(MONSTER, Side.ENEMY, 3, 5).build())))).startsWith(does);
    }

    /** A breath for 22, half of it if the save succeeds, is worth 16.5: less than a barbarian's turn in a Rage, 20.28, and more than 12. */
    @ParameterizedTest
    @CsvSource({"1, 0", "0, 1"})
    void aBreathIsWeighedAgainstTheWholeTurn(int rages, int breaths) {
        SaveAction breath = new SaveAction("Breath", SaveAction.Cost.ACTION, new Area.Cone(15), Ability.DEX, 12, Dice.of(0, 1, 22), DamageType.FIRE,
                List.of(), true, false, new SaveAction.Usage.AtWill(), List.of(), null, null);
        Combatant barbarian = new Combatant(barbarian(Side.PARTY, 5, 5, rages).saveActions(List.of(breath)).build());

        assertThat(turnOf(barbarian, monster()).of(CombatEvent.AbilityUse.class).stream().filter(use -> use.ability().equals("Breath"))).hasSize(breaths);
    }

    /** The spells cast on that turn, or else the weapons used. */
    private static List<String> done(EventLog log) {
        List<String> done = new ArrayList<>(log.of(CombatEvent.SpellCast.class).stream().map(CombatEvent.SpellCast::spell).toList());
        done.addAll(log.of(CombatEvent.Attack.class).stream().map(CombatEvent.Attack::weapon).toList());
        return done;
    }

    /** A blow for 13 is worth 7.8 and two rays for 5.5 are worth 6.6; at whom the warlock has cursed it is 9.9 and 10.8. */
    @ParameterizedTest
    @CsvSource({"true, Eldritch Blast", "false, Blow"})
    void aWarlockCountsItsCurseWithEveryRay(boolean cursed, String does) {
        Combatant warlock = new Combatant(casting(creature(HERO, Side.PARTY, 5, 5), cursed ? 1 : 0, List.of(SpellCatalog.ELDRITCH_BLAST), SpellCatalog.HEX)
                .attacks(List.of(blow(13))).build());
        Combatant target = new Combatant(creature(MONSTER, Side.ENEMY, 8, 5).build());
        if (cursed) {
            mark(warlock, target);
        }

        assertThat(done(turnOf(warlock, target))).startsWith(does);
    }
}
