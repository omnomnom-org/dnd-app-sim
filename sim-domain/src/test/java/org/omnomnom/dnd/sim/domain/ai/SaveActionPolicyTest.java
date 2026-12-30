package org.omnomnom.dnd.sim.domain.ai;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.omnomnom.dnd.sim.domain.combat.AttackKind;
import org.omnomnom.dnd.sim.domain.combat.AttackProfile;
import org.omnomnom.dnd.sim.domain.combat.AttackRoutine;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.CombatantSpec;
import org.omnomnom.dnd.sim.domain.combat.Encounter;
import org.omnomnom.dnd.sim.domain.combat.ExtraDamage;
import org.omnomnom.dnd.sim.domain.combat.Limits;
import org.omnomnom.dnd.sim.domain.combat.Rider;
import org.omnomnom.dnd.sim.domain.combat.SaveAction;
import org.omnomnom.dnd.sim.domain.combat.SaveAction.Cost;
import org.omnomnom.dnd.sim.domain.combat.SaveAction.TargetState;
import org.omnomnom.dnd.sim.domain.combat.SaveAction.Usage;
import org.omnomnom.dnd.sim.domain.combat.SpellMark;
import org.omnomnom.dnd.sim.domain.combat.TurnApi;
import org.omnomnom.dnd.sim.domain.combat.TurnPolicy;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.event.EventLog;
import org.omnomnom.dnd.sim.domain.combat.spell.Spell;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellKind;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellcastingSpec;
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
import org.omnomnom.dnd.sim.testsupport.Walks;

/**
 * How the policy plays a creature with actions that force saving throws for damage (a breath weapon): when it prefers
 * one to its attacks, where it aims, how far it closes in, and what it does with one that costs a bonus action.
 *
 * <p>Every creature is built by hand and no test depends on a lucky roll. Damage is a flat amount, a Dexterity save
 * bonus of -50 or +50 decides a saving throw whatever the d20 shows, and what the dragon did is read from the log,
 * where an attack is listed whether it hit or not. Unless a test says otherwise an attack is expected to hit half the
 * time ({@link SureBlow}), so that everything the policy compares is exact in binary: an attack is expected to deal half
 * its damage, and a save action half its damage to each creature it catches, or three quarters when a success halves it.
 */
class SaveActionPolicyTest {

    /** Everybody's Armor Class. By what the policy counts {@link SureBlow#even} hits it half the time. */
    private static final int AC = 15;
    private static final String DRAGON = "dragon";
    private static final String BREATH = "Breath";
    private static final String CLAW = "Claw";
    private static final String ROCK = "Rock";
    private static final String SNORT = "Snort";
    private static final String BOLT = "Bolt";
    private static final String ACTION = "action";
    private static final long SEED = 7;
    private static final int FAILS = -50;
    private static final int SAVES = 50;
    /** More Hit Points than a few rounds here can take away. */
    private static final int STURDY = 1000;
    private static final Cell LAIR = new Cell(10, 10);
    /** Next to the lair, to its east. */
    private static final Cell EAST = new Cell(11, 10);
    /** 10 ft east of the lair: behind {@link #EAST} in a cone aimed east, and still in reach of the claw. */
    private static final Cell FARTHER_EAST = new Cell(12, 10);
    /** Next to the lair, to its west. */
    private static final Cell WEST = new Cell(9, 10);
    /** 45 ft east of the lair. */
    private static final Cell FAR = new Cell(19, 10);

    private static final TurnPolicy POLICY = HalfSaves.told(TacticalPolicy.DEFAULT);
    /**
     * The same without the bonus for a target that this turn's attacks could finish. With the bonus a bystander with
     * hardly any Hit Points is always the creature the dragon goes for.
     */
    private static final TurnPolicy NO_FINISH_BONUS = HalfSaves.told(TacticalPolicy.create(new TacticsWeights(2, 1, 0.1, 0)));

    private static Dice flat(int amount) {
        return Dice.of(0, 1, amount);
    }

    /** A claw that reaches 10 ft. */
    private static AttackProfile claw(int damage) {
        return SureBlow.even(AC, CLAW, AttackKind.MELEE, damage, DamageType.SLASHING).reachFt(10).build();
    }

    private static AttackProfile rock(int damage) {
        return SureBlow.even(AC, ROCK, AttackKind.RANGED, damage, DamageType.BLUDGEONING)
                .rangeFt(60).rangeLongFt(240).build();
    }

    /**
     * An at-will action: a 30 ft cone, a Dexterity save against DC 15, a flat amount of Fire damage, none of it on a
     * success.
     */
    private static SaveAction breath(int damage) {
        return new SaveAction(BREATH, Cost.ACTION, new Area.Cone(30), Ability.DEX, 15, flat(damage), DamageType.FIRE,
                List.of(), false, false, new Usage.AtWill(), List.of(), null, null);
    }

    /** A bonus action: every opponent within 10 ft saves or takes a flat amount. */
    private static SaveAction snort(int damage) {
        return named(costing(over(breath(damage), new Area.Emanation(10)), Cost.BONUS_ACTION), SNORT);
    }

    private static SaveAction named(SaveAction a, String name) {
        return new SaveAction(name, a.cost(), a.area(), a.save(), a.dc(), a.damage(), a.damageType(), a.extraDamage(),
                a.halfOnSuccess(), a.immuneOnSuccess(), a.usage(), List.of(), null, null);
    }

    private static SaveAction costing(SaveAction a, Cost cost) {
        return new SaveAction(a.name(), cost, a.area(), a.save(), a.dc(), a.damage(), a.damageType(), a.extraDamage(),
                a.halfOnSuccess(), a.immuneOnSuccess(), a.usage(), List.of(), null, null);
    }

    private static SaveAction over(SaveAction a, Area area) {
        return new SaveAction(a.name(), a.cost(), area, a.save(), a.dc(), a.damage(), a.damageType(), a.extraDamage(),
                a.halfOnSuccess(), a.immuneOnSuccess(), a.usage(), List.of(), null, null);
    }

    private static SaveAction limitedTo(SaveAction a, Usage usage) {
        return new SaveAction(a.name(), a.cost(), a.area(), a.save(), a.dc(), a.damage(), a.damageType(), a.extraDamage(),
                a.halfOnSuccess(), a.immuneOnSuccess(), usage, List.of(), null, null);
    }

    private static SaveAction onASuccess(SaveAction a, boolean half, boolean immune) {
        return new SaveAction(a.name(), a.cost(), a.area(), a.save(), a.dc(), a.damage(), a.damageType(), a.extraDamage(),
                half, immune, a.usage(), List.of(), null, null);
    }

    private static SaveAction withExtra(SaveAction a, int coldDamage) {
        return new SaveAction(a.name(), a.cost(), a.area(), a.save(), a.dc(), a.damage(), a.damageType(),
                List.of(new ExtraDamage(flat(coldDamage), DamageType.COLD)), a.halfOnSuccess(), a.immuneOnSuccess(), a.usage(), List.of(), null, null);
    }

    /** A creature in the lair that moves 30 ft a turn, with these save actions and no attacks yet. */
    private static CombatantSpec.Builder dragonSpec(SaveAction... actions) {
        return CombatantSpec.builder(DRAGON, "Dragon", Side.ENEMY, 10, AbilityScores.of(20, 10, 18, 10, 12, 14), 18, STURDY)
                .saveActions(List.of(actions))
                .position(LAIR);
    }

    /** A dragon that makes one claw attack a turn for {@code clawDamage}, with these save actions. */
    private static Combatant dragon(int clawDamage, SaveAction... actions) {
        return new Combatant(dragonSpec(actions).attacks(List.of(claw(clawDamage))).build());
    }

