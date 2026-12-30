package org.omnomnom.dnd.sim.domain.combat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;
import java.util.function.Predicate;
import org.junit.jupiter.api.Test;
import org.omnomnom.dnd.sim.domain.combat.SaveAction.Cost;
import org.omnomnom.dnd.sim.domain.combat.SaveAction.Usage;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.event.EventLog;
import org.omnomnom.dnd.sim.domain.combat.spell.BuffSpec;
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
import org.omnomnom.dnd.sim.domain.rng.Rng;

/**
 * Actions that force saving throws for damage (a breath weapon): who they catch, what they deal, what they cost and how
 * they come back. Every creature is built by hand. A save bonus of -50 or +50 decides a saving throw whatever the d20
 * shows, and damage is a flat amount wherever the roll is not what a test is about.
 */
class SaveActionTest {

    private static final String DRAGON = "dragon";
    private static final String BREATH = "Fire Breath";
    private static final String SNORT = "Snort";
    private static final long SEED = 7;
    private static final Cell LAIR = new Cell(5, 5);
    /** Straight east of the dragon and 15 ft away: well inside a 30 ft cone aimed east. */
    private static final Cell EAST = new Cell(8, 5);
    /** Next to the dragon, to its east: in the cone, and in reach of its claw. */
    private static final Cell NEXT_TO_IT = new Cell(6, 5);
    private static final int FAILS = -50;
    private static final int SAVES = 50;
    private static final int FLAT = 21;
    private static final int HERO_HP = 200;

    private static final AttackProfile CLAW =
            AttackProfile.builder("Claw", AttackKind.MELEE, 50, Dice.of(2, 6, 4), DamageType.SLASHING).reachFt(5).build();

    /** A 30 ft cone, a Dexterity save against DC 15, a flat 21 Fire damage, half on a success, at will, an action. */
    private static final SaveAction FIRE_BREATH = new SaveAction(BREATH, Cost.ACTION, new Area.Cone(30), Ability.DEX, 15,
            flat(FLAT), DamageType.FIRE, List.of(), true, false, new Usage.AtWill(), List.of(), null, null);

    private static Dice flat(int amount) {
        return Dice.of(0, 1, amount);
    }

    private static SaveAction named(SaveAction a, String name) {
        return new SaveAction(name, a.cost(), a.area(), a.save(), a.dc(), a.damage(), a.damageType(), a.extraDamage(),
                a.halfOnSuccess(), a.immuneOnSuccess(), a.usage(), List.of(), null, null);
    }

    private static SaveAction costing(SaveAction a, Cost cost) {
        return new SaveAction(a.name(), cost, a.area(), a.save(), a.dc(), a.damage(), a.damageType(), a.extraDamage(),
                a.halfOnSuccess(), a.immuneOnSuccess(), a.usage(), List.of(), null, null);
    }

    private static SaveAction limitedTo(SaveAction a, Usage usage) {
        return new SaveAction(a.name(), a.cost(), a.area(), a.save(), a.dc(), a.damage(), a.damageType(), a.extraDamage(),
                a.halfOnSuccess(), a.immuneOnSuccess(), usage, List.of(), null, null);
    }

    private static SaveAction over(SaveAction a, Area area) {
        return new SaveAction(a.name(), a.cost(), area, a.save(), a.dc(), a.damage(), a.damageType(), a.extraDamage(),
                a.halfOnSuccess(), a.immuneOnSuccess(), a.usage(), List.of(), null, null);
    }

    private static SaveAction against(SaveAction a, int dc) {
        return new SaveAction(a.name(), a.cost(), a.area(), a.save(), dc, a.damage(), a.damageType(), a.extraDamage(),
                a.halfOnSuccess(), a.immuneOnSuccess(), a.usage(), List.of(), null, null);
    }

    private static SaveAction dealing(SaveAction a, Dice damage, DamageType type, ExtraDamage... extra) {
        return new SaveAction(a.name(), a.cost(), a.area(), a.save(), a.dc(), damage, type, List.of(extra),
                a.halfOnSuccess(), a.immuneOnSuccess(), a.usage(), List.of(), null, null);
    }

    private static SaveAction onASuccess(SaveAction a, boolean half, boolean immune) {
        return new SaveAction(a.name(), a.cost(), a.area(), a.save(), a.dc(), a.damage(), a.damageType(), a.extraDamage(),
                half, immune, a.usage(), List.of(), null, null);
    }

    private static CombatantSpec.Builder dragonSpec(String id, SaveAction... actions) {
        return CombatantSpec.builder(id, "Dragon", Side.ENEMY, 10, AbilityScores.of(20, 10, 18, 10, 12, 14), 18, 300)
                .attacks(List.of(CLAW))
                .saveActions(List.of(actions))
                .position(LAIR);
    }

    private static Combatant dragon(SaveAction... actions) {
        return new Combatant(dragonSpec(DRAGON, actions).build());
    }

    private static CombatantSpec.Builder heroSpec(String id, Cell at, int dexSave) {
        return CombatantSpec.builder(id, id, Side.PARTY, 5, AbilityScores.allTens(), 15, HERO_HP)
                .saveBonuses(Map.of(Ability.DEX, dexSave))
                .position(at);
    }

    /** A hero with 200 Hit Points whose Dexterity save bonus is {@code dexSave}. */
    private static Combatant hero(String id, Cell at, int dexSave) {
        return new Combatant(heroSpec(id, at, dexSave).build());
    }

    /** A hero that fails every save and outlasts any fight here. */
    private static Combatant sturdy(String id, Cell at) {
        return new Combatant(heroSpec(id, at, FAILS).maxHp(10_000_000).build());
    }

    private static Encounter encounter(EventLog log, TurnPolicy dragonsTurn, Combatant... all) {
        Encounter e = Encounter.builder(Grid.open(30, 30), List.of(all), new LabeledRandom(SEED))
                .policyFor(c -> c.id().equals(DRAGON) ? dragonsTurn : TurnPolicy.IDLE)
                .sink(log)
                .build();
        e.rollInitiative();
        return e;
    }

    /** A fight of so many rounds in which the creature called "dragon" takes {@code dragonsTurn} and the rest stand still. */
    private static EventLog fight(int rounds, TurnPolicy dragonsTurn, Combatant... all) {
        return fight(rounds, dragonsTurn, () -> { /* nothing is set up by hand */ }, all);
    }

    /**
     * {@link #fight(int, TurnPolicy, Combatant...)} with the creatures rearranged by hand once the fight is built. No
     * fight starts with two creatures on one cell and the engine never puts two there, so a test of what an area does
     * to creatures on one cell starts them apart and moves them together here.
     */
    private static EventLog fight(int rounds, TurnPolicy dragonsTurn, Runnable byHand, Combatant... all) {
        EventLog log = new EventLog();
        Encounter e = encounter(log, dragonsTurn, all);
        byHand.run();
        for (int i = 0; i < rounds; i++) {
            e.runRound();
        }
        return log;
    }

    /** Puts every creature on {@code cell}: see {@link #fight(int, TurnPolicy, Runnable, Combatant...)}. */
    private static Runnable allOn(Cell cell, Combatant... crowd) {
        return () -> List.of(crowd).forEach(c -> c.setPosition(cell));
    }

    private static List<CombatEvent.AbilityUse> uses(EventLog log) {
        return log.of(CombatEvent.AbilityUse.class);
    }

    private static CombatEvent.AbilityUse use(String cost, int targets, int damage) {
        return use(cost, targets, damage, damage);
    }

    /** A use on creatures that had fewer Hit Points left than the damage: together they lost {@code taken}. */
    private static CombatEvent.AbilityUse use(String cost, int targets, int damage, int taken) {
        return new CombatEvent.AbilityUse(DRAGON, BREATH, cost, targets, damage, taken);
    }

    /** The stream the engine names for one of the dragon's rolls, from the fight's seed. */
    private static Rng stream(String label) {
        return new LabeledRandom(SEED).stream(DRAGON + ":" + label);
    }

    private static List<String> ids(List<Combatant> combatants) {
        return combatants.stream().map(Combatant::id).toList();
    }

    // ---- what it costs -------------------------------------------------------------------------