    /** A dragon that each turn claws or, from farther away, throws a rock, either for {@code damage}. */
    private static Combatant clawOrRockDragon(int damage, SaveAction... actions) {
        AttackRoutine clawOrRock = new AttackRoutine(List.of(new AttackRoutine.Slot(List.of(claw(damage), rock(damage)))));
        return new Combatant(dragonSpec(actions)
                .attacks(List.of(claw(damage), rock(damage)))
                .routines(List.of(clawOrRock))
                .build());
    }

    /**
     * A dragon with a claw for 20 that also knows Bolt, a cantrip that deals 30 on a hit. The policy expects 18 of
     * the Bolt, which beats the claw's 10, so the Bolt is what this dragon would otherwise use.
     */
    private static Combatant boltCaster(SaveAction... actions) {
        Spell bolt = new Spell("bolt", BOLT, 0, Spell.CastingTime.ACTION, 120, false,
                SpellKind.AttackDamage.of((slot, level) -> flat(30), DamageType.FIRE));
        SpellcastingSpec casting = new SpellcastingSpec(Ability.CHA, List.of(), List.of(bolt), List.of(), false);
        return new Combatant(dragonSpec(actions).attacks(List.of(claw(20))).spellcasting(casting).build());
    }

    /** A hero that stands still and cannot attack. */
    private static Combatant hero(String id, Cell at, int hp, int dexSave) {
        return new Combatant(CombatantSpec.builder(id, id, Side.PARTY, 5, AbilityScores.allTens(), AC, hp)
                .saveBonuses(Map.of(Ability.DEX, dexSave))
                .position(at)
                .build());
    }

    /** A sturdy hero that fails every save. */
    private static Combatant hero(String id, Cell at) {
        return hero(id, at, STURDY, FAILS);
    }

    /** So many rounds in which the creature called "dragon" is played by {@code policy} and the rest stand still. */
    private static EventLog fight(int rounds, TurnPolicy policy, Combatant... all) {
        return fight(rounds, policy, () -> { /* nothing is set up by hand */ }, all);
    }

    /**
     * {@link #fight(int, TurnPolicy, Combatant...)} with the creatures rearranged by hand once the fight is built. No
     * fight starts with two creatures on one cell and the engine never puts two there, so a test of how the policy
     * values creatures on one cell starts them apart and moves them together here.
     */
    private static EventLog fight(int rounds, TurnPolicy policy, Runnable byHand, Combatant... all) {
        EventLog log = new EventLog();
        Encounter e = Encounter.builder(Grid.open(40, 40), List.of(all), new LabeledRandom(SEED))
                .policyFor(c -> c.id().equals(DRAGON) ? policy : TurnPolicy.IDLE)
                .sink(log)
                .build();
        byHand.run();
        e.rollInitiative();
        for (int i = 0; i < rounds; i++) {
            e.runRound();
        }
        return log;
    }

    /** One round with two heroes on the cell to the east, the second put there by hand once the fight is built. */
    private static EventLog roundWithBothToTheEast(Combatant dragon, Combatant first, Combatant second) {
        return fight(1, POLICY, () -> second.setPosition(EAST), dragon, first, second);
    }

    /** One round with the default policy. */
    private static EventLog round(Combatant... all) {
        return fight(1, POLICY, all);
    }

    /** What the dragon did with its actions and bonus actions, in order: each attack, spell and save action by name. */
    private static List<String> deeds(EventLog log) {
        return log.events().stream().map(SaveActionPolicyTest::deed).filter(Objects::nonNull).toList();
    }

    private static String deed(CombatEvent event) {
        return switch (event) {
            case CombatEvent.Attack a when a.attacker().equals(DRAGON) -> a.weapon();
            case CombatEvent.AbilityUse u when u.source().equals(DRAGON) -> u.ability();
            case CombatEvent.SpellCast s when s.caster().equals(DRAGON) -> s.spell();
            default -> null;
        };
    }

    private static List<CombatEvent.Move> moves(EventLog log) {
        return log.of(CombatEvent.Move.class).stream().filter(m -> m.id().equals(DRAGON)).toList();
    }

    /** Its walks before it does anything: where it goes to use its action, and not where it goes on to afterwards. */
    private static List<CombatEvent.Move> movesToAct(EventLog log) {
        List<CombatEvent> before = log.events().stream().takeWhile(event -> deed(event) == null).toList();
        return moves(log).stream().filter(before::contains).toList();
    }

    private static List<CombatEvent.AbilityUse> uses(EventLog log) {
        return log.of(CombatEvent.AbilityUse.class);
    }

    private static CombatEvent.AbilityUse breathed(int targets, int damage) {
        return new CombatEvent.AbilityUse(DRAGON, BREATH, ACTION, targets, damage, damage);
    }

    // ---- a save action or its attacks ----------------------------------------------------------

    @Test
    void itUsesASaveActionOnlyWhenThatIsWorthStrictlyMoreThanItsAttacks() {
        // A claw for 20 is expected to deal 10; a breath that spares on a success, half its damage.
        Combatant hero = hero("h0", EAST);
        EventLog log = round(dragon(20, breath(22)), hero);
        assertThat(deeds(log)).containsExactly(BREATH); // 11
        assertThat(uses(log)).containsExactly(breathed(1, 22));
        assertThat(hero.hp()).isEqualTo(STURDY - 22);

        assertThat(deeds(round(dragon(20, breath(20)), hero("h0", EAST)))).containsExactly(CLAW); // 10: no better
        assertThat(deeds(round(dragon(20, breath(18)), hero("h0", EAST)))).containsExactly(CLAW); // 9
    }

    @Test
    void itsAttacksAreWeighedAtTheChanceThatTheyHit() {
        // The breath is expected to deal 11. A claw that hits six times in ten is expected to deal 12, not 10.
        AttackProfile surer = SureBlow.usual(AC, CLAW, AttackKind.MELEE, 20, DamageType.SLASHING).reachFt(10).build();
        assertThat(deeds(round(new Combatant(dragonSpec(breath(22)).attacks(List.of(surer)).build()), hero("h0", EAST)))).containsExactly(CLAW);
        assertThat(deeds(round(new Combatant(dragonSpec(breath(26)).attacks(List.of(surer)).build()), hero("h0", EAST)))).containsExactly(BREATH);
    }

    /** Two claws for 20 are expected to deal 20 between them. */
    @ParameterizedTest
    @CsvSource({"40, Claw", "42, Breath"})
    void itIsWeighedAgainstEveryAttackOfTheTurn(int breath, String deed) {
        Combatant dragon = new Combatant(dragonSpec(breath(breath)).attacks(List.of(claw(20))).extraAttacks(1).build());
        assertThat(deeds(round(dragon, hero("h0", EAST)))).containsOnly(deed);
    }

    /** A rock for 20 is expected to deal 10, and beside an enemy, where two rolls have to hit, 5. The breath is worth 6. */
    @ParameterizedTest
    @CsvSource({"12, Rock", "11, Breath"})
    void aShotBesideAnEnemyIsWeighedAsTheShotItIs(int x, String deed) {
        Combatant dragon = new Combatant(dragonSpec(breath(12)).attacks(List.of(rock(20))).build());
        assertThat(deeds(round(dragon, hero("h0", new Cell(x, 10))))).containsExactly(deed);
    }

    @Test
    void theValueCountsEveryOpponentTheAreaCatches() {
        // 6 expected from each creature caught, against 10 from the claw.
        assertThat(deeds(round(dragon(20, breath(12)), hero("h0", EAST)))).containsExactly(CLAW);

        EventLog log = round(dragon(20, breath(12)), hero("h0", EAST), hero("h1", FARTHER_EAST));
        assertThat(deeds(log)).containsExactly(BREATH);
        assertThat(uses(log)).containsExactly(breathed(2, 24));
    }

    @Test
    void aSingleTargetActionIsWorthOneCreatureHoweverManyShareTheCell() {
        // Two heroes on one cell. Only a fight set up by hand can look like this: the second starts elsewhere and is
        // put on the cell once the fight is built.
        Cell apart = new Cell(0, 0);
        // 6 expected of the one creature a single-target action affects, against 10 from the claw: two heroes on one
        // cell do not make it worth 12.
        SaveAction sting = over(breath(12), new Area.Single(30));
        EventLog clawed = roundWithBothToTheEast(dragon(20, sting), hero("h0", EAST), hero("h1", apart));
        assertThat(deeds(clawed)).containsExactly(CLAW);
        assertThat(uses(clawed)).isEmpty();

        // The same damage in a cone catches both of them, and is worth 12.
        EventLog breathed = roundWithBothToTheEast(dragon(20, breath(12)), hero("h0", EAST), hero("h1", apart));
        assertThat(deeds(breathed)).containsExactly(BREATH);
        assertThat(uses(breathed)).containsExactly(breathed(2, 24));

        // A single-target action that is worth more than the claw on one creature is used, on one creature.
        Combatant first = hero("h0", EAST);
        Combatant second = hero("h1", apart);
        EventLog stung = roundWithBothToTheEast(dragon(20, over(breath(22), new Area.Single(30))), first, second);
        assertThat(uses(stung)).containsExactly(breathed(1, 22));
        assertThat(first.hp()).isEqualTo(STURDY - 22);
        assertThat(second.hp()).isEqualTo(STURDY);
    }

    /**
     * A spell for two creatures goes at the two it is worth the most against: here those with the most Hit Points left of the
     * 30 it does, wherever they stand. With a claw for 20 it is worth 15 and 10 against 10; with one aim it was 15.
     */
    @Test
    void aSpellForTwoCreaturesGoesAtTheTwoItIsWorthTheMostAgainst() {
        SaveAction bolts = over(breath(30), new Area.Single(120, 2)).cast(SpellMark.at(2));
        Combatant weak = hero("h0", EAST, 5, FAILS);
        Combatant second = hero("h1", FAR, 10, FAILS);
        Combatant best = hero("h2", WEST);
        EventLog log = round(dragon(49, bolts), weak, second, best);
        assertThat(log.of(CombatEvent.SpellCast.class)).containsExactly(new CombatEvent.SpellCast(DRAGON, BREATH, 2, 2, 60, 40, 0));
        assertThat(weak.hp()).isEqualTo(5);
        assertThat(second.isConscious()).isFalse();
        // The claw's half of 50 is as much as the two together, and one of them alone less.
        assertThat(deeds(round(dragon(50, bolts), hero("h0", EAST, 5, FAILS), hero("h1", FAR, 10, FAILS), hero("h2", WEST)))).containsExactly(CLAW);
    }

    /** What makes a creature lose its next turn, or run, is worth that turn or two of them, as what keeps it from acting is. */
    @Test
    void aLostTurnAndAFlightAreWorthTheTurnsTheyTake() {
        Rider grovel = new Rider(Set.of(), Rider.Until.END_OF_TARGET_TURN, null, Limits.NONE.compelling(Limits.Compulsion.GROVEL), null, false);
        Rider flight = new Rider(Set.of(Condition.FRIGHTENED), Rider.Until.MINUTE, null, Limits.NONE.compelling(Limits.Compulsion.FLIGHT), null, false);
        // The hero strikes for 50 and is expected to hit six times in ten: half of the 30 for one turn is 15, for two it is 30.
        for (Map.Entry<Rider, Integer> worth : Map.of(grovel, 15, flight, 30).entrySet()) {
            SaveAction word = new SaveAction("Word", Cost.ACTION, new Area.Single(60), Ability.DEX, 15, null, null, List.of(), false, false,
                    new Usage.AtWill(), List.of(worth.getKey()), null, SpellMark.at(1));
            assertThat(deeds(round(dragon(2 * worth.getValue() - 2, word), swordsman()))).containsExactly("Word");
            assertThat(deeds(round(dragon(2 * worth.getValue(), word), swordsman()))).containsExactly(CLAW);
        }
    }

    private static Combatant swordsman() {
        return new Combatant(CombatantSpec.builder("h0", "h0", Side.PARTY, 5, AbilityScores.allTens(), 15, STURDY)
                .saveBonuses(Map.of(Ability.DEX, FAILS)).attacks(List.of(claw(50))).position(EAST).build());
    }

    @Test
    void anOpponentCountsForNoMoreThanTheHitPointsItHasLeft() {
        // 6 from the sturdy hero, and from the other no more than it has left: 9, 10 and 11 against the claw's 10.
        assertThat(deeds(round(dragon(20, breath(12)), hero("h0", EAST), hero("h1", FARTHER_EAST, 3, FAILS))))
                .containsExactly(CLAW);
        assertThat(deeds(round(dragon(20, breath(12)), hero("h0", EAST), hero("h1", FARTHER_EAST, 4, FAILS))))
                .containsExactly(CLAW);
        assertThat(deeds(round(dragon(20, breath(12)), hero("h0", EAST), hero("h1", FARTHER_EAST, 5, FAILS))))
                .containsExactly(BREATH);
    }

    @Test
    void aSuccessThatHalvesTheDamageMakesTheActionWorthMore() {
        // 16 damage: 8 is expected when a success spares, 12 when it halves, against the claw's 10.
        assertThat(deeds(round(dragon(20, breath(16)), hero("h0", EAST)))).containsExactly(CLAW);
        assertThat(deeds(round(dragon(20, onASuccess(breath(16), true, false)), hero("h0", EAST)))).containsExactly(BREATH);
        // A success that halves counts for half, three quarters of the damage in all: 9.75 of 13, and 10.5 of 14.
        assertThat(deeds(round(dragon(20, onASuccess(breath(13), true, false)), hero("h0", EAST)))).containsExactly(CLAW);
        assertThat(deeds(round(dragon(20, onASuccess(breath(14), true, false)), hero("h0", EAST)))).containsExactly(BREATH);
    }

    @Test
    void theValueCountsEveryComponentOfTheDamage() {
        // 12 Fire is expected to deal 6; with 10 Cold on top, 11.
        assertThat(deeds(round(dragon(20, breath(12)), hero("h0", EAST)))).containsExactly(CLAW);
        assertThat(deeds(round(dragon(20, withExtra(breath(12), 10)), hero("h0", EAST)))).containsExactly(BREATH);
    }

    @Test
    void aCreatureWithNoAttacksStillUsesItsSaveAction() {
        Combatant unarmed = new Combatant(dragonSpec(breath(2)).build());
        Combatant hero = hero("h0", FAR);
        EventLog log = fight(2, POLICY, unarmed, hero);
        assertThat(moves(log)).containsExactly(Walks.straight(DRAGON, LAIR, new Cell(13, 10), 15));
        assertThat(deeds(log)).containsExactly(BREATH, BREATH);
        assertThat(hero.hp()).isEqualTo(STURDY - 4);
    }

    @Test
    void aSaveActionMustAlsoBeatTheSpellTheCreatureWouldOtherwiseCast() {
        // The Bolt is expected to deal 18, the claw 10. The hero is not beside it, where the Bolt would be worth less.
        assertThat(deeds(round(boltCaster(breath(30)), hero("h0", FARTHER_EAST)))).containsExactly(BOLT); // the breath: 15
        assertThat(deeds(round(boltCaster(breath(40)), hero("h0", FARTHER_EAST)))).containsExactly(BREATH); // 20
    }

    // ---- where it aims -------------------------------------------------------------------------