    @Test
    void anActionSaveActionSpendsTheActionAndNoExtraAttackFollows() {
        Combatant dragon = new Combatant(dragonSpec(DRAGON, FIRE_BREATH).extraAttacks(1).build());
        Combatant hero = hero("h0", NEXT_TO_IT, FAILS);
        List<Object> seen = new ArrayList<>();
        EventLog log = fight(1, api -> {
            seen.add(api.useSaveAction(FIRE_BREATH, hero.position()));
            seen.add(api.resources().action());
            seen.add(api.resources().bonus());
            seen.add(api.resources().attacksRemaining());
            // The claw reaches, but the action is gone and a save action leaves no Extra Attack to make it with.
            seen.add(api.attack(hero, CLAW));
        }, dragon, hero);
        assertThat(seen).containsExactly(OptionalInt.of(FLAT), false, true, 0, OptionalInt.empty());
        assertThat(hero.hp()).isEqualTo(HERO_HP - FLAT);
        assertThat(uses(log)).containsExactly(use("action", 1, FLAT));
        assertThat(log.of(CombatEvent.Attack.class)).isEmpty();
    }

    @Test
    void aBonusActionSaveActionSpendsTheBonusActionAndLeavesTheAction() {
        SaveAction snort = costing(FIRE_BREATH, Cost.BONUS_ACTION);
        Combatant dragon = dragon(snort);
        Combatant hero = hero("h0", NEXT_TO_IT, FAILS);
        List<Object> seen = new ArrayList<>();
        EventLog log = fight(1, api -> {
            seen.add(api.useSaveAction(snort, hero.position()));
            seen.add(api.resources().action());
            seen.add(api.resources().bonus());
            seen.add(api.useSaveAction(snort, hero.position())); // at will, but the bonus action is gone
            seen.add(api.attack(hero, CLAW).isPresent());
        }, dragon, hero);
        assertThat(seen).containsExactly(OptionalInt.of(FLAT), true, false, OptionalInt.empty(), true);
        assertThat(uses(log)).containsExactly(use("bonus-action", 1, FLAT));
        assertThat(log.of(CombatEvent.Attack.class)).hasSize(1);
    }

    @Test
    void anActionSaveActionNeedsTheActionItself() {
        Combatant dragon = new Combatant(dragonSpec(DRAGON, FIRE_BREATH).extraAttacks(1).build());
        Combatant hero = sturdy("h0", NEXT_TO_IT);
        List<Object> seen = new ArrayList<>();
        EventLog log = fight(1, api -> {
            api.attack(hero, CLAW);
            seen.add(api.resources().attacksRemaining()); // an Extra Attack is left, which pays for an attack only
            seen.add(api.useSaveAction(FIRE_BREATH, hero.position()));
        }, dragon, hero);
        assertThat(seen).containsExactly(1, OptionalInt.empty());
        assertThat(uses(log)).isEmpty();
    }

    @Test
    void aCreatureUsesOnlyItsOwnSaveActionsOnItsTurn() {
        // The same name is not enough: it is not the action the creature has.
        SaveAction someoneElses = against(FIRE_BREATH, 16);
        SaveAction legendary = named(costing(FIRE_BREATH, Cost.LEGENDARY), "Wing Gust");
        // No legendary actions a round, so its legendary option is never taken between turns either.
        Combatant dragon = new Combatant(dragonSpec(DRAGON, FIRE_BREATH)
                .legendaryOptions(List.of(LegendaryOption.of(legendary, false)))
                .build());
        Combatant hero = hero("h0", EAST, FAILS);
        List<Object> seen = new ArrayList<>();
        EventLog log = fight(1, api -> {
            seen.add(api.useSaveAction(someoneElses, EAST));
            seen.add(api.useSaveAction(legendary, EAST));
            seen.add(api.resources().action());
            seen.add(api.resources().bonus());
        }, dragon, hero);
        assertThat(seen).containsExactly(OptionalInt.empty(), OptionalInt.empty(), true, true);
        assertThat(uses(log)).isEmpty();
        assertThat(hero.hp()).isEqualTo(HERO_HP);
    }