    @Test
    void itAimsWhereTheAreaIsWorthTheMost() {
        // The lone hero to the west is listed first, so its cell is the first aim weighed; the two to the east are
        // worth twice as much. It stands 35 ft from them, more than any cone of 30 ft covers at once.
        Combatant west = hero("west", new Cell(4, 10));
        Combatant east = hero("east", EAST);
        Combatant behindIt = hero("behind-it", FARTHER_EAST);
        EventLog log = round(dragon(2, breath(12)), west, east, behindIt);
        assertThat(uses(log)).containsExactly(breathed(2, 24));
        assertThat(west.hp()).isEqualTo(STURDY);
        assertThat(List.of(east, behindIt)).allSatisfy(h -> assertThat(h.hp()).isEqualTo(STURDY - 12));
    }

    @Test
    void itAimsByWhatTheAreaIsWorthNotByHowManyItCatches() {
        // Two heroes with 1 Hit Point each to the west are worth 2; one sturdy hero to the east is worth 6. No cone of
        // 30 ft takes it together with either of them, 35 ft off.
        Combatant w1 = hero("w1", new Cell(5, 10), 1, FAILS);
        Combatant w2 = hero("w2", new Cell(4, 10), 1, FAILS);
        Combatant east = hero("east", FARTHER_EAST);
        EventLog log = round(dragon(2, breath(12)), w1, w2, east);
        assertThat(uses(log)).containsExactly(breathed(1, 12));
        assertThat(east.hp()).isEqualTo(STURDY - 12);
        assertThat(List.of(w1, w2)).allSatisfy(h -> assertThat(h.isConscious()).isTrue());
    }

    @Test
    void theFirstOfEquallyGoodAimsWins() {
        // 40 ft apart, so that no cone of 30 ft takes both from anywhere.
        for (boolean westFirst : new boolean[] {true, false}) {
            Combatant west = hero("west", new Cell(6, 10));
            Combatant east = hero("east", new Cell(14, 10));
            Combatant dragon = dragon(2, breath(12));
            EventLog log = westFirst ? round(dragon, west, east) : round(dragon, east, west);
            assertThat(uses(log)).containsExactly(breathed(1, 12));
            assertThat(west.hp()).as("west first: %s", westFirst).isEqualTo(westFirst ? STURDY - 12 : STURDY);
            assertThat(east.hp()).as("west first: %s", westFirst).isEqualTo(westFirst ? STURDY : STURDY - 12);
        }
    }

    @Test
    void theCellOfAnOpponentBeyondTheAreaCanBeTheBestAim() {
        // Two heroes 15 ft away, one a little to either side of due east: a cone aimed at either misses the other. A
        // third stands due east and 75 ft away, far beyond the cone. Aimed at its cell, the cone catches the two.
        Combatant far = hero("far", new Cell(25, 10));
        EventLog log = round(dragon(2, breath(12)), hero("a", new Cell(13, 9)), hero("b", new Cell(13, 11)), far);
        assertThat(movesToAct(log)).isEmpty();
        assertThat(uses(log)).containsExactly(breathed(2, 24));
        assertThat(far.hp()).isEqualTo(STURDY);
    }

    @Test
    void anOpponentThatIsImmuneToTheActionCountsForNothing() {
        // A gaze that spares on a success and leaves whoever succeeded immune to it. 6 is expected from each creature
        // caught, against the claw's 10.
        SaveAction gaze = onASuccess(breath(12), false, true);
        EventLog log = fight(3, POLICY, dragon(20, gaze), hero("saver", EAST, STURDY, SAVES), hero("failer", FARTHER_EAST));
        // With both in it the gaze is worth 12. Once the saver is immune it is worth 6, though the saver still stands
        // in the cone.
        assertThat(deeds(log)).containsExactly(BREATH, CLAW, CLAW);
        assertThat(uses(log)).containsExactly(breathed(2, 12));
    }

    @Test
    void whenItsOnlyOpponentIsImmuneItAttacks() {
        SaveAction gaze = onASuccess(breath(30), false, true);
        Combatant saver = hero("saver", EAST, STURDY, SAVES);
        EventLog log = fight(3, POLICY, dragon(20, gaze), saver);
        // After the first round the only hero is immune and no aim catches anybody: the dragon claws.
        assertThat(deeds(log)).containsExactly(BREATH, CLAW, CLAW);
        assertThat(uses(log)).containsExactly(breathed(1, 0));
    }

    @Test
    void anActionThatCanNoLongerCatchItsTargetDoesNotOutrankOneThatCan() {
        // A gaze on one creature within 5 ft, expected to deal 15, to which a creature that succeeds is immune from
        // then on; a puff expected to deal 12; the claw, 10.
        SaveAction gaze = named(onASuccess(over(breath(30), new Area.Single(5)), false, true), "Gaze");
        SaveAction puff = named(breath(24), "Puff");
        EventLog log = fight(3, POLICY, dragon(20, gaze, puff), hero("saver", EAST, STURDY, SAVES));
        // Once the hero is immune the gaze catches nobody, and going closer to a hero that is already next to the
        // dragon would not help. It is worth nothing, so the puff is what the dragon weighs against its claw.
        assertThat(deeds(log)).containsExactly("Gaze", "Puff", "Puff");
    }

    // ---- how far it closes in ------------------------------------------------------------------

    @Test
    void itClosesInOnlyUntilItsTargetCanBeAimedAt() {
        // Each of these can be aimed at a creature 30 ft away. The burst would still cover one 50 ft away, but only
        // when aimed short of it, which the policy does not do.
        List<Area> areas = List.of(new Area.Sphere(20, 30), new Area.Cone(30), new Area.Line(30, 5), new Area.Emanation(30),
                new Area.Single(30));
        for (Area area : areas) {
            Combatant hero = hero("h0", FAR);
            EventLog log = round(dragon(2, over(breath(12), area)), hero);
            // From 45 ft away it comes 15 ft closer, though it could move 30 ft and its claw reaches only 10 ft.
            assertThat(movesToAct(log)).as("%s", area).containsExactly(Walks.straight(DRAGON, LAIR, new Cell(13, 10), 15));
            assertThat(uses(log)).as("%s", area).containsExactly(breathed(1, 12));
            assertThat(hero.hp()).as("%s", area).isEqualTo(STURDY - 12);
        }
    }

    @Test
    void fromOutOfReachTheActionIsValuedAgainstItsTargetAlone() {
        // Two heroes 45 ft away and 40 ft apart, so that the breath can catch only one of them from anywhere. From where the
        // dragon stands it counts its target alone (6 expected), less than the 10 of a rock: it goes in to claw, and
        // since its claw cannot reach this turn it throws the rock.
        EventLog log = round(clawOrRockDragon(20, breath(12)), hero("h0", FAR), hero("h1", new Cell(19, 18)));
        assertThat(moves(log)).containsExactly(Walks.straight(DRAGON, LAIR, new Cell(16, 10), 30));
        assertThat(deeds(log)).containsExactly(ROCK);
    }

    @Test
    void fromOutOfReachItsTargetCountsForNoMoreThanItHasLeft() {
        // The breath is expected to deal 15, against the 10 of a rock, but a target with 5 Hit Points is worth only 5.
        assertThat(deeds(round(clawOrRockDragon(20, breath(30)), hero("h0", FAR)))).containsExactly(BREATH);
        assertThat(deeds(round(clawOrRockDragon(20, breath(30)), hero("h0", FAR, 5, FAILS)))).containsExactly(ROCK);
    }

    // ---- and after it ----------------------------------------------------------------------------

    /** With its action it does the same 45 ft away, by a breath or by a spell; after either it walks its 30 ft for its next turn. */
    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void afterASpellOrABreathItClosesInForItsNextTurn(boolean spell) {
        SaveAction storm = over(breath(12), new Area.Sphere(20, 300));
        EventLog log = round(dragon(20, spell ? storm.cast(SpellMark.at(4)) : storm), hero("h0", FAR));
        assertThat(moves(log)).extracting(CombatEvent.Move::costFt).containsExactly(30);
        assertThat(log.of(CombatEvent.SpellCast.class)).hasSize(spell ? 1 : 0);
        assertThat(uses(log)).hasSize(spell ? 0 : 1);
    }

    /** It wanted the wounded one to the east, and has felled that one: the one to walk up to is the one to the west. */
    @Test
    void afterASpellItClosesInOnOneThatStillStands() {
        SaveAction bolt = over(breath(12), new Area.Single(300)).cast(SpellMark.at(2));
        Combatant wounded = hero("wounded", FAR, 12, FAILS);
        EventLog log = round(dragon(20, bolt), wounded, hero("sturdy", new Cell(1, 10)));
        assertThat(wounded.isConscious()).isFalse();
        assertThat(moves(log)).containsExactly(Walks.straight(DRAGON, LAIR, new Cell(4, 10), 30));
    }

    /** With nobody left to walk up to it stays. */
    @Test
    void afterASpellThatFellsTheLastItStays() {
        SaveAction bolt = over(breath(12), new Area.Single(300)).cast(SpellMark.at(2));
        EventLog log = round(dragon(20, bolt), hero("wounded", FAR, 5, FAILS));
        assertThat(log.of(CombatEvent.SpellCast.class)).hasSize(1);
        assertThat(moves(log)).isEmpty();
    }

    // ---- against attacks that it will not make -------------------------------------------------

    /** 45 ft away the claw reaches nobody this turn, however much it would do: any breath is better than none. */
    @Test
    void anAttackThatIsNotMadeIsWorthNothing() {
        EventLog log = round(dragon(200, breath(2)), hero("h0", FAR));
        assertThat(movesToAct(log)).containsExactly(Walks.straight(DRAGON, LAIR, new Cell(13, 10), 15));
        assertThat(deeds(log)).containsExactly(BREATH);
        assertThat(deeds(round(dragon(200, breath(2)), hero("h0", new Cell(18, 10))))).as("5 ft nearer").containsExactly(CLAW);
    }

    /** The three claws of a dragon's Multiattack, which moves 40 ft, and a breath that half of the damage gets past a save of. */
    private static Combatant dragonOfTheSeed(int attackBonus, int claw, int breath, int coneFt) {
        AttackProfile rend = SureBlow.builder(CLAW, AttackKind.MELEE, attackBonus, claw, DamageType.SLASHING).reachFt(10).build();
        AttackRoutine.Slot one = new AttackRoutine.Slot(List.of(rend));
        return new Combatant(dragonSpec(onASuccess(over(breath(breath), new Area.Cone(coneFt)), true, false)).speedFt(40)
                .attacks(List.of(rend)).extraAttacks(2).routines(List.of(new AttackRoutine(List.of(one, one, one)))).build());
    }

    private static Combatant armoured(String id, Cell at, int armorClass, int hp) {
        return new Combatant(CombatantSpec.builder(id, id, Side.PARTY, 5, AbilityScores.allTens(), armorClass, hp)
                .saveBonuses(Map.of(Ability.DEX, FAILS)).position(at).build());
    }

    /**
     * An adult white dragon and a wizard with 32 Hit Points. Its claws would be worth 48.6 at her, more than she has left, and
     * they reach 50 ft in a turn. The cone reaches 60: 5 ft farther off it breathes from where it stands.
     */
    @ParameterizedTest
    @CsvSource({"50, Claw", "55, Breath"})
    void itDoesNotWalkUpToWhomItCouldBreatheOn(int feet, String deed) {
        EventLog log = round(dragonOfTheSeed(11, 18, 54, 60), armoured("wizard", new Cell(10 + feet / 5, 10), 14, 32));
        assertThat(deeds(log)).containsOnly(deed);
        assertThat(moves(log)).hasSize(BREATH.equals(deed) ? 0 : 1);
    }

    /**
     * A young red dragon beside a fighter. It would rather have the wounded wizard, whom it cannot get to, and at whom its claws
     * would be worth 43.35. It will claw the fighter, and there they are worth 35.7 against an Armor Class of 17: less than the
     * 42 of its breath, which does not ask for the armor.
     */
    @ParameterizedTest
    @CsvSource({"17, Breath", "14, Claw"})
    void itWeighsItsAttacksAtWhomItWillAttack(int armorClass, String deed) {
        Combatant wizard = armoured("wizard", new Cell(21, 10), 14, STURDY);
        wizard.takeDamage(900);
        Combatant fighter = armoured("fighter", EAST, armorClass, STURDY);
        EventLog log = round(dragonOfTheSeed(10, 17, 56, 30), fighter, wizard);
        assertThat(deeds(log)).containsOnly(deed);
        assertThat(moves(log)).isEmpty();
        assertThat(fighter.hp()).isLessThan(STURDY);
    }

    /** A wounded hero 75 ft to the east, whom the dragon wants, and a sturdy one 35 ft to the west, whom it could claw. */
    private static List<Combatant> oneToWantAndOneToClaw() {
        Combatant wanted = hero("wanted", new Cell(25, 10));
        wanted.takeDamage(900);
        return List.of(wanted, hero("other", new Cell(3, 10)));
    }

    /**
     * The claw at the hero to the west is worth 10, and the breath 15 once it is near the wanted one, so the dragon goes east.
     * Its movement brings only a bystander with 5 Hit Points into the cone. From there the claw reaches nobody.
     */
    @Test
    void afterClosingInItsAttacksCountForWhatTheyDoFromThere() {
        List<Combatant> heroes = oneToWantAndOneToClaw();
        Combatant bystander = hero("bystander", new Cell(19, 10), 5, FAILS);
        EventLog log = fight(1, NO_FINISH_BONUS, dragon(20, RARE_BREATH), heroes.getFirst(), heroes.getLast(), bystander);
        assertThat(moves(log)).containsExactly(Walks.straight(DRAGON, LAIR, new Cell(16, 10), 30));
        assertThat(deeds(log)).containsExactly(BREATH);
        assertThat(bystander.isConscious()).isFalse();
    }

    /** The same without the bystander: it does not turn back to the one it could have clawed. */
    @Test
    void weighingItsAttacksDoesNotSettleWhomItAttacks() {
        List<Combatant> heroes = oneToWantAndOneToClaw();
        EventLog log = fight(1, NO_FINISH_BONUS, dragon(20, RARE_BREATH), heroes.getFirst(), heroes.getLast());
        assertThat(moves(log)).containsExactly(
                Walks.straight(DRAGON, LAIR, new Cell(16, 10), 30), Walks.straight(DRAGON, new Cell(16, 10), new Cell(22, 10), 30));
        assertThat(deeds(log)).isEmpty();
    }

    @Test
    void whenItCannotBringAnyoneIntoTheAreaItAttacksInstead() {
        // 100 ft away: two turns of moving before the cone reaches. The breath is worth more than an attack (15
        // against 10), so the dragon closes in for it each turn, and throws a rock while it cannot use it. After the breath it
        // walks on with the 20 ft it has left.
        EventLog log = fight(3, POLICY, clawOrRockDragon(20, breath(30)), hero("h0", new Cell(30, 10)));
        assertThat(deeds(log)).containsExactly(ROCK, ROCK, BREATH);
        assertThat(moves(log)).extracting(CombatEvent.Move::costFt).containsExactly(30, 30, 10, 20);
    }