    @Test
    void aSpecHoldsActionAndBonusActionSaveActionsOnly() {
        SaveAction snort = named(costing(FIRE_BREATH, Cost.BONUS_ACTION), SNORT);
        CombatantSpec spec = dragonSpec(DRAGON, FIRE_BREATH, snort).build();
        assertThat(spec.saveActions()).containsExactly(FIRE_BREATH, snort);
        assertThat(spec.toBuilder().build().saveActions()).containsExactly(FIRE_BREATH, snort);
        assertThat(heroSpec("h0", EAST, 0).build().saveActions()).isEmpty();
        CombatantSpec.Builder withLegendary = dragonSpec(DRAGON, costing(FIRE_BREATH, Cost.LEGENDARY));
        assertThatThrownBy(withLegendary::build).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void aCreaturesSaveActionsHaveDifferentNames() {
        // An action is known by its name on its creature, so two of one name cannot be told apart, however they differ.
        CombatantSpec.Builder twice = dragonSpec(DRAGON, FIRE_BREATH, FIRE_BREATH);
        assertThatThrownBy(twice::build).isInstanceOf(IllegalArgumentException.class);
        CombatantSpec.Builder sameName = dragonSpec(DRAGON, FIRE_BREATH, costing(against(FIRE_BREATH, 12), Cost.BONUS_ACTION));
        assertThatThrownBy(sameName::build).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("same name");
    }

    @Test
    void aSaveActionMustBeWellFormed() {
        List<org.assertj.core.api.ThrowableAssert.ThrowingCallable> malformed = List.of(
                () -> named(FIRE_BREATH, null),
                () -> named(FIRE_BREATH, " "),
                () -> costing(FIRE_BREATH, null),
                () -> over(FIRE_BREATH, null),
                () -> new SaveAction(BREATH, Cost.ACTION, new Area.Cone(30), null, 15, flat(1), DamageType.FIRE, List.of(), true,
                        false, new Usage.AtWill(), List.of(), null, null),
                () -> against(FIRE_BREATH, 0),
                () -> dealing(FIRE_BREATH, null, DamageType.FIRE),
                () -> dealing(FIRE_BREATH, flat(1), null),
                () -> limitedTo(FIRE_BREATH, null),
                // On a 1 it would be at will, and a d6 has no 7 for it to come back on.
                () -> new Usage.Recharge(1),
                () -> new Usage.Recharge(7),
                () -> new Usage.PerDay(0));
        assertThat(malformed).isNotEmpty()
                .allSatisfy(made -> assertThatThrownBy(made).isInstanceOf(IllegalArgumentException.class));

        assertThat(against(FIRE_BREATH, 1).dc()).isEqualTo(1);
        assertThat(new Usage.Recharge(2).min()).isEqualTo(2);
        assertThat(new Usage.Recharge(6).min()).isEqualTo(6);
        assertThat(new Usage.PerDay(1).uses()).isEqualTo(1);
    }

    // ---- the damage ----------------------------------------------------------------------------

    @Test
    void theDamageIsRolledOnceFromItsOwnStreamAndSharedByEveryVictim() {
        Dice dice = Dice.of(8, 6);
        SaveAction breath = dealing(FIRE_BREATH, dice, DamageType.FIRE);
        Rng predicted = stream(BREATH + ":dmg");
        int rolled = dice.roll(predicted);
        // With this seed a second roll comes out differently, so a roll for each victim would show.
        assertThat(dice.roll(predicted)).isNotEqualTo(rolled);

        Combatant[] heroes = {hero("h0", NEXT_TO_IT, FAILS), hero("h1", EAST, FAILS), hero("h2", new Cell(8, 6), FAILS)};
        EventLog log = fight(1, api -> api.useSaveAction(breath, EAST), dragon(breath), heroes[0], heroes[1], heroes[2]);
        assertThat(heroes).allSatisfy(h -> assertThat(h.hp()).isEqualTo(HERO_HP - rolled));
        assertThat(uses(log)).containsExactly(use("action", 3, 3 * rolled));
    }

    @Test
    void aSuccessfulSaveHalvesTheDamageRoundedDown() {
        Combatant fails = hero("fails", NEXT_TO_IT, FAILS);
        Combatant saves = hero("saves", EAST, SAVES);
        EventLog log = fight(1, api -> api.useSaveAction(FIRE_BREATH, EAST), dragon(FIRE_BREATH), fails, saves);
        assertThat(fails.hp()).isEqualTo(HERO_HP - 21);
        assertThat(saves.hp()).isEqualTo(HERO_HP - 10);
        assertThat(uses(log)).containsExactly(use("action", 2, 31));
    }

    @Test
    void aSuccessfulSaveTakesNothingWhenTheActionSaysSo() {
        SaveAction gaze = onASuccess(FIRE_BREATH, false, false);
        Combatant fails = hero("fails", NEXT_TO_IT, FAILS);
        Combatant saves = hero("saves", EAST, SAVES);
        EventLog log = fight(1, api -> api.useSaveAction(gaze, EAST), dragon(gaze), fails, saves);
        assertThat(fails.hp()).isEqualTo(HERO_HP - 21);
        assertThat(saves.hp()).isEqualTo(HERO_HP);
        // The creature that saved still had to save: it counts as a target.
        assertThat(uses(log)).containsExactly(use("action", 2, 21));
    }

    /**
     * What the breath deals to a lone hero with {@code dexSave} when its DC is {@code dc}. A {@code blessing} that is
     * not null is a buff called "bless" that adds those dice to its saves.
     */
    private static int dealtAtDc(int dc, int dexSave, Dice blessing) {
        SaveAction breath = against(FIRE_BREATH, dc);
        Combatant hero = hero("h0", EAST, dexSave);
        if (blessing != null) {
            hero.applyBuff(new BuffSpec("bless", "cleric", 10, null, blessing, 0, false, null, false));
        }
        fight(1, api -> api.useSaveAction(breath, EAST), dragon(breath), hero);
        return HERO_HP - hero.hp();
    }

    @Test
    void theSaveIsTheVictimsOwnAgainstTheActionsDcFromItsOwnStream() {
        // The d20 the victim will roll, read from the stream the engine names for it. A total equal to the DC succeeds.
        int d20 = Dice.rollD20(stream(BREATH + ":h0:save"));
        assertThat(dealtAtDc(d20 + 3, 3, null)).isEqualTo(10);
        assertThat(dealtAtDc(d20 + 4, 3, null)).isEqualTo(21);
        // A DC below 1 is not allowed, so the bonus that just fails is one that keeps the DC at 1 or more.
        assertThat(dealtAtDc(d20 + 30, 30, null)).isEqualTo(10);
        assertThat(dealtAtDc(d20 + 30, 29, null)).isEqualTo(21);
    }

    @Test
    void theSaveCountsWhatBuffsAddLikeAnyOtherSave() {
        int d20 = Dice.rollD20(stream(BREATH + ":h0:save"));
        // A buff that adds a flat 10 to saves turns a failure by 10 into a success.
        assertThat(dealtAtDc(d20 + 10, 0, null)).isEqualTo(21);
        assertThat(dealtAtDc(d20 + 10, 0, flat(10))).isEqualTo(10);
        assertThat(dealtAtDc(d20 + 11, 0, flat(10))).isEqualTo(21);
    }

    @Test
    void aBuffsDiceForTheSaveComeFromAStreamNamedAfterTheActionAndItsUser() {
        // A die of a thousand faces, so that a roll from any other stream cannot pass for this one by luck.
        Dice die = Dice.of(1, 1000);
        int d20 = Dice.rollD20(stream(BREATH + ":h0:save"));
        int rolled = die.roll(new LabeledRandom(SEED).stream("h0:buff-save:bless:" + BREATH + ":" + DRAGON));
        assertThat(dealtAtDc(d20 + rolled, 0, die)).isEqualTo(10);
        assertThat(dealtAtDc(d20 + rolled + 1, 0, die)).isEqualTo(21);
    }

    @Test
    void theComponentsAreRolledInOrderFromTheOneStreamMainDamageFirst() {
        // Many dice of many faces each, so that a roll from another stream cannot pass for either by luck.
        Dice main = Dice.of(5, 12);
        Dice extra = Dice.of(6, 20);
        SaveAction breath = dealing(FIRE_BREATH, main, DamageType.FIRE, new ExtraDamage(extra, DamageType.COLD));
        Rng inOrder = stream(BREATH + ":dmg");
        int fire = main.roll(inOrder);
        int cold = extra.roll(inOrder);
        // With this seed the other order gives other numbers, so rolling the extra damage first would show.
        Rng swapped = stream(BREATH + ":dmg");
        int coldIfFirst = extra.roll(swapped);
        assertThat(List.of(coldIfFirst, main.roll(swapped))).isNotEqualTo(List.of(cold, fire));

        // Each hero is immune to one of the two types, and so shows what the other came to.
        Combatant feelsFire = new Combatant(heroSpec("feels-fire", NEXT_TO_IT, FAILS)
                .damageResponses(Map.of(DamageType.COLD, DamageResponse.IMMUNE)).build());
        Combatant feelsCold = new Combatant(heroSpec("feels-cold", EAST, FAILS)
                .damageResponses(Map.of(DamageType.FIRE, DamageResponse.IMMUNE)).build());
        EventLog log = fight(1, api -> api.useSaveAction(breath, EAST), dragon(breath), feelsFire, feelsCold);
        assertThat(feelsFire.hp()).isEqualTo(HERO_HP - fire);
        assertThat(feelsCold.hp()).isEqualTo(HERO_HP - cold);
        assertThat(uses(log)).containsExactly(use("action", 2, fire + cold));
    }

    @Test
    void eachComponentIsHalvedOnASuccessAndThenReducedByTheVictimsResponseToItsType() {
        SaveAction breath = dealing(FIRE_BREATH, flat(21), DamageType.FIRE,
                new ExtraDamage(flat(11), DamageType.COLD), new ExtraDamage(flat(7), DamageType.LIGHTNING));
        Map<DamageType, DamageResponse> wards = Map.of(DamageType.FIRE, DamageResponse.RESISTANT,
                DamageType.COLD, DamageResponse.IMMUNE, DamageType.LIGHTNING, DamageResponse.VULNERABLE);
        Combatant plain = hero("plain", NEXT_TO_IT, FAILS);
        Combatant wardedFails = new Combatant(heroSpec("warded-fails", new Cell(7, 5), FAILS).damageResponses(wards).build());
        Combatant wardedSaves = new Combatant(heroSpec("warded-saves", EAST, SAVES).damageResponses(wards).build());
        EventLog log = fight(1, api -> api.useSaveAction(breath, EAST), dragon(breath), plain, wardedFails, wardedSaves);

        assertThat(breath.averageDamageTo(plain)).isEqualTo(39.0);
        assertThat(breath.averageDamageTo(wardedFails)).as("without the Cold it is immune to").isEqualTo(28.0);
        assertThat(plain.hp()).isEqualTo(HERO_HP - (21 + 11 + 7));
        // Fire halved by resistance (10), Cold stopped, Lightning doubled (14).
        assertThat(wardedFails.hp()).isEqualTo(HERO_HP - (10 + 0 + 14));
        // Halved first, each rounded down (10, 5, 3), and only then resisted (5), stopped (0) and doubled (6).
        assertThat(wardedSaves.hp()).isEqualTo(HERO_HP - (5 + 0 + 6));
        assertThat(uses(log)).containsExactly(use("action", 3, 39 + 24 + 11));
    }

    // ---- what the damage sets off --------------------------------------------------------------

    /** A troll-style Regeneration: 10 Hit Points at the start of each turn, unless it took Fire damage since the last. */
    private static final class Regrowth implements Feature {
        private boolean burned;

        @Override
        public String id() {
            return "regrowth";
        }

        @Override
        public void onDamageTaken(Combatant self, DamageType type, int amount) {
            burned |= type == DamageType.FIRE;
        }

        @Override
        public int startOfTurnHealing(Combatant self) {
            boolean works = !burned;
            burned = false;
            return works ? 10 : 0;
        }
    }

    private static int indexOf(List<CombatEvent> events, int from, Predicate<CombatEvent> test) {
        for (int i = from; i < events.size(); i++) {
            if (test.test(events.get(i))) {
                return i;
            }
        }
        throw new AssertionError("no such event from " + from + " in " + events);
    }

    /**
     * Whether a wounded troll regrows at the start of its first turn after the dragon breathes on it once. Its turn is
     * found in the log, so the answer does not depend on who won initiative.
     */
    private static boolean regrowsAfter(SaveAction breath, int trollsSave, DamageResponse toFire) {
        Combatant troll = new Combatant(heroSpec("troll", EAST, trollsSave)
                .features(List.of(Regrowth::new))
                .damageResponses(Map.of(DamageType.FIRE, toFire))
                .build());
        troll.setHp(100);
        int[] turn = {0};
        EventLog log = fight(3, api -> {
            if (turn[0]++ == 0) {
                api.useSaveAction(breath, EAST);
            }
        }, dragon(breath), troll);
        List<CombatEvent> events = log.events();
        int breathed = indexOf(events, 0, e -> e instanceof CombatEvent.AbilityUse);
        int trollsNextTurn = indexOf(events, breathed, e -> e instanceof CombatEvent.Turn t && t.id().equals("troll"));
        // It regrows at the start of every turn after that one, whatever happened on this one.
        assertThat(events.subList(trollsNextTurn + 1, events.size())).anyMatch(e -> e instanceof CombatEvent.Heal);
        return events.subList(breathed, trollsNextTurn).stream().anyMatch(e -> e instanceof CombatEvent.Heal);
    }

    @Test
    void theVictimsFeaturesAreToldOfEachComponentItTook() {
        SaveAction frost = dealing(FIRE_BREATH, flat(21), DamageType.COLD);
        SaveAction frostAndFire = dealing(FIRE_BREATH, flat(21), DamageType.COLD, new ExtraDamage(flat(5), DamageType.FIRE));
        assertThat(regrowsAfter(FIRE_BREATH, FAILS, DamageResponse.NORMAL)).isFalse();
        assertThat(regrowsAfter(frost, FAILS, DamageResponse.NORMAL)).isTrue();
        // The second component is told under its own type, not under the main one.
        assertThat(regrowsAfter(frostAndFire, FAILS, DamageResponse.NORMAL)).isFalse();
        // Fire it does not take does not burn it: stopped by an immunity, or by a save that takes nothing.
        assertThat(regrowsAfter(FIRE_BREATH, FAILS, DamageResponse.IMMUNE)).isTrue();
        assertThat(regrowsAfter(onASuccess(FIRE_BREATH, false, false), SAVES, DamageResponse.NORMAL)).isTrue();
        assertThat(regrowsAfter(FIRE_BREATH, SAVES, DamageResponse.NORMAL)).isFalse();
    }

    /** A creature concentrates only while it sustains something, so the blessing is really on it. */
    private static void concentrateOnABlessingOfItsOwn(Combatant c) {
        c.applyBuff(new BuffSpec("bless", c.id(), 10, null, null, 0, false, c.id(), false));
        c.setConcentratingOn("bless");
    }

    @Test
    void theDamageDropsKillsAndBreaksConcentrationLikeAnyOther() {
        List<String> kills = new ArrayList<>();
        Feature trophy = new Feature() {
            @Override
            public String id() {
                return "trophy";
            }

            @Override
            public void onKill(Combatant self, Combatant victim) {
                kills.add(victim.id());
            }
        };
        Combatant dragon = new Combatant(dragonSpec(DRAGON, FIRE_BREATH).features(List.of(FeatureFactory.shared(trophy))).build());
        Combatant wounded = hero("wounded", NEXT_TO_IT, FAILS);
        wounded.setHp(15);
        // 21 damage leaves a creature of 10 Hit Points 11 below zero, which is more than its maximum: it dies outright.
        Combatant frail = new Combatant(heroSpec("frail", new Cell(7, 5), FAILS).maxHp(10).build());
        Combatant caster = new Combatant(heroSpec("caster", EAST, FAILS).saveBonuses(Map.of(Ability.DEX, FAILS, Ability.CON, FAILS)).build());
        concentrateOnABlessingOfItsOwn(caster);
        Combatant steady = new Combatant(heroSpec("steady", new Cell(9, 5), FAILS).saveBonuses(Map.of(Ability.DEX, FAILS, Ability.CON, SAVES)).build());
        concentrateOnABlessingOfItsOwn(steady);

        EventLog log = fight(1, api -> api.useSaveAction(FIRE_BREATH, EAST), dragon, wounded, frail, caster, steady);
        assertThat(wounded.isDying()).isTrue();
        assertThat(frail.dead()).isTrue();
        assertThat(log.of(CombatEvent.Down.class)).extracting(CombatEvent.Down::id).containsExactly("wounded", "frail");
        assertThat(log.of(CombatEvent.Death.class)).extracting(CombatEvent.Death::id).containsExactly("frail");
        assertThat(kills).containsExactly("wounded", "frail");
        assertThat(log.of(CombatEvent.ConcentrationBroken.class)).extracting(CombatEvent.ConcentrationBroken::id).containsExactly("caster");
        assertThat(caster.concentratingOn()).isNull();
        assertThat(steady.concentratingOn()).isEqualTo("bless");
        // The use is logged once, after everything it caused.
        List<CombatEvent> events = log.events();
        int used = indexOf(events, 0, e -> e instanceof CombatEvent.AbilityUse);
        assertThat(used).isGreaterThan(indexOf(events, 0, e -> e instanceof CombatEvent.ConcentrationBroken))
                .isGreaterThan(indexOf(events, 0, e -> e instanceof CombatEvent.Death));
        assertThat(uses(log)).containsExactly(use("action", 4, 4 * FLAT, 15 + 10 + 2 * FLAT)); // the first two had 15 and 10
    }

    @Test
    void theDamageLandsOnAVictimAsOneAmount() {
        // 50 Fire and 50 Cold.
        SaveAction breath = dealing(FIRE_BREATH, flat(50), DamageType.FIRE, new ExtraDamage(flat(50), DamageType.COLD));
        Combatant weak = hero("weak", NEXT_TO_IT, FAILS);
        weak.setHp(10);
        // A Constitution save of +24 always meets DC 25 and never DC 50: one check for 100 damage fails, while a check
        // for each 50 would pass twice.
        Combatant caster = new Combatant(heroSpec("caster", EAST, FAILS).saveBonuses(Map.of(Ability.DEX, FAILS, Ability.CON, 24)).build());
        caster.setConcentratingOn("bless");
        List<Object> seen = new ArrayList<>();
        EventLog log = fight(1, api -> {
            api.useSaveAction(breath, EAST);
            // Read before the weak hero's own turn, when it rolls death saves of its own. A second helping of damage
            // at 0 Hit Points would already have cost it one.
            seen.add(weak.deathFailures());
        }, dragon(breath), weak, caster);
        assertThat(seen).containsExactly(0);
        assertThat(log.of(CombatEvent.Down.class)).containsExactly(new CombatEvent.Down("weak"));
        assertThat(log.of(CombatEvent.ConcentrationBroken.class)).containsExactly(new CombatEvent.ConcentrationBroken("caster"));
        assertThat(uses(log)).containsExactly(use("action", 2, 200, 10 + 100));
    }

    /** An aura that lends every ally within 10 ft a bonus of 100 to saves while its owner stands. */
    private static final class Aura implements Feature {
        @Override
        public String id() {
            return "aura";
        }

        @Override
        public int allySaveBonus(Combatant self, Combatant saver, int distanceFt) {
            return distanceFt <= 10 ? 100 : 0;
        }
    }

    @Test
    void everyVictimSavesBeforeAnyoneIsHurtSoAnAuraHelpsWhoeverTheActionDrops() {
        for (boolean paladinFirst : new boolean[] {true, false}) {
            // The paladin fails even with its own aura (-200 + 100) and has 5 Hit Points: the breath drops it.
            Combatant paladin = new Combatant(heroSpec("paladin", NEXT_TO_IT, -200).features(List.of(Aura::new)).build());
            paladin.setHp(5);
            // Its friend fails alone (-50) and saves in the aura (+50).
            Combatant friend = hero("friend", new Cell(7, 5), FAILS);
            Combatant dragon = dragon(FIRE_BREATH);
            EventLog log = paladinFirst
                    ? fight(1, api -> api.useSaveAction(FIRE_BREATH, EAST), dragon, paladin, friend)
                    : fight(1, api -> api.useSaveAction(FIRE_BREATH, EAST), dragon, friend, paladin);
            assertThat(paladin.isConscious()).as("paladin first: %s", paladinFirst).isFalse();
            assertThat(friend.hp()).as("paladin first: %s", paladinFirst).isEqualTo(HERO_HP - 10);
            assertThat(uses(log)).containsExactly(use("action", 2, FLAT + 10, 5 + 10));
        }
    }

    @Test
    void aBuffHelpsEvenWhenTheSameActionBreaksTheConcentrationBehindIt() {
        for (boolean casterFirst : new boolean[] {true, false}) {
            Combatant caster = new Combatant(heroSpec("caster", NEXT_TO_IT, FAILS)
                    .saveBonuses(Map.of(Ability.DEX, FAILS, Ability.CON, FAILS)).build());
            caster.setConcentratingOn("bless");
            // The friend's save succeeds only with the buff the caster is concentrating on.
            Combatant friend = hero("friend", new Cell(7, 5), FAILS);
            friend.applyBuff(new BuffSpec("bless", "caster", 10, null, flat(100), 0, false, "caster", false));
            Combatant dragon = dragon(FIRE_BREATH);
            EventLog log = casterFirst
                    ? fight(1, api -> api.useSaveAction(FIRE_BREATH, EAST), dragon, caster, friend)
                    : fight(1, api -> api.useSaveAction(FIRE_BREATH, EAST), dragon, friend, caster);
            assertThat(log.of(CombatEvent.ConcentrationBroken.class)).hasSize(1);
            assertThat(friend.hasBuff("bless")).isFalse();
            assertThat(friend.hp()).as("caster first: %s", casterFirst).isEqualTo(HERO_HP - 10);
        }
    }

    // ---- who it catches ------------------------------------------------------------------------

    @Test
    void onlyConsciousOpponentsInsideTheAreaAreVictimsAndAFriendInItIsCaughtBesides() {
        Combatant inside = hero("inside", EAST, FAILS);
        Combatant atTheEdge = hero("at-the-edge", new Cell(11, 5), FAILS); // 30 ft
        Combatant tooFar = hero("too-far", new Cell(12, 5), FAILS); // 35 ft
        Combatant behind = hero("behind", new Cell(4, 5), FAILS);
        Combatant beside = hero("beside", new Cell(6, 6), FAILS); // next to the dragon, but outside the cone's width
        // Down and stable, so that it rolls no death saves of its own during the round.
        Combatant downed = hero("downed", new Cell(7, 5), FAILS);
        downed.setHp(0);
        downed.stabilize();
        Combatant ally = new Combatant(dragonSpec("ally").saveBonuses(Map.of(Ability.DEX, FAILS)).position(new Cell(9, 5)).build());
        Combatant dragon = dragon(FIRE_BREATH);
        List<List<String>> asked = new ArrayList<>();
        EventLog log = fight(1, api -> {
            asked.add(ids(api.saveActionVictims(FIRE_BREATH, EAST)));
            api.useSaveAction(FIRE_BREATH, EAST);
        }, tooFar, dragon, atTheEdge, behind, beside, downed, ally, inside);

        // In the order of the fight's roster, not by distance.
        assertThat(asked).containsExactly(List.of("at-the-edge", "inside"));
        assertThat(uses(log)).containsExactly(use("action", 2, 2 * FLAT));
        assertThat(List.of(inside, atTheEdge)).allSatisfy(h -> assertThat(h.hp()).isEqualTo(HERO_HP - FLAT));
        assertThat(List.of(tooFar, behind, beside)).allSatisfy(h -> assertThat(h.hp()).isEqualTo(HERO_HP));
        assertThat(ally.hp()).isEqualTo(ally.maxHp() - FLAT);
        assertThat(log.of(CombatEvent.CaughtFriends.class)).containsExactly(new CombatEvent.CaughtFriends(DRAGON, "Fire Breath", 1, FLAT, FLAT));
        assertThat(dragon.hp()).isEqualTo(dragon.maxHp());
        // The downed hero lies in the cone. It was not asked to save and is in neither figure of the event, and the
        // fire cost it its stability all the same: an area hurts the fallen (FallenInAnAreaTest has the rule).
        assertThat(downed.stable()).isFalse();
        assertThat(downed.dead()).isFalse();
    }

    @Test
    void eachShapeCatchesWhoItCoversFromWhereTheCreatureStands() {
        SaveAction line = named(over(FIRE_BREATH, new Area.Line(30, 5)), "Line");
        SaveAction emanation = named(over(FIRE_BREATH, new Area.Emanation(10)), "Emanation");
        SaveAction sphere = named(over(FIRE_BREATH, new Area.Sphere(10, 30)), "Sphere");
        SaveAction single = named(over(FIRE_BREATH, new Area.Single(30)), "Single");
        Combatant near = hero("near", NEXT_TO_IT, FAILS);
        Combatant east = hero("east", EAST, FAILS);
        Combatant northEast = hero("north-east", new Cell(8, 3), FAILS);
        Combatant south = hero("south", new Cell(5, 7), FAILS);
        Map<String, List<String>> caught = new LinkedHashMap<>();
        fight(1, api -> {
            caught.put("line east", ids(api.saveActionVictims(line, EAST)));
            caught.put("emanation", ids(api.saveActionVictims(emanation, LAIR)));
            caught.put("sphere on east", ids(api.saveActionVictims(sphere, EAST)));
            caught.put("single east", ids(api.saveActionVictims(single, EAST)));
            caught.put("single on nobody", ids(api.saveActionVictims(single, new Cell(9, 9))));
        }, dragon(line, emanation, sphere, single), near, east, northEast, south);
        assertThat(caught).containsExactly(
                Map.entry("line east", List.of("near", "east")),
                Map.entry("emanation", List.of("near", "south")),
                Map.entry("sphere on east", List.of("near", "east", "north-east")),
                Map.entry("single east", List.of("east")),
                Map.entry("single on nobody", List.of()));
    }

    @Test
    void aSingleTargetActionAffectsOneCreatureTheFirstOnTheAimedCell() {
        SaveAction bolt = over(FIRE_BREATH, new Area.Single(30));
        // Three heroes share a cell. The one listed first is down, so the next in the roster is the one creature.
        // Only a fight set up by hand can look like this: they start apart and are put on the cell once it is built.
        Combatant downed = hero("downed", EAST, FAILS);
        downed.setHp(0);
        downed.stabilize();
        Combatant zed = hero("zed", new Cell(0, 0), FAILS);
        Combatant abe = hero("abe", new Cell(1, 0), FAILS);
        List<List<String>> asked = new ArrayList<>();
        EventLog log = fight(2, api -> {
            asked.add(ids(api.saveActionVictims(bolt, EAST)));
            api.useSaveAction(bolt, EAST);
        }, allOn(EAST, zed, abe), dragon(bolt), downed, zed, abe);
        assertThat(asked).containsExactly(List.of("zed"), List.of("zed"));
        assertThat(uses(log)).containsExactly(use("action", 1, FLAT), use("action", 1, FLAT));
        assertThat(zed.hp()).isEqualTo(HERO_HP - 2 * FLAT);
        assertThat(abe.hp()).isEqualTo(HERO_HP);
        assertThat(downed.deathFailures()).isZero();
    }

    @Test
    void aSingleTargetActionPassesOverACreatureThatIsImmuneToIt() {
        SaveAction gaze = onASuccess(over(FIRE_BREATH, new Area.Single(30)), true, true);
        // Two heroes on one cell. Only a fight set up by hand can look like this: the second starts elsewhere and is
        // put on the cell once the fight is built.
        Combatant saver = hero("saver", EAST, SAVES);
        Combatant failer = hero("failer", new Cell(0, 0), FAILS);
        List<List<String>> asked = new ArrayList<>();
        EventLog log = fight(3, api -> {
            asked.add(ids(api.saveActionVictims(gaze, EAST)));
            api.useSaveAction(gaze, EAST);
        }, allOn(EAST, failer), dragon(gaze), saver, failer);
        // The saver, first on the cell, saves once and is immune from then on: the other creature on the cell is next.
        assertThat(asked).containsExactly(List.of("saver"), List.of("failer"), List.of("failer"));
        assertThat(uses(log)).containsExactly(use("action", 1, 10), use("action", 1, FLAT), use("action", 1, FLAT));
        assertThat(saver.hp()).isEqualTo(HERO_HP - 10);
        assertThat(failer.hp()).isEqualTo(HERO_HP - 2 * FLAT);
    }

    @Test
    void everyOtherShapeCatchesEveryoneOnACellItCovers() {
        SaveAction line = named(over(FIRE_BREATH, new Area.Line(30, 5)), "Line");
        SaveAction emanation = named(over(FIRE_BREATH, new Area.Emanation(15)), "Emanation");
        SaveAction sphere = named(over(FIRE_BREATH, new Area.Sphere(10, 30)), "Sphere");
        // Two heroes on one cell. Only a fight set up by hand can look like this: the second starts elsewhere and is
        // put on the cell once the fight is built.
        Combatant zed = hero("zed", EAST, FAILS);
        Combatant abe = hero("abe", new Cell(0, 0), FAILS);
        Map<String, List<String>> caught = new LinkedHashMap<>();
        EventLog log = fight(1, api -> {
            caught.put("cone", ids(api.saveActionVictims(FIRE_BREATH, EAST)));
            caught.put("line", ids(api.saveActionVictims(line, EAST)));
            caught.put("emanation", ids(api.saveActionVictims(emanation, LAIR)));
            caught.put("sphere", ids(api.saveActionVictims(sphere, EAST)));
            api.useSaveAction(FIRE_BREATH, EAST);
        }, allOn(EAST, abe), dragon(FIRE_BREATH, line, emanation, sphere), zed, abe);
        List<String> both = List.of("zed", "abe");
        assertThat(caught).containsExactly(
                Map.entry("cone", both), Map.entry("line", both), Map.entry("emanation", both), Map.entry("sphere", both));
        assertThat(uses(log)).containsExactly(use("action", 2, 2 * FLAT));
        assertThat(List.of(zed, abe)).allSatisfy(h -> assertThat(h.hp()).isEqualTo(HERO_HP - FLAT));
    }

    @Test
    void nothingIsSpentWhenTheAreaCatchesNobody() {
        SaveAction breath = limitedTo(FIRE_BREATH, new Usage.PerDay(1));
        Combatant hero = hero("h0", EAST, FAILS);
        List<Object> seen = new ArrayList<>();
        EventLog log = fight(1, api -> {
            Cell west = new Cell(2, 5);
            seen.add(api.saveActionVictims(breath, west));
            seen.add(api.useSaveAction(breath, west));
            seen.add(api.resources().action());
            seen.add(api.availableSaveActions());
            // Neither the action nor the one use a day went on the miss.
            seen.add(api.useSaveAction(breath, EAST));
        }, dragon(breath), hero);
        assertThat(seen).containsExactly(List.of(), OptionalInt.empty(), true, List.of(breath), OptionalInt.of(FLAT));
        assertThat(uses(log)).containsExactly(use("action", 1, FLAT));
    }

    @Test
    void nothingIsSpentWhenTheAimIsNotAllowed() {
        // A burst of 20 ft radius on a point within 30 ft. The hero stands 40 ft away.
        SaveAction burst = named(limitedTo(over(FIRE_BREATH, new Area.Sphere(20, 30)), new Usage.PerDay(1)), "Burst");
        Cell far = new Cell(13, 5);
        Combatant hero = hero("h0", far, FAILS);
        List<Object> seen = new ArrayList<>();
        EventLog log = fight(1, api -> {
            // The hero's own cell is out of range, so aiming there is not allowed, though the burst would cover it.
            seen.add(api.saveActionVictims(burst, far));
            seen.add(api.useSaveAction(burst, far));
            // A cone cannot be aimed at the creature's own cell.
            seen.add(api.useSaveAction(FIRE_BREATH, LAIR));
            seen.add(api.resources().action());
            seen.add(api.availableSaveActions());
            // Aimed at a point in range, the same burst reaches the hero.
            seen.add(api.useSaveAction(burst, new Cell(11, 5)));
        }, dragon(burst, FIRE_BREATH), hero);
        assertThat(seen).containsExactly(
                List.of(), OptionalInt.empty(), OptionalInt.empty(), true, List.of(burst, FIRE_BREATH), OptionalInt.of(FLAT));
        assertThat(uses(log)).containsExactly(new CombatEvent.AbilityUse(DRAGON, "Burst", "action", 1, FLAT, FLAT));
    }

    @Test
    void askingWhoWouldBeCaughtRollsSpendsAndLogsNothing() {
        Dice dice = Dice.of(8, 6);
        SaveAction breath = limitedTo(dealing(FIRE_BREATH, dice, DamageType.FIRE), new Usage.PerDay(1));
        int firstRoll = dice.roll(stream(BREATH + ":dmg"));
        Combatant hero = hero("h0", EAST, FAILS);
        List<Object> seen = new ArrayList<>();
        EventLog log = fight(1, api -> {
            for (int i = 0; i < 5; i++) {
                seen.add(ids(api.saveActionVictims(breath, EAST)));
                seen.add(api.availableSaveActions());
            }
            seen.add(api.resources().action());
        }, dragon(breath), hero);
        assertThat(seen).hasSize(11).endsWith(true).startsWith(List.of("h0"), List.of(breath));
        assertThat(log.events()).isNotEmpty().allMatch(
                e -> e instanceof CombatEvent.Initiative || e instanceof CombatEvent.Round || e instanceof CombatEvent.Turn);
        assertThat(hero.hp()).isEqualTo(HERO_HP);

        // In a fight where it is then used, the damage is still the first roll of its stream.
        Combatant other = hero("h0", EAST, FAILS);
        fight(1, api -> {
            api.saveActionVictims(breath, EAST);
            api.useSaveAction(breath, EAST);
        }, dragon(breath), other);
        assertThat(other.hp()).isEqualTo(HERO_HP - firstRoll);
    }

    // ---- immunity after a success --------------------------------------------------------------

    @Test
    void aCreatureThatSavesAgainstSuchAnActionIsImmuneToItForTheRestOfTheFight() {
        SaveAction gaze = onASuccess(FIRE_BREATH, true, true);
        Cell south = new Cell(5, 8);
        Combatant saver = hero("saver", EAST, SAVES);
        Combatant failer = hero("failer", south, FAILS);
        List<Object> seen = new ArrayList<>();
        int[] turn = {0};
        EventLog log = fight(3, api -> {
            if (turn[0]++ == 0) {
                seen.add(api.useSaveAction(gaze, EAST)); // the saver succeeds: half damage this once
                return;
            }
            // From now on the area aimed east covers nobody: nothing happens and nothing is spent.
            seen.add(ids(api.saveActionVictims(gaze, EAST)));
            seen.add(api.useSaveAction(gaze, EAST));
            seen.add(api.resources().action());
            // A creature that failed is caught every time.
            seen.add(api.useSaveAction(gaze, south));
        }, dragon(gaze), saver, failer);
        assertThat(seen).containsExactly(
                OptionalInt.of(10),
                List.of(), OptionalInt.empty(), true, OptionalInt.of(FLAT),
                List.of(), OptionalInt.empty(), true, OptionalInt.of(FLAT));
        assertThat(saver.hp()).isEqualTo(HERO_HP - 10);
        assertThat(failer.hp()).isEqualTo(HERO_HP - 2 * FLAT);
        assertThat(uses(log)).containsExactly(use("action", 1, 10), use("action", 1, FLAT), use("action", 1, FLAT));
    }

    @Test
    void anImmuneCreatureIsLeftOutOfAnAreaThatCatchesOthers() {
        SaveAction gaze = onASuccess(FIRE_BREATH, false, true);
        Combatant saver = hero("saver", NEXT_TO_IT, SAVES);
        Combatant failer = hero("failer", EAST, FAILS);
        EventLog log = fight(2, api -> api.useSaveAction(gaze, EAST), dragon(gaze), saver, failer);
        // The second time the saver makes no save and is not a target.
        assertThat(uses(log)).containsExactly(use("action", 2, FLAT), use("action", 1, FLAT));
    }

    @Test
    void immunityIsToOneCreaturesUseOfOneAction() {
        SaveAction gaze = onASuccess(FIRE_BREATH, true, true);
        SaveAction other = named(onASuccess(dealing(FIRE_BREATH, flat(9), DamageType.COLD), true, true), "Frost Gaze");
        Combatant saver = hero("saver", EAST, SAVES);
        Combatant twin = new Combatant(dragonSpec("twin", gaze).position(new Cell(5, 6)).build());
        List<Object> seen = new ArrayList<>();
        int[] turn = {0};
        EventLog log = new EventLog();
        Encounter e = Encounter.builder(Grid.open(30, 30), List.of(dragon(gaze, other), twin, saver), new LabeledRandom(SEED))
                .policyFor(c -> switch (c.id()) {
                    case DRAGON -> api -> {
                        if (turn[0]++ == 0) {
                            seen.add(api.useSaveAction(gaze, EAST));
                        } else {
                            seen.add(ids(api.saveActionVictims(gaze, EAST)));
                            seen.add(ids(api.saveActionVictims(other, EAST)));
                        }
                    };
                    // The twin only looks, after the dragon has made the saver immune to the dragon's own gaze.
                    case "twin" -> api -> seen.add(ids(api.saveActionVictims(gaze, EAST)));
                    default -> TurnPolicy.IDLE;
                })
                .sink(log)
                .build();
        e.rollInitiative();
        e.runRound();
        e.runRound();
        // The last three answers are the second round's: the dragon's two, and the twin's before or after them.
        assertThat(seen).hasSize(5).contains(OptionalInt.of(10));
        List<Object> secondRound = seen.subList(2, 5);
        assertThat(secondRound).containsExactlyInAnyOrder(List.of(), List.of("saver"), List.of("saver"));
        assertThat(uses(log)).hasSize(1);
    }

    @Test
    void anOrdinarySaveActionKeepsCatchingACreatureThatSaved() {
        Combatant saver = hero("saver", EAST, SAVES);
        EventLog log = fight(3, api -> api.useSaveAction(FIRE_BREATH, EAST), dragon(FIRE_BREATH), saver);
        assertThat(uses(log)).containsExactly(use("action", 1, 10), use("action", 1, 10), use("action", 1, 10));
    }

    // ---- limits: Recharge and uses a day -------------------------------------------------------

    private static final int RECHARGE_MIN = 5;
    private static final SaveAction RECHARGING = limitedTo(dealing(FIRE_BREATH, flat(1), DamageType.FIRE), new Usage.Recharge(RECHARGE_MIN));

    private static List<CombatEvent> rechargesAndUses(EventLog log) {
        return log.events().stream().filter(e -> e instanceof CombatEvent.Recharge || e instanceof CombatEvent.AbilityUse).toList();
    }

    @Test
    void aRechargeActionIsSpentThenRollsAtTheStartOfEachTurnUntilItIsBack() {
        int rounds = 60;
        EventLog log = fight(rounds, api -> api.useSaveAction(RECHARGING, EAST), dragon(RECHARGING), sturdy("h0", EAST));

        // The same fight worked out by hand from the stream the engine names for the roll: the dragon breathes
        // whenever it can, and while the breath is spent it rolls once at the start of each of its turns.
        Rng d6s = stream("recharge:" + BREATH);
        List<CombatEvent> expected = new ArrayList<>();
        List<Integer> rolled = new ArrayList<>();
        boolean ready = true;
        for (int round = 1; round <= rounds; round++) {
            if (!ready) {
                int d6 = Dice.rollDie(d6s, 6);
                rolled.add(d6);
                ready = d6 >= RECHARGE_MIN;
                expected.add(new CombatEvent.Recharge(DRAGON, BREATH, d6, ready));
            }
            if (ready) {
                expected.add(use("action", 1, 1));
                ready = false;
            }
        }
        assertThat(rechargesAndUses(log)).isEqualTo(expected);
        // With this seed the rolls include a 4 and a 5, the faces either side of the threshold, so a threshold that is
        // off by one would show in the comparison above.
        assertThat(rolled).contains(RECHARGE_MIN - 1, RECHARGE_MIN);

        // Each roll is the first thing of the dragon's turn.
        List<CombatEvent> events = log.events();
        for (int i = 0; i < events.size(); i++) {
            if (events.get(i) instanceof CombatEvent.Recharge) {
                assertThat(events.get(i + 1)).isInstanceOfSatisfying(CombatEvent.Turn.class, t -> assertThat(t.id()).isEqualTo(DRAGON));
            }
        }
    }

    @Test
    void aSpentActionRollsOnATurnTheCreatureCannotAct() {
        int roundsStunned = 40;
        Combatant dragon = dragon(RECHARGING);
        EventLog log = new EventLog();
        Encounter e = encounter(log, api -> api.useSaveAction(RECHARGING, EAST), dragon, sturdy("h0", EAST));
        e.runRound();
        dragon.addCondition(Condition.STUNNED);
        for (int i = 0; i < roundsStunned; i++) {
            e.runRound();
        }

        // It rolls each round until the breath is back, and then no more: stunned, it cannot spend it again.
        Rng d6s = stream("recharge:" + BREATH);
        List<CombatEvent> expected = new ArrayList<>();
        expected.add(use("action", 1, 1));
        boolean ready = false;
        for (int round = 0; round < roundsStunned && !ready; round++) {
            int d6 = Dice.rollDie(d6s, 6);
            ready = d6 >= RECHARGE_MIN;
            expected.add(new CombatEvent.Recharge(DRAGON, BREATH, d6, ready));
        }
        // 40 rounds without a 5 or a 6 has a chance of (2/3)^40; with this seed it comes back, as the last event says.
        assertThat(expected.getLast()).isInstanceOfSatisfying(CombatEvent.Recharge.class, r -> assertThat(r.recharged()).isTrue());
        assertThat(rechargesAndUses(log)).isEqualTo(expected);
        assertThat(log.of(CombatEvent.Turn.class)).filteredOn(t -> t.id().equals(DRAGON)).hasSize(1);
    }

    @Test
    void aCreatureAtZeroHitPointsDoesNotRoll() {
        Combatant dragon = dragon(RECHARGING);
        // A second enemy keeps the fight going while the dragon is down.
        Combatant bystander = new Combatant(dragonSpec("bystander").position(new Cell(20, 20)).build());
        EventLog log = new EventLog();
        Encounter e = encounter(log, api -> api.useSaveAction(RECHARGING, EAST), dragon, sturdy("h0", EAST), bystander);
        e.runRound();
        dragon.setHp(0);
        // One more round only: a natural 20 on its death save would put it back on its feet for the round after.
        e.runRound();
        assertThat(log.of(CombatEvent.DeathSave.class)).extracting(CombatEvent.DeathSave::id).containsExactly(DRAGON);
        assertThat(uses(log)).hasSize(1);
        assertThat(log.of(CombatEvent.Recharge.class)).isEmpty();
    }

    @Test
    void aRechargeActionComesBackAtAboutTheRateOfItsThreshold() {
        int rounds = 3000;
        EventLog log = fight(rounds, api -> api.useSaveAction(RECHARGING, EAST), dragon(RECHARGING), sturdy("h0", EAST));
        List<CombatEvent.Recharge> rolls = log.of(CombatEvent.Recharge.class);
        long back = rolls.stream().filter(CombatEvent.Recharge::recharged).count();

        // The dragon breathes the moment it can, so the breath is spent at the start of every turn but the first.
        assertThat(rolls).hasSize(rounds - 1).allMatch(r -> r.recharged() == r.d6() >= RECHARGE_MIN);
        assertThat(uses(log)).hasSize((int) back + 1);
        // "Recharge 5-6" comes back on 2 faces of 6. Over 2,999 rolls the share has a standard deviation of
        // sqrt(1/3 * 2/3 / 2999) = 0.0086, so 0.04 is more than four of them, while a threshold off by one gives
        // 1/2 or 1/6, both about 0.17 away.
        assertThat((double) back / rolls.size()).isBetween(1.0 / 3 - 0.04, 1.0 / 3 + 0.04);
    }

    /**
     * The three events at the start of the turn on which a wounded, regrowing dragon first rolls for its spent breath:
     * the one before the roll, the roll, the one after. {@code stunnedBy} is who stuns it after the first round, or null.
     */
    private static List<CombatEvent> aroundTheFirstRoll(String stunnedBy) {
        Combatant dragon = new Combatant(dragonSpec(DRAGON, RECHARGING).features(List.of(Regrowth::new)).build());
        dragon.setHp(100);
        EventLog log = new EventLog();
        Encounter e = encounter(log, api -> api.useSaveAction(RECHARGING, EAST), dragon, sturdy("h0", EAST));
        e.runRound();
        if (stunnedBy != null) {
            dragon.applyEffect(EffectSpec.of(stunnedBy, "Stunning Strike", new Ending.Rounds(5), Condition.STUNNED));
        }
        e.runRound();
        List<CombatEvent> events = log.events();
        int roll = indexOf(events, 0, ev -> ev instanceof CombatEvent.Recharge);
        return events.subList(roll - 1, roll + 2);
    }

    @Test
    void atTheStartOfATurnItRegeneratesThenRollsThenTakesOrLosesTheTurn() {
        List<CombatEvent> acting = aroundTheFirstRoll(null);
        assertThat(acting.get(0)).isEqualTo(new CombatEvent.Heal(DRAGON, DRAGON, 10));
        assertThat(acting.get(1)).isInstanceOf(CombatEvent.Recharge.class);
        assertThat(acting.get(2)).isEqualTo(new CombatEvent.Turn(DRAGON, 2));

        List<CombatEvent> stunned = aroundTheFirstRoll("h0");
        assertThat(stunned.get(0)).isEqualTo(new CombatEvent.Heal(DRAGON, DRAGON, 10));
        assertThat(stunned.get(1)).isInstanceOf(CombatEvent.Recharge.class);
        assertThat(stunned.get(2)).isEqualTo(new CombatEvent.ControlDenied(DRAGON, "h0"));
    }

    @Test
    void severalSpentActionsRollInTheOrderTheCreatureListsThem() {
        SaveAction snort = named(costing(RECHARGING, Cost.BONUS_ACTION), SNORT);
        int[] turn = {0};
        // Listed snort first, spent breath first.
        EventLog log = fight(2, api -> {
            if (turn[0]++ == 0) {
                api.useSaveAction(RECHARGING, EAST);
                api.useSaveAction(snort, EAST);
            }
        }, dragon(snort, RECHARGING), sturdy("h0", EAST));
        assertThat(uses(log)).extracting(CombatEvent.AbilityUse::ability).containsExactly(BREATH, SNORT);
        assertThat(log.of(CombatEvent.Recharge.class)).extracting(CombatEvent.Recharge::ability).containsExactly(SNORT, BREATH);
    }

    @Test
    void aNewFightStartsWithEverySaveActionReadyAndNobodyImmune() {
        SaveAction gaze = limitedTo(onASuccess(FIRE_BREATH, true, true), new Usage.PerDay(1));
        Combatant dragon = dragon(gaze);
        Combatant saver = hero("saver", EAST, SAVES);
        // The same two creatures fight twice. What was spent and who became immune stayed with the first fight.
        for (int fight = 1; fight <= 2; fight++) {
            List<Object> seen = new ArrayList<>();
            fight(1, api -> {
                seen.add(api.useSaveAction(gaze, EAST));
                seen.add(api.availableSaveActions());
                seen.add(api.saveActionVictims(gaze, EAST));
            }, dragon, saver);
            assertThat(seen).as("fight %d", fight).containsExactly(OptionalInt.of(10), List.of(), List.of());
        }
        assertThat(saver.hp()).isEqualTo(HERO_HP - 20);
    }

    @Test
    void aPerDayActionRunsOutAndNeverRolls() {
        SaveAction breath = limitedTo(FIRE_BREATH, new Usage.PerDay(2));
        List<Object> seen = new ArrayList<>();
        EventLog log = fight(4, api -> {
            seen.add(api.availableSaveActions());
            seen.add(api.useSaveAction(breath, EAST));
        }, dragon(breath), sturdy("h0", EAST));
        assertThat(seen).containsExactly(
                List.of(breath), OptionalInt.of(FLAT),
                List.of(breath), OptionalInt.of(FLAT),
                List.of(), OptionalInt.empty(),
                List.of(), OptionalInt.empty());
        assertThat(rechargesAndUses(log)).containsExactly(use("action", 1, FLAT), use("action", 1, FLAT));
    }

    @Test
    void theAvailableSaveActionsAreItsOwnInOrderWithoutTheSpentOnes() {
        SaveAction snort = named(limitedTo(costing(FIRE_BREATH, Cost.BONUS_ACTION), new Usage.PerDay(1)), SNORT);
        SaveAction gout = named(FIRE_BREATH, "Gout");
        SaveAction once = limitedTo(FIRE_BREATH, new Usage.PerDay(1));
        List<Object> seen = new ArrayList<>();
        fight(2, api -> {
            seen.add(api.availableSaveActions());
            api.useSaveAction(snort, EAST);
            api.useSaveAction(once, EAST);
            // The action and the bonus action are gone, but that is not what this list is about.
            seen.add(api.availableSaveActions());
        }, dragon(snort, gout, once), sturdy("h0", EAST));
        assertThat(seen).containsExactly(List.of(snort, gout, once), List.of(gout), List.of(gout), List.of(gout));
    }

    @Test
    void twoCreaturesWithTheSameActionKeepTheirOwnCount() {
        SaveAction breath = limitedTo(FIRE_BREATH, new Usage.PerDay(1));
        Combatant twin = new Combatant(dragonSpec("twin", breath).position(new Cell(5, 6)).build());
        List<Object> dragons = new ArrayList<>();
        List<Object> twins = new ArrayList<>();
        Encounter e = Encounter.builder(Grid.open(30, 30), List.of(dragon(breath), twin, sturdy("h0", EAST)), new LabeledRandom(SEED))
                .policyFor(c -> switch (c.id()) {
                    case DRAGON -> api -> dragons.add(api.useSaveAction(breath, EAST));
                    // The twin holds its breath for a round, by which time the dragon has spent its own.
                    case "twin" -> api -> twins.add(twins.isEmpty() ? api.availableSaveActions() : api.useSaveAction(breath, EAST));
                    default -> TurnPolicy.IDLE;
                })
                .build();
        e.rollInitiative();
        e.runRound();
        e.runRound();
        assertThat(dragons).containsExactly(OptionalInt.of(FLAT), OptionalInt.empty());
        assertThat(twins).containsExactly(List.of(breath), OptionalInt.of(FLAT));
    }

    // ---- nothing changes for a creature that does not use one ----------------------------------

    private static final AttackProfile SWORD =
            AttackProfile.builder("Sword", AttackKind.MELEE, 6, Dice.of(1, 8, 3), DamageType.SLASHING).reachFt(5).build();

    /** Five rounds of a hero and a dragon trading blows, the dragon first doing {@code first} on each of its turns. */
    private static List<CombatEvent> exchange(CombatantSpec dragonSpec, TurnPolicy first) {
        Combatant dragon = new Combatant(dragonSpec);
        Combatant hero = new Combatant(heroSpec("h0", NEXT_TO_IT, FAILS).maxHp(10_000_000).attacks(List.of(SWORD)).build());
        EventLog log = new EventLog();
        Encounter e = Encounter.builder(Grid.open(30, 30), List.of(dragon, hero), new LabeledRandom(SEED))
                .policyFor(c -> c == dragon
                        ? api -> {
                            first.act(api);
                            api.attack(hero, CLAW);
                        }
                        : api -> api.attack(dragon, SWORD))
                .sink(log)
                .build();
        e.rollInitiative();
        for (int i = 0; i < 5; i++) {
            e.runRound();
        }
        return log.events();
    }

    @Test
    void aCreatureThatNeverUsesItsSaveActionsFightsExactlyAsOneWithoutAny() {
        SaveAction snort = named(limitedTo(costing(FIRE_BREATH, Cost.BONUS_ACTION), new Usage.PerDay(1)), SNORT);
        List<CombatEvent> carrying = exchange(dragonSpec(DRAGON, RECHARGING, snort).build(), TurnPolicy.IDLE);
        List<CombatEvent> without = exchange(dragonSpec(DRAGON).build(), TurnPolicy.IDLE);
        assertThat(carrying).isEqualTo(without);
        assertThat(carrying).filteredOn(e -> e instanceof CombatEvent.Attack).hasSize(10);
    }

    @Test
    void usingASaveActionLeavesEveryOtherRollAsItWas() {
        SaveAction snort = costing(FIRE_BREATH, Cost.BONUS_ACTION);
        List<CombatEvent> breathing = exchange(dragonSpec(DRAGON, snort).build(), api -> api.useSaveAction(snort, NEXT_TO_IT));
        List<CombatEvent> without = exchange(dragonSpec(DRAGON).build(), TurnPolicy.IDLE);
        assertThat(breathing).filteredOn(e -> e instanceof CombatEvent.AbilityUse).hasSize(5);
        // Take the new events out and the two logs are the same, attack roll for attack roll.
        assertThat(breathing.stream().filter(e -> !(e instanceof CombatEvent.AbilityUse)).toList()).isEqualTo(without);
    }
}