    @Test
    void aDragonThatClosedInForItsBreathAndCouldNotUseItDashesOnFromWhereItStands() {
        // 100 ft away with nothing but a claw to fall back on: it walks its 30 ft for the cone, which reaches nobody,
        // and with its action still unspent Dashes 30 ft more from where that walk left it.
        EventLog log = fight(1, POLICY, dragon(20, breath(30)), hero("h0", new Cell(30, 10)));
        assertThat(moves(log)).containsExactly(
                Walks.straight(DRAGON, LAIR, new Cell(16, 10), 30), Walks.straight(DRAGON, new Cell(16, 10), new Cell(22, 10), 30));
        assertThat(log.of(CombatEvent.Dash.class)).containsExactly(new CombatEvent.Dash(DRAGON));
        assertThat(deeds(log)).isEmpty();
    }

    /** A 15 ft cone for 30 that comes back on a 6: expected to deal 15, against 10 from a claw or a rock for 20. */
    private static final SaveAction RARE_BREATH = limitedTo(over(breath(30), new Area.Cone(15)), new Usage.Recharge(6));

    @Test
    void afterClosingInItDoesNotSpendTheActionOnLessThanItsAttacksAreWorth() {
        // The wounded hero 75 ft away is the one the dragon goes for, and worth the breath. A turn's movement does not
        // bring that hero into the cone, only a bystander worth as many points as it has Hit Points: 1, or 10, which
        // is no more than the rock is worth. The dragon throws its rock. The bystander stands at the far end of the
        // cone, 15 ft from where the dragon stops and out of reach of its claw: a dragon that cannot get at the hero
        // it goes for claws an opponent it has in reach (MovementPolicyTest), and this test is about the breath.
        for (int bystanderHp : new int[] {1, 10}) {
            Combatant target = hero("target", new Cell(25, 10));
            target.takeDamage(900);
            Combatant bystander = hero("bystander", new Cell(19, 10), bystanderHp, FAILS);
            EventLog log = fight(1, NO_FINISH_BONUS, clawOrRockDragon(20, RARE_BREATH), target, bystander);
            assertThat(moves(log)).containsExactly(Walks.straight(DRAGON, LAIR, new Cell(16, 10), 30));
            assertThat(deeds(log)).as("bystander with %d", bystanderHp).containsExactly(ROCK);
            assertThat(log.of(CombatEvent.Attack.class)).extracting(CombatEvent.Attack::target).containsExactly("target");
            assertThat(bystander.hp()).isEqualTo(bystanderHp);
        }
    }

    @Test
    void afterClosingInItUsesTheActionOnWhoeverStillMakesItWorthMoreThanItsAttacks() {
        // As above, but the bystander is sturdy and so worth the breath's full 15.
        Combatant target = hero("target", new Cell(25, 10));
        target.takeDamage(900);
        Combatant bystander = hero("bystander", new Cell(18, 10));
        EventLog log = fight(1, NO_FINISH_BONUS, clawOrRockDragon(20, RARE_BREATH), target, bystander);
        assertThat(moves(log)).containsExactly(Walks.straight(DRAGON, LAIR, new Cell(16, 10), 30));
        assertThat(uses(log)).containsExactly(breathed(1, 30));
        assertThat(bystander.hp()).isEqualTo(STURDY - 30);
        assertThat(target.hp()).isEqualTo(STURDY - 900);
    }

    @Test
    void aCasterWeighsTheActionAgainAgainstTheSpellItWouldOtherwiseCast() {
        // A 15 ft breath expected to deal 20 to a creature, against 18 from the Bolt and 10 from the claw. The
        // wounded hero 75 ft away is worth closing in for, but a turn's movement brings only a bystander into the
        // cone, worth as many points as it has Hit Points.
        SaveAction breath = limitedTo(over(breath(40), new Area.Cone(15)), new Usage.Recharge(6));
        for (int bystanderHp : new int[] {12, 18, 19}) {
            Combatant target = hero("target", new Cell(25, 10));
            target.takeDamage(900);
            Combatant bystander = hero("bystander", new Cell(18, 10), bystanderHp, FAILS);
            EventLog log = fight(1, NO_FINISH_BONUS, boltCaster(breath), target, bystander);
            assertThat(moves(log)).containsExactly(Walks.straight(DRAGON, LAIR, new Cell(16, 10), 30));
            // It is the Bolt the breath has to beat, not the claw: 12 would be enough for that, and 18 is no better
            // than the Bolt. Only 19 is.
            assertThat(deeds(log)).as("bystander with %d", bystanderHp).containsExactly(bystanderHp > 18 ? BREATH : BOLT);
            assertThat(bystander.isConscious()).as("bystander with %d", bystanderHp).isEqualTo(bystanderHp <= 18);
        }
    }

    @Test
    void aTargetOneStepBeyondTheAreaIsStillWorthClosingInFor() {
        // 35 ft from a 30 ft cone: no aim catches the hero yet, and one step brings it in. The breath is expected to
        // deal 15, against the claw's 10.
        Combatant hero = hero("h0", new Cell(17, 10));
        EventLog log = round(dragon(20, breath(30)), hero);
        assertThat(movesToAct(log)).containsExactly(Walks.straight(DRAGON, LAIR, new Cell(11, 10), 5));
        assertThat(uses(log)).containsExactly(breathed(1, 30));
    }

    @Test
    void whatItCatchesFromWhereItStandsIsItsValueEvenWhenItsTargetAloneWouldBeWorthMore() {
        // The breath is expected to deal 15 to a creature. The hero in the cone has only 11 Hit Points, still more
        // than the claw's 10. The wounded hero the dragon would go for, 50 ft to the west, has 100 and would be worth
        // the full 15, but what the cone catches from where the dragon stands is what counts. The dragon moves only
        // 15 ft, so there is no place from which it could catch that one this turn.
        Combatant target = hero("target", new Cell(0, 10));
        target.takeDamage(900);
        Combatant near = hero("near", FARTHER_EAST, 11, FAILS);
        Combatant dragon = new Combatant(dragonSpec(breath(30)).attacks(List.of(claw(20))).speedFt(15).build());
        EventLog log = round(dragon, target, near);
        assertThat(movesToAct(log)).isEmpty();
        assertThat(uses(log)).extracting(CombatEvent.AbilityUse::targets).containsExactly(1);
        assertThat(near.isConscious()).isFalse();
        assertThat(target.hp()).isEqualTo(STURDY - 900);
    }

    @Test
    void anActionWorthMoreOnceCloseIsPreferredToOneWorthLessFromWhereItStands() {
        // 25 ft away. The ray catches the hero from where the dragon stands, for an expected 11. The burst reaches
        // 10 ft and is expected to deal 15 once the dragon is close. The claw: 10.
        SaveAction ray = named(breath(22), "Ray");
        SaveAction burst = named(over(breath(30), new Area.Emanation(10)), "Burst");
        for (Combatant dragon : List.of(dragon(20, ray, burst), dragon(20, burst, ray))) {
            EventLog log = round(dragon, hero("h0", new Cell(15, 10)));
            assertThat(moves(log)).containsExactly(Walks.straight(DRAGON, LAIR, new Cell(13, 10), 15));
            assertThat(deeds(log)).containsExactly("Burst");
        }
    }

    @Test
    void whenAnAimCatchesSomeoneFromWhereItStandsItUsesTheActionThereWithoutAStep() {
        // The wounded hero 50 ft to the west is the one the dragon would go for, and going for it would take the two
        // heroes to the east out of the cone. They are what gave the breath its value (12 expected, against the
        // claw's 10): it breathes on them from where it stands.
        Combatant target = hero("target", new Cell(0, 10));
        target.takeDamage(STURDY / 2);
        Combatant dragon = dragon(20, breath(12));
        EventLog log = round(dragon, target, hero("h0", new Cell(16, 10)), hero("h1", new Cell(16, 11)));

        assertThat(movesToAct(log)).isEmpty();
        assertThat(deeds(log)).containsExactly(BREATH);
        assertThat(uses(log)).containsExactly(breathed(2, 24));
        assertThat(target.hp()).isEqualTo(STURDY / 2);
        // Then it walks on: of those it could come at it goes for the pair's nearer one, 10 ft off for its claw.
        assertThat(moves(log)).hasSize(1);
    }

    @Test
    void afterClosingInItAimsWhereTheAreaIsWorthTheMostFromThere() {
        // A burst of 5 ft radius on a point within 30 ft, and nobody within 30 ft. The dragon goes for the wounded
        // hero, 45 ft to the east. 15 ft nearer, the pair to the south-east can be aimed at too, and a burst on
        // either of them catches both.
        SaveAction burst = over(breath(12), new Area.Sphere(5, 30));
        Combatant target = hero("target", FAR);
        target.takeDamage(STURDY / 2);
        Combatant x = hero("x", new Cell(19, 13));
        Combatant y = hero("y", new Cell(19, 14));
        EventLog log = round(dragon(2, burst), target, x, y);

        assertThat(movesToAct(log)).containsExactly(Walks.straight(DRAGON, LAIR, new Cell(13, 10), 15));
        assertThat(uses(log)).containsExactly(breathed(2, 24));
        assertThat(target.hp()).isEqualTo(STURDY / 2);
        assertThat(List.of(x, y)).allSatisfy(h -> assertThat(h.hp()).isEqualTo(STURDY - 12));
    }

    // ---- limits and several save actions -------------------------------------------------------

    @Test
    void aSpentActionIsNotConsidered() {
        // One breath a day. The hero next to the dragon has 12 Hit Points, which makes the breath worth 12 against the
        // claw's 10, and does not survive it.
        SaveAction once = limitedTo(breath(30), new Usage.PerDay(1));
        Combatant near = hero("near", EAST, 12, FAILS);
        EventLog log = fight(3, POLICY, dragon(20, once), near, hero("far", new Cell(25, 10)));
        assertThat(near.isConscious()).isFalse();
        // After the breath the dragon walks on towards the other hero, who is then 45 ft away. Were the spent breath still
        // weighed, it would first come within the cone's 30 ft for it, and go on from there: two moves on the second turn. It goes
        // straight in, with a Dash that brings the hero within reach of the claw for the third turn.
        assertThat(deeds(log)).containsExactly(BREATH, CLAW);
        assertThat(moves(log)).extracting(CombatEvent.Move::costFt).containsExactly(30, 35);
    }

    @Test
    void aRechargeActionIsUsedAgainOnlyOnceItIsBack() {
        int rounds = 40;
        SaveAction recharging = limitedTo(breath(30), new Usage.Recharge(5));
        EventLog log = fight(rounds, POLICY, dragon(20, recharging), hero("h0", EAST, 1_000_000, FAILS));

        // Follow the log: the breath is ready until it is used, and again when a Recharge roll at the start of a turn
        // says so. The dragon breathes on every turn it is ready and claws on every other.
        List<String> expected = new ArrayList<>();
        boolean ready = true;
        for (CombatEvent event : log.events()) {
            if (event instanceof CombatEvent.Recharge roll) {
                ready = roll.recharged();
            } else if (event instanceof CombatEvent.Turn turn && turn.id().equals(DRAGON)) {
                expected.add(ready ? BREATH : CLAW);
                ready = false;
            }
        }
        assertThat(deeds(log)).isEqualTo(expected).hasSize(rounds);
        // With this seed the breath comes back several times and stays away several times, so both turns are seen.
        assertThat(expected.stream().filter(BREATH::equals).count()).isGreaterThan(3);
        assertThat(expected.stream().filter(CLAW::equals).count()).isGreaterThan(3);
    }

    @Test
    void itUsesTheSaveActionThatIsWorthTheMostAndTheFirstOfEquals() {
        SaveAction spit = named(breath(22), "Spit");
        SaveAction roar = named(breath(30), "Roar");
        SaveAction hiss = named(breath(30), "Hiss");
        assertThat(deeds(round(dragon(20, spit, roar), hero("h0", EAST)))).containsExactly("Roar");
        assertThat(deeds(round(dragon(20, hiss, roar), hero("h0", EAST)))).containsExactly("Hiss");
        assertThat(deeds(round(dragon(20, roar, hiss), hero("h0", EAST)))).containsExactly("Roar");
    }

    @Test
    void onceItsBestSaveActionIsSpentItWeighsTheNextBest() {
        // Expected: 15 from the roar, once; 11 or 9 from the spit; 10 from the claw.
        SaveAction roar = named(limitedTo(breath(30), new Usage.PerDay(1)), "Roar");
        assertThat(deeds(fight(3, POLICY, dragon(20, roar, named(breath(22), "Spit")), hero("h0", EAST))))
                .containsExactly("Roar", "Spit", "Spit");
        assertThat(deeds(fight(3, POLICY, dragon(20, roar, named(breath(18), "Spit")), hero("h0", EAST))))
                .containsExactly("Roar", CLAW, CLAW);
    }

    // ---- a save action that costs a bonus action -----------------------------------------------

    @Test
    void aBonusActionSaveActionIsUsedAfterTheAction() {
        // Worth far more than the claw, but only actions are weighed against the attacks: the dragon does both.
        EventLog log = round(dragon(20, snort(100)), hero("h0", EAST));
        assertThat(deeds(log)).containsExactly(CLAW, SNORT);
        assertThat(uses(log)).containsExactly(new CombatEvent.AbilityUse(DRAGON, SNORT, "bonus-action", 1, 100, 100));

        assertThat(deeds(round(dragon(20, breath(30), snort(1)), hero("h0", EAST)))).containsExactly(BREATH, SNORT);
    }

    @Test
    void aBonusActionSaveActionIsUsedFromWhereTheCreatureEndsUpAndOnlyWhenItCatchesSomeone() {
        // 120 ft away: the dragon needs two turns, Dashing on both, to bring the hero within reach of its claw, 10 ft,
        // which is also as far as the snort goes. It has one snort a day, which it still has at the end of the second
        // turn, when the hero is near enough; the claw follows on the third, a turn without a Dash.
        SaveAction once = limitedTo(snort(5), new Usage.PerDay(1));
        EventLog log = fight(3, POLICY, dragon(20, once), hero("h0", new Cell(34, 10)));
        assertThat(moves(log)).extracting(CombatEvent.Move::costFt).containsExactly(60, 50);
        assertThat(deeds(log)).containsExactly(SNORT, CLAW);
    }

    @Test
    void itUsesTheBonusActionSaveActionThatIsWorthTheMostAndTheFirstOfEquals() {
        SaveAction stomp = named(snort(9), "Stomp");
        SaveAction thump = named(snort(5), "Thump");
        assertThat(deeds(round(dragon(20, snort(5), stomp), hero("h0", EAST)))).containsExactly(CLAW, "Stomp");
        assertThat(deeds(round(dragon(20, snort(5), thump), hero("h0", EAST)))).containsExactly(CLAW, SNORT);
        assertThat(deeds(round(dragon(20, thump, snort(5)), hero("h0", EAST)))).containsExactly(CLAW, "Thump");
    }

    @Test
    void aBonusActionSaveActionIsAimedWhereItIsWorthTheMost() {
        SaveAction puff = costing(breath(12), Cost.BONUS_ACTION);
        Combatant west = hero("west", WEST);
        EventLog log = round(dragon(20, puff), west, hero("east", EAST), hero("behind-it", FARTHER_EAST));
        assertThat(uses(log)).containsExactly(new CombatEvent.AbilityUse(DRAGON, BREATH, "bonus-action", 2, 24, 24));
        // The claw may have hurt the hero to the west; the puff did not.
        assertThat(west.hp()).isGreaterThanOrEqualTo(STURDY - 20);
    }

    // ---- a save action that asks something of its target ---------------------------------------

    private static SaveAction asking(SaveAction a, TargetState needs) {
        return new SaveAction(a.name(), a.cost(), a.area(), a.save(), a.dc(), a.damage(), a.damageType(), a.extraDamage(),
                a.halfOnSuccess(), a.immuneOnSuccess(), a.usage(), a.onFail(), needs, null);
    }

    /** "One creature within 5 feet that has the Prone condition": the claw comes first, so what it knocks down is trampled at once. */
    @Test
    void itTramplesWhomItsAttacksHaveJustKnockedDown() {
        SaveAction trample = asking(named(snort(20), "Trample"), TargetState.PRONE);
        AttackProfile sweep = SureBlow.even(AC, CLAW, AttackKind.MELEE, 20, DamageType.SLASHING).reachFt(10)
                .onHit(Rider.of(Condition.PRONE, Rider.Until.OPEN)).build();
        assertThat(deeds(round(new Combatant(dragonSpec(trample).attacks(List.of(sweep)).build()), hero("h0", EAST))))
                .containsExactly(CLAW, "Trample");
        assertThat(deeds(round(dragon(20, trample), hero("h0", EAST)))).containsExactly(CLAW);
    }

    /** 35 ft away, and the claw reaches 10: a squeeze worth more than the claw, for whom it holds, brings it no step nearer. */
    @Test
    void itDoesNotCloseInForAnActionThatItsTargetIsNotInTheStateFor() {
        SaveAction squeeze = named(over(breath(100), new Area.Single(5)), "Squeeze");
        Cell away = new Cell(LAIR.x() + 7, LAIR.y());
        EventLog log = round(dragon(20, asking(squeeze, TargetState.HELD_BY_SELF)), hero("h0", away));
        assertThat(moves(log)).extracting(CombatEvent.Move::costFt).containsExactly(25);
        assertThat(deeds(log)).containsExactly(CLAW);
        // The same squeeze for anybody is worth going nearer for.
        EventLog forAnybody = round(dragon(20, squeeze), hero("h0", away));
        assertThat(moves(forAnybody)).extracting(CombatEvent.Move::costFt).containsExactly(30);
        assertThat(deeds(forAnybody)).containsExactly("Squeeze");
    }

    // ---- nothing changes for a creature that never uses one ------------------------------------

    /**
     * Up to ten rounds of a monster with a Multiattack and these save actions against a swordsman and an archer, with
     * real dice, everyone played by {@code policy}.
     */
    private static List<CombatEvent> brawl(long seed, List<SaveAction> saveActions, TurnPolicy policy) {
        AttackProfile bite = AttackProfile.builder("Bite", AttackKind.MELEE, 7, Dice.of(2, 10, 4), DamageType.PIERCING)
                .reachFt(10).build();
        AttackProfile rend = AttackProfile.builder("Rend", AttackKind.MELEE, 7, Dice.of(1, 8, 4), DamageType.SLASHING)
                .reachFt(5).build();
        AttackProfile boulder = AttackProfile.builder("Boulder", AttackKind.RANGED, 7, Dice.of(2, 6, 4), DamageType.BLUDGEONING)
                .rangeFt(60).rangeLongFt(240).build();
        AttackProfile sword = AttackProfile.builder("Sword", AttackKind.MELEE, 7, Dice.of(1, 8, 4), DamageType.SLASHING)
                .reachFt(5).build();
        AttackProfile bow = AttackProfile.builder("Bow", AttackKind.RANGED, 7, Dice.of(1, 8, 3), DamageType.PIERCING)
                .rangeFt(150).rangeLongFt(600).build();
        AttackRoutine biteAndRend = new AttackRoutine(List.of(
                new AttackRoutine.Slot(List.of(bite)), new AttackRoutine.Slot(List.of(rend, boulder))));
        Combatant monster = new Combatant(
                CombatantSpec.builder(DRAGON, "Monster", Side.ENEMY, 8, AbilityScores.of(20, 12, 18, 6, 12, 8), AC, 120)
                        .attacks(List.of(bite, rend, boulder))
                        .extraAttacks(1)
                        .routines(List.of(biteAndRend))
                        .saveActions(saveActions)
                        .position(new Cell(4, 4))
                        .build());
        Combatant swordsman = new Combatant(
                CombatantSpec.builder("swordsman", "Swordsman", Side.PARTY, 5, AbilityScores.of(16, 12, 14, 10, 10, 10), 17, 50)
                        .attacks(List.of(sword))
                        .extraAttacks(1)
                        .position(new Cell(14, 6))
                        .build());
        Combatant archer = new Combatant(
                CombatantSpec.builder("archer", "Archer", Side.PARTY, 5, AbilityScores.of(10, 16, 12, 10, 12, 10), 14, 40)
                        .attacks(List.of(bow))
                        .extraAttacks(1)
                        .position(new Cell(22, 14))
                        .build());
        EventLog log = new EventLog();
        Encounter.builder(Grid.open(30, 30), List.of(monster, swordsman, archer), new LabeledRandom(seed))
                .policyFor(c -> policy)
                .sink(log)
                .build()
                .run(10);
        return List.copyOf(log.events());
    }

    @Test
    void saveActionsThatAreNeverUsedLeaveAFightExactlyAsItWas() {
        // An action expected to deal less than a point to each creature caught: never more than the attacks. And a
        // bonus action on one creature within a foot, which on a grid of 5 ft squares is nobody.
        SaveAction feeble = onASuccess(breath(1), true, false);
        SaveAction outOfReach = named(costing(over(breath(50), new Area.Single(1)), Cost.BONUS_ACTION), "Touch");
        for (long seed = 1; seed <= 5; seed++) {
            List<CombatEvent> without = brawl(seed, List.of(), TacticalPolicy.DEFAULT);
            assertThat(brawl(seed, List.of(feeble, outOfReach), TacticalPolicy.DEFAULT)).as("seed %d", seed).isEqualTo(without);
            // The fights are real ones: the monster moves, attacks and is attacked.
            assertThat(without).anyMatch(e -> e instanceof CombatEvent.Move m && m.id().equals(DRAGON));
            assertThat(without).anyMatch(e -> e instanceof CombatEvent.Attack a && a.attacker().equals(DRAGON));
            assertThat(without).anyMatch(e -> e instanceof CombatEvent.Attack a && a.target().equals(DRAGON));
        }
    }

    /** The policy, with the name of every call it makes on the turn API written down, turn by turn. */
    private static TurnPolicy recording(TurnPolicy policy, List<List<String>> turns) {
        return api -> {
            List<String> calls = new ArrayList<>();
            turns.add(calls);
            policy.act((TurnApi) Proxy.newProxyInstance(TurnApi.class.getClassLoader(), new Class<?>[] {TurnApi.class},
                    (proxy, method, args) -> {
                        calls.add(method.getName());
                        return method.invoke(api, args);
                    }));
        };
    }

    private static long count(List<String> calls, String method) {
        return calls.stream().filter(method::equals).count();
    }

    @Test
    void aCreatureWithoutSaveActionsIsAskedWhichItHasAndNoMore() {
        List<List<String>> turns = new ArrayList<>();
        List<CombatEvent> recorded = brawl(1, List.of(), recording(TacticalPolicy.DEFAULT, turns));
        assertThat(recorded).isEqualTo(brawl(1, List.of(), TacticalPolicy.DEFAULT));
        assertThat(turns).hasSizeGreaterThan(10).allSatisfy(calls -> {
            // It is asked once before its action and once after, and that is all the policy does about save actions:
            // nobody is aimed at, nothing is used, and the opponents are read once a turn, as they always were.
            assertThat(count(calls, "availableSaveActions")).isEqualTo(2);
            assertThat(calls).doesNotContain("saveActionVictims", "useSaveAction");
            assertThat(count(calls, "enemies")).isEqualTo(1);
        });
    }
}
