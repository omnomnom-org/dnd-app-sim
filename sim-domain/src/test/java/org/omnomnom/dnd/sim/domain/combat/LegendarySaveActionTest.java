package org.omnomnom.dnd.sim.domain.combat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.omnomnom.dnd.sim.domain.combat.SaveAction.Cost;
import org.omnomnom.dnd.sim.domain.combat.SaveAction.Usage;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.event.EventLog;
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
import org.omnomnom.dnd.sim.testsupport.Walks;

/**
 * Legendary options that are a save action, and options that can be taken once a round. Nobody acts on their own turn
 * here, so everything the boss does is a legendary action. The boss wins initiative by a wide margin, so in each
 * round it has one chance after each hero's turn, in the order the heroes rolled.
 */
class LegendarySaveActionTest {

    private static final String BOSS = "boss";
    private static final String BURST = "Burst";
    private static final Cell THRONE = new Cell(10, 10);
    private static final int HERO_HP = 200;
    private static final int FAILS = -50;
    private static final int SAVES = 50;

    /** 2d6+4: 11 on average. */
    private static final AttackProfile CLAW = LegendaryActionsTest.CLAW;
    private static final LegendaryOption POUNCE = new LegendaryOption("Pounce", List.of(CLAW), 20, true);

    /** A legendary burst of flat Cold damage within 10 ft of the boss: Constitution save, nothing on a success, at will. */
    private static SaveAction burst(int damage) {
        return new SaveAction(BURST, Cost.LEGENDARY, new Area.Emanation(10), Ability.CON, 15, Dice.of(0, 1, damage),
                DamageType.COLD, List.of(), false, false, new Usage.AtWill(), List.of(), null, null);
    }

    /** The same on one creature within 30 ft. */
    private static SaveAction bolt(int damage) {
        SaveAction a = burst(damage);
        return new SaveAction(a.name(), a.cost(), new Area.Single(30), a.save(), a.dc(), a.damage(), a.damageType(), a.extraDamage(),
                a.halfOnSuccess(), a.immuneOnSuccess(), a.usage(), List.of(), null, null);
    }

    private static SaveAction named(SaveAction a, String name) {
        return new SaveAction(name, a.cost(), a.area(), a.save(), a.dc(), a.damage(), a.damageType(), a.extraDamage(),
                a.halfOnSuccess(), a.immuneOnSuccess(), a.usage(), List.of(), null, null);
    }

    private static SaveAction limitedTo(SaveAction a, Usage usage) {
        return new SaveAction(a.name(), a.cost(), a.area(), a.save(), a.dc(), a.damage(), a.damageType(), a.extraDamage(),
                a.halfOnSuccess(), a.immuneOnSuccess(), usage, List.of(), null, null);
    }

    private static CombatantSpec.Builder bossSpec(String id, int dex, Cell at, int legendaryActions, LegendaryOption... options) {
        return CombatantSpec.builder(id, "Boss", Side.ENEMY, 1, AbilityScores.of(20, dex, 18, 10, 12, 14), 18, 300)
                .attacks(List.of(CLAW))
                .legendaryActions(legendaryActions)
                .legendaryOptions(List.of(options))
                .position(at);
    }

    private static CombatantSpec.Builder bossSpec(int legendaryActions, LegendaryOption... options) {
        // A Dexterity of 100 puts its initiative above anything a hero can roll.
        return bossSpec(BOSS, 100, THRONE, legendaryActions, options);
    }

    private static Combatant boss(int legendaryActions, LegendaryOption... options) {
        return new Combatant(bossSpec(legendaryActions, options).build());
    }

    private static Combatant hero(String id, Cell at, int conSave) {
        return new Combatant(CombatantSpec.builder(id, id, Side.PARTY, 11, AbilityScores.allTens(), 16, HERO_HP)
                .saveBonuses(Map.of(Ability.CON, conSave))
                .position(at)
                .build());
    }

    private static Encounter encounter(EventLog log, Combatant... all) {
        Encounter e = Encounter.builder(Grid.open(30, 30), List.of(all), new LabeledRandom(5)).sink(log).build();
        e.rollInitiative();
        return e;
    }

    /** So many rounds in which nobody acts on their own turn. */
    private static EventLog idleRounds(int rounds, Combatant... all) {
        return idleRounds(rounds, () -> { /* nothing is set up by hand */ }, all);
    }

    /**
     * {@link #idleRounds(int, Combatant...)} with the creatures rearranged by hand once the fight is built. No fight
     * starts with two creatures on one cell and the engine never puts two there, so a test of what a save action does
     * to creatures on one cell starts them apart and moves them together here.
     */
    private static EventLog idleRounds(int rounds, Runnable byHand, Combatant... all) {
        EventLog log = new EventLog();
        Encounter e = encounter(log, all);
        byHand.run();
        for (int i = 0; i < rounds; i++) {
            e.runRound();
        }
        return log;
    }

    private static List<CombatEvent.AbilityUse> uses(EventLog log) {
        return log.of(CombatEvent.AbilityUse.class);
    }

    private static CombatEvent.AbilityUse burstOn(int targets, int damage) {
        return new CombatEvent.AbilityUse(BOSS, BURST, "legendary", targets, damage, damage);
    }

    // ---- a boss that is charmed ------------------------------------------------------------------

    /** Of two that a cone would catch alike it takes the first, unless that one has charmed it: nothing is aimed at a charmer. */
    @Test
    void aCharmedBossAimsNoLegendaryActionAtItsCharmer() {
        SaveAction a = burst(8);
        SaveAction cone = new SaveAction(BURST, a.cost(), new Area.Cone(30), a.save(), a.dc(), a.damage(), a.damageType(), a.extraDamage(),
                a.halfOnSuccess(), a.immuneOnSuccess(), a.usage(), List.of(), null, null);
        for (boolean charmed : new boolean[] {false, true}) {
            Combatant b = boss(1, LegendaryOption.of(cone, false));
            Combatant charmer = hero("charmer", new Cell(13, 10), FAILS);
            Combatant other = hero("other", new Cell(6, 10), FAILS);
            if (charmed) {
                b.applyEffect(EffectSpec.of("charmer", "Charm", Ending.OPEN, Condition.CHARMED));
            }
            EventLog log = idleRounds(1, b, charmer, other);
            assertThat(uses(log)).containsExactly(burstOn(1, 8));
            assertThat(charmer.hp()).isEqualTo(charmed ? HERO_HP : HERO_HP - 8);
            assertThat(other.hp()).isEqualTo(charmed ? HERO_HP - 8 : HERO_HP);
        }
    }

    /** Alone with its charmer it does nothing. */
    @Test
    void aBossWithNobodyLeftButItsCharmerKeepsItsLegendaryActions() {
        Combatant b = boss(3, POUNCE, LegendaryOption.of(burst(8), false), LegendaryOption.of(bolt(8), false));
        b.applyEffect(EffectSpec.of("charmer", "Charm", Ending.OPEN, Condition.CHARMED));
        EventLog log = idleRounds(1, b, hero("charmer", new Cell(11, 10), FAILS));
        assertThat(uses(log)).isEmpty();
        assertThat(log.of(CombatEvent.Legendary.class)).isEmpty();
        assertThat(b.legendaryRemaining()).isEqualTo(3);
    }

    // ---- choosing between a save action and an attack ------------------------------------------

    @Test
    void aBossSpendsALegendaryActionOnASaveActionThatIsWorthMoreThanItsAttack() {
        Combatant b = boss(3, POUNCE, LegendaryOption.of(burst(8), false));
        Combatant west = hero("west", new Cell(9, 10), FAILS);
        Combatant east = hero("east", new Cell(11, 10), FAILS);
        EventLog log = idleRounds(1, b, west, east);
        // Two heroes within 10 ft: 8 each is worth 16, more than a claw's 11. One use after each hero's turn.
        assertThat(uses(log)).containsExactly(burstOn(2, 16), burstOn(2, 16));
        assertThat(log.of(CombatEvent.Legendary.class)).isEmpty();
        assertThat(log.of(CombatEvent.Move.class)).isEmpty();
        assertThat(List.of(west, east)).allSatisfy(h -> assertThat(h.hp()).isEqualTo(HERO_HP - 16));
        assertThat(b.legendaryRemaining()).isEqualTo(1);
    }

    /** An attack it would have to walk for is no option while it lies there: it does what it can instead. */
    @Test
    void aBossThatLiesProneDoesNotCountOnAWalkItCannotMake() {
        Combatant b = boss(3, POUNCE, LegendaryOption.of(bolt(3), false));
        Combatant away = hero("away", new Cell(14, 10), FAILS); // 20 ft: a pounce, worth 11, or a bolt, worth 3
        EventLog upright = idleRounds(1, b, away);
        assertThat(upright.of(CombatEvent.Legendary.class)).hasSize(1);
        assertThat(uses(upright)).isEmpty();

        Combatant prone = boss(3, POUNCE, LegendaryOption.of(bolt(3), false));
        prone.addCondition(Condition.PRONE);
        EventLog lying = idleRounds(1, prone, hero("away", new Cell(14, 10), FAILS));
        assertThat(lying.of(CombatEvent.Legendary.class)).isEmpty();
        assertThat(lying.of(CombatEvent.Move.class)).isEmpty();
        assertThat(uses(lying)).containsExactly(burstOn(1, 3));
    }

    @Test
    void aBossKeepsToItsAttackWhenTheSaveActionIsWorthLess() {
        Combatant b = boss(3, POUNCE, LegendaryOption.of(burst(8), false));
        Combatant near = hero("near", new Cell(11, 10), FAILS);
        Combatant far = hero("far", new Cell(25, 10), FAILS); // out of the burst, and too far to pounce on
        EventLog log = idleRounds(1, b, near, far);
        // One hero within 10 ft: 8 is worth less than a claw's 11.
        assertThat(uses(log)).isEmpty();
        assertThat(log.of(CombatEvent.Legendary.class)).hasSize(2).allMatch(l -> l.source().equals(BOSS) && l.target().equals("near"));
        assertThat(b.legendaryRemaining()).isEqualTo(1);
    }

    @Test
    void aSingleTargetOptionIsWorthOneCreatureHoweverManyShareTheCell() {
        Cell next = new Cell(11, 10);
        Cell apart = new Cell(0, 0);
        // Two heroes on one cell. Only a fight set up by hand can look like this: the second starts elsewhere and is
        // put on the cell once the fight is built.
        // 8 on one hero is worth less than a claw's 11, though two heroes stand on the cell it is aimed at.
        Combatant b = boss(3, POUNCE, LegendaryOption.of(bolt(8), false));
        Combatant alsoThere = hero("second", apart, FAILS);
        EventLog claws = idleRounds(1, () -> alsoThere.setPosition(next), b, hero("first", next, FAILS), alsoThere);
        assertThat(uses(claws)).isEmpty();
        assertThat(claws.of(CombatEvent.Legendary.class)).hasSize(2);

        // 12 is worth more than the claw, and it lands on one of them: the first in the roster.
        Combatant first = hero("first", next, FAILS);
        Combatant second = hero("second", apart, FAILS);
        EventLog bolts =
                idleRounds(1, () -> second.setPosition(next), boss(3, POUNCE, LegendaryOption.of(bolt(12), false)), first, second);
        assertThat(uses(bolts)).containsExactly(burstOn(1, 12), burstOn(1, 12));
        assertThat(bolts.of(CombatEvent.Legendary.class)).isEmpty();
        assertThat(first.hp()).isEqualTo(HERO_HP - 24);
        assertThat(second.hp()).isEqualTo(HERO_HP);
    }

    @Test
    void ofTwoOptionsWorthTheSameTheFirstListedWins() {
        // A flat 11 on one hero is worth exactly a claw's average.
        LegendaryOption burst = LegendaryOption.of(burst(11), false);
        assertThat(burst.saveAction().averageDamageTo(hero("h0", new Cell(11, 10), FAILS))).isEqualTo(CLAW.averageDamage());

        EventLog attackFirst = idleRounds(1, boss(3, POUNCE, burst), hero("h0", new Cell(11, 10), FAILS));
        assertThat(uses(attackFirst)).isEmpty();
        assertThat(attackFirst.of(CombatEvent.Legendary.class)).hasSize(1);

        EventLog burstFirst = idleRounds(1, boss(3, burst, POUNCE), hero("h0", new Cell(11, 10), FAILS));
        assertThat(uses(burstFirst)).containsExactly(burstOn(1, 11));
        assertThat(burstFirst.of(CombatEvent.Legendary.class)).isEmpty();
    }

    @Test
    void aBossAimsItsSaveActionWhereItCatchesTheMost() {
        // A ball of 5 ft radius on a point within 60 ft.
        SaveAction ball = new SaveAction(BURST, Cost.LEGENDARY, new Area.Sphere(5, 60), Ability.CON, 15, Dice.of(0, 1, 8),
                DamageType.COLD, List.of(), false, false, new Usage.AtWill(), List.of(), null, null);
        Combatant b = boss(3, LegendaryOption.of(ball, false));
        Combatant alone = hero("alone", new Cell(11, 10), FAILS); // the nearest, where an attack would go
        Combatant one = hero("one", new Cell(17, 10), FAILS);
        Combatant other = hero("other", new Cell(18, 10), FAILS);
        EventLog log = idleRounds(1, b, alone, one, other);
        // Three chances in the round, each on the pair standing together.
        assertThat(uses(log)).containsExactly(burstOn(2, 16), burstOn(2, 16), burstOn(2, 16));
        assertThat(alone.hp()).isEqualTo(HERO_HP);
        assertThat(List.of(one, other)).allSatisfy(h -> assertThat(h.hp()).isEqualTo(HERO_HP - 24));
    }

    @Test
    void aBossKeepsItsLegendaryActionWhenItsSaveActionCatchesNobody() {
        Combatant b = boss(3, LegendaryOption.of(burst(8), false));
        EventLog log = idleRounds(1, b, hero("far", new Cell(25, 10), FAILS));
        assertThat(uses(log)).isEmpty();
        assertThat(b.legendaryRemaining()).isEqualTo(3);
    }

    @Test
    void aSaveActionCostsOneLegendaryActionAndNeedsOne() {
        Combatant b = boss(1, LegendaryOption.of(burst(8), false));
        EventLog log = idleRounds(1, b, hero("h0", new Cell(9, 10), FAILS), hero("h1", new Cell(11, 10), FAILS));
        // Two chances in the round, one legendary action to spend.
        assertThat(uses(log)).containsExactly(burstOn(2, 16));
        assertThat(b.legendaryRemaining()).isZero();
    }

    @Test
    void aBossThatCannotActUsesNoSaveAction() {
        Combatant b = boss(3, LegendaryOption.of(burst(8), false));
        b.addCondition(Condition.STUNNED);
        EventLog log = idleRounds(1, b, hero("h0", new Cell(11, 10), FAILS));
        assertThat(uses(log)).isEmpty();
        assertThat(b.legendaryRemaining()).isEqualTo(3);
    }

    // ---- limits --------------------------------------------------------------------------------

    /**
     * What happens over two rounds to a boss with a claw and a burst that comes back on {@code min} or more: each
     * round, each burst, each claw, and each roll for the burst as "back" or "not back".
     */
    private static List<String> twoRoundsWithABurstThatComesBackOn(int min) {
        LegendaryOption burst = LegendaryOption.of(limitedTo(burst(20), new Usage.Recharge(min)), false);
        EventLog log = idleRounds(2, boss(3, burst, POUNCE), hero("h0", new Cell(9, 10), FAILS), hero("h1", new Cell(11, 10), FAILS));
        List<String> happened = new ArrayList<>();
        for (CombatEvent event : log.events()) {
            switch (event) {
                case CombatEvent.Round round -> happened.add("round");
                case CombatEvent.AbilityUse use -> happened.add("burst");
                case CombatEvent.Legendary attack -> happened.add("claw");
                case CombatEvent.Recharge roll -> happened.add(roll.recharged() ? "back" : "not back");
                default -> {
                    // turns, initiative and the claw's own events are not what this is about
                }
            }
        }
        return happened;
    }

    @Test
    void aSpentSaveActionIsNotAnOptionUntilItIsBack() {
        // The one roll of these two rounds, at the start of the boss's second turn, read from the stream the engine
        // names for it. With this seed it is neither a 1 nor a 6, so it brings back a burst that needs a 2 and leaves
        // spent one that needs a 6.
        int d6 = Dice.rollDie(new LabeledRandom(5).stream(BOSS + ":recharge:" + BURST), 6);
        assertThat(d6).isBetween(2, 5);
        // The burst (40 for two) beats a claw while it is there; spent, the boss falls back on the claw. It is rolled
        // for at the start of the boss's next turn and no sooner.
        assertThat(twoRoundsWithABurstThatComesBackOn(2)).containsExactly("round", "burst", "claw", "round", "back", "burst", "claw");
        assertThat(twoRoundsWithABurstThatComesBackOn(6)).containsExactly("round", "burst", "claw", "round", "not back", "claw", "claw");
    }

    @Test
    void theBossesOwnActionsRollBeforeThoseOfItsOptionsEachInTheOrderListed() {
        String breath = "Breath";
        String gust = "Gust";
        Usage recharge = new Usage.Recharge(6);
        SaveAction own = new SaveAction(breath, Cost.ACTION, new Area.Emanation(10), Ability.CON, 15, Dice.of(0, 1, 5),
                DamageType.COLD, List.of(), false, false, recharge, List.of(), null, null);
        // The gust is listed before the burst, and the burst, worth more, is spent before the gust.
        Combatant b = new Combatant(bossSpec(3,
                        LegendaryOption.of(named(limitedTo(burst(8), recharge), gust), false),
                        LegendaryOption.of(limitedTo(burst(20), recharge), false))
                .saveActions(List.of(own))
                .build());
        EventLog log = new EventLog();
        int[] turn = {0};
        Encounter e = Encounter.builder(Grid.open(30, 30),
                        List.of(b, hero("h0", new Cell(9, 10), FAILS), hero("h1", new Cell(11, 10), FAILS)), new LabeledRandom(5))
                // The boss holds its own breath for a round, so it is the last of the three to be spent.
                .policyFor(c -> c == b
                        ? api -> {
                            if (turn[0]++ > 0) {
                                api.useSaveAction(own, THRONE);
                            }
                        }
                        : TurnPolicy.IDLE)
                .sink(log)
                .build();
        e.rollInitiative();
        e.runRound();
        assertThat(uses(log)).extracting(CombatEvent.AbilityUse::ability).containsExactly(BURST, gust);
        assertThat(log.of(CombatEvent.Recharge.class)).isEmpty();
        e.runRound();
        e.runRound();
        // Second turn: the two options' actions, as listed. Third turn: all three are spent, whatever came back in
        // between having been used again at once, and the boss's own action rolls first.
        assertThat(log.of(CombatEvent.Recharge.class)).extracting(CombatEvent.Recharge::ability)
                .containsExactly(gust, BURST, breath, gust, BURST);
    }

    @Test
    void aPerDaySaveActionIsUsedThatManyTimesInAFight() {
        LegendaryOption burst = LegendaryOption.of(limitedTo(burst(8), new Usage.PerDay(3)), false);
        Combatant b = boss(3, burst);
        EventLog log = idleRounds(4, b, hero("h0", new Cell(9, 10), FAILS), hero("h1", new Cell(11, 10), FAILS));
        assertThat(uses(log)).hasSize(3);
        assertThat(log.of(CombatEvent.Recharge.class)).isEmpty();
        // Nothing else to spend them on: none was spent in the last round.
        assertThat(b.legendaryRemaining()).isEqualTo(3);
    }

    @Test
    void aCreatureThatSavedIsLeftAloneWhenTheActionMakesItImmune() {
        SaveAction gaze = new SaveAction(BURST, Cost.LEGENDARY, new Area.Emanation(10), Ability.CON, 15, Dice.of(0, 1, 8),
                DamageType.COLD, List.of(), false, true, new Usage.AtWill(), List.of(), null, null);
        Combatant b = boss(3, LegendaryOption.of(gaze, false));
        Combatant saver = hero("saver", new Cell(9, 10), SAVES);
        Combatant far = hero("far", new Cell(25, 10), FAILS);
        EventLog log = idleRounds(2, b, saver, far);
        // Used once on the hero in reach, who saved; after that the area covers nobody and the boss keeps its actions.
        assertThat(uses(log)).containsExactly(burstOn(1, 0));
        assertThat(b.legendaryRemaining()).isEqualTo(3);
    }

    // ---- once a round --------------------------------------------------------------------------

    @Test
    void anOptionForOnceARoundIsLeftOutUntilTheBossesNextTurn() {
        Combatant b = boss(3, LegendaryOption.of(burst(8), true), POUNCE);
        EventLog log = idleRounds(2, b, hero("h0", new Cell(9, 10), FAILS), hero("h1", new Cell(11, 10), FAILS));
        List<String> happened = new ArrayList<>();
        for (CombatEvent event : log.events()) {
            switch (event) {
                case CombatEvent.Round round -> happened.add("round");
                case CombatEvent.AbilityUse use -> happened.add("burst");
                case CombatEvent.Legendary attack -> happened.add("claw");
                default -> {
                    // turns, initiative and the claw's own events are not what this is about
                }
            }
        }
        // Worth 16 to a claw's 11, yet taken once a round: the second chance of each round goes to the claw.
        assertThat(happened).containsExactly("round", "burst", "claw", "round", "burst", "claw");
    }

    @Test
    void anOptionForOnceARoundThatIsTheOnlyOneLeavesTheOtherLegendaryActionsUnspent() {
        Combatant b = boss(3, LegendaryOption.of(burst(8), true));
        EventLog log = idleRounds(1, b, hero("h0", new Cell(9, 10), FAILS), hero("h1", new Cell(11, 10), FAILS));
        assertThat(uses(log)).containsExactly(burstOn(2, 16));
        assertThat(b.legendaryRemaining()).isEqualTo(2);
    }

    @Test
    void anAttackOptionCanBeForOnceARoundToo() {
        LegendaryOption pounceOnce = new LegendaryOption("Pounce", List.of(CLAW), 20, true, null, true);
        Combatant b = boss(3, pounceOnce);
        EventLog log = idleRounds(2, b, hero("h0", new Cell(9, 10), FAILS), hero("h1", new Cell(11, 10), FAILS));
        // Two chances a round, one attack a round.
        assertThat(log.of(CombatEvent.Legendary.class)).hasSize(2);
        assertThat(log.events().stream().filter(e -> e instanceof CombatEvent.Round || e instanceof CombatEvent.Legendary)
                .map(e -> e instanceof CombatEvent.Round ? "round" : "claw").toList())
                .containsExactly("round", "claw", "round", "claw");
    }

    @Test
    void theOptionIsBackOnceTheBossHasStartedATurnEvenOneItCannotActOn() {
        Combatant b = boss(3, LegendaryOption.of(burst(8), true));
        Combatant hero = hero("h0", new Cell(11, 10), FAILS);
        EventLog log = new EventLog();
        boolean[] roused = {false};
        Encounter e = Encounter.builder(Grid.open(30, 30), List.of(b, hero), new LabeledRandom(5))
                // In the second round the hero rouses the stunned boss, after the boss's own turn has gone by.
                .policyFor(c -> c == hero
                        ? api -> {
                            if (roused[0]) {
                                b.removeCondition(Condition.STUNNED);
                            }
                        }
                        : TurnPolicy.IDLE)
                .sink(log)
                .build();
        e.rollInitiative();
        e.runRound();
        assertThat(uses(log)).containsExactly(burstOn(1, 8));

        b.addCondition(Condition.STUNNED);
        roused[0] = true;
        e.runRound();
        // The boss lost its turn, which still counted as the start of its next one: after the hero's turn it can act
        // again, and the option it took in the first round is there to take.
        assertThat(log.of(CombatEvent.Turn.class)).filteredOn(t -> t.id().equals(BOSS)).hasSize(1);
        assertThat(uses(log)).containsExactly(burstOn(1, 8), burstOn(1, 8));
    }

    @Test
    void oneBossesTurnDoesNotGiveAnotherBossItsOptionBack() {
        // Two bosses, each with a burst for once a round that does not reach the other, and one hero within 10 ft of both. The first wins
        // initiative over the second, and the second over the hero.
        Combatant first = new Combatant(bossSpec("first", 100, THRONE, 3, LegendaryOption.of(burst(8), true)).build());
        Combatant second = new Combatant(bossSpec("second", 60, new Cell(14, 10), 3, LegendaryOption.of(burst(8), true)).build());
        EventLog log = idleRounds(2, first, second, hero("h0", new Cell(12, 10), FAILS));
        List<String> happened = new ArrayList<>();
        for (CombatEvent event : log.events()) {
            if (event instanceof CombatEvent.Round) {
                happened.add("round");
            } else if (event instanceof CombatEvent.AbilityUse use) {
                happened.add(use.source());
            }
        }
        // First round: the second after the first's turn, the first after the second's, and after the hero's turn
        // only the second, whose own turn has come round since it took the option. Second round: the first's turn
        // gives the first its option back and not the second, which took it after the hero's turn and must wait for
        // its own.
        assertThat(happened).containsExactly("round", "second", "first", "second", "round", "first", "second");
    }

    @Test
    void anOptionForOnceARoundThatCameToNothingIsStillThereToTake() {
        LegendaryOption pounceOnce = new LegendaryOption("Pounce", List.of(CLAW), 20, true, null, true);
        Combatant b = boss(3, pounceOnce);
        // The nearest hero is 20 ft away, within a pounce, but walls stand on every cell from which a claw would reach
        // it. The other hero acts later in the round (its Dexterity sees to that) and walks up to the boss.
        Combatant behindTheWall = new Combatant(CombatantSpec.builder("behind-the-wall", "Hero", Side.PARTY, 11,
                        AbilityScores.of(10, 40, 10, 10, 10, 10), 16, HERO_HP)
                .position(new Cell(14, 10))
                .build());
        Combatant walker = new Combatant(CombatantSpec.builder("walker", "Hero", Side.PARTY, 11,
                        AbilityScores.of(10, 1, 10, 10, 10, 10), 16, HERO_HP)
                .position(new Cell(10, 16))
                .build());
        EventLog log = new EventLog();
        Grid walled = Grid.builder(30, 30).fillRect(13, 9, 3, 3, true, null).setTerrain(new Cell(14, 10), false, null).build();
        Encounter e = Encounter.builder(walled, List.of(b, behindTheWall, walker), new LabeledRandom(5))
                .policyFor(c -> c == walker ? api -> Walks.to(api, new Cell(10, 11)) : TurnPolicy.IDLE)
                .sink(log)
                .build();
        e.rollInitiative();
        e.runRound();
        // The pounce on the hero behind the walls came to nothing: the boss did not move and kept its legendary
        // action. So the option was not taken, and after the walker's turn the boss claws the walker with it.
        assertThat(log.of(CombatEvent.Move.class)).extracting(CombatEvent.Move::id).containsExactly("walker");
        assertThat(log.of(CombatEvent.Legendary.class)).hasSize(1).allMatch(l -> l.target().equals("walker"));
        assertThat(b.legendaryRemaining()).isEqualTo(2);
    }

    // ---- one name, one action ------------------------------------------------------------------

    /**
     * The costs of the save actions used in a round in which the boss uses {@code own} on its turn and then has one
     * chance to use {@code legendary}, with one hero next to it.
     */
    private static List<String> costsOfUses(SaveAction own, SaveAction legendary, int herosSave) {
        Combatant b = new Combatant(bossSpec(1, LegendaryOption.of(legendary, false)).saveActions(List.of(own)).build());
        EventLog log = new EventLog();
        Encounter e = Encounter.builder(Grid.open(30, 30), List.of(b, hero("h0", new Cell(11, 10), herosSave)), new LabeledRandom(5))
                .policyFor(c -> c == b ? api -> api.useSaveAction(own, THRONE) : TurnPolicy.IDLE)
                .sink(log)
                .build();
        e.rollInitiative();
        e.runRound();
        return uses(log).stream().map(CombatEvent.AbilityUse::cost).toList();
    }

    @Test
    void aLegendaryOptionWithTheNameOfAnOwnSaveActionSharesItsUsesAndImmunities() {
        String action = "action";
        String legendary = "legendary";
        // Once a day, whichever way it is used: the action on the boss's turn leaves none for the legendary option.
        SaveAction onceADay = new SaveAction(BURST, Cost.ACTION, new Area.Emanation(10), Ability.CON, 15, Dice.of(0, 1, 8),
                DamageType.COLD, List.of(), false, false, new Usage.PerDay(1), List.of(), null, null);
        SaveAction legendaryOnceADay = limitedTo(burst(8), new Usage.PerDay(1));
        assertThat(costsOfUses(onceADay, legendaryOnceADay, FAILS)).containsExactly(action);
        assertThat(costsOfUses(onceADay, named(legendaryOnceADay, "Aftershock"), FAILS)).containsExactly(action, legendary);

        // A hero that saved against the one is immune to the other, so the legendary option catches nobody.
        SaveAction gaze = new SaveAction(BURST, Cost.ACTION, new Area.Emanation(10), Ability.CON, 15, Dice.of(0, 1, 8),
                DamageType.COLD, List.of(), false, true, new Usage.AtWill(), List.of(), null, null);
        assertThat(costsOfUses(gaze, burst(8), SAVES)).containsExactly(action);
        assertThat(costsOfUses(gaze, named(burst(8), "Aftershock"), SAVES)).containsExactly(action, legendary);
    }

    @Test
    void twoActionsOfOneNameRollOnceBetweenThemToComeBack() {
        SaveAction own = new SaveAction(BURST, Cost.ACTION, new Area.Emanation(10), Ability.CON, 15, Dice.of(0, 1, 8),
                DamageType.COLD, List.of(), false, false, new Usage.Recharge(6), List.of(), null, null);
        Combatant b = new Combatant(bossSpec(1, LegendaryOption.of(limitedTo(burst(8), new Usage.Recharge(6)), false))
                .saveActions(List.of(own))
                .build());
        // With this seed the first roll is not a 6, so the action stays spent and a roll for each of the two would show.
        int d6 = Dice.rollDie(new LabeledRandom(5).stream(BOSS + ":recharge:" + BURST), 6);
        assertThat(d6).isLessThan(6);
        EventLog log = new EventLog();
        boolean[] used = {false};
        Encounter e = Encounter.builder(Grid.open(30, 30), List.of(b, hero("h0", new Cell(11, 10), FAILS)), new LabeledRandom(5))
                .policyFor(c -> c == b
                        ? api -> {
                            if (!used[0]) {
                                used[0] = api.useSaveAction(own, THRONE).isPresent();
                            }
                        }
                        : TurnPolicy.IDLE)
                .sink(log)
                .build();
        e.rollInitiative();
        e.runRound();
        e.runRound();
        assertThat(log.of(CombatEvent.Recharge.class)).containsExactly(new CombatEvent.Recharge(BOSS, BURST, d6, false));
        assertThat(uses(log)).hasSize(1);
    }

    @Test
    void actionsOfOneNameOnOneCreatureHaveTheSameLimit() {
        SaveAction ownOnceADay = new SaveAction(BURST, Cost.ACTION, new Area.Emanation(10), Ability.CON, 15, Dice.of(0, 1, 8),
                DamageType.COLD, List.of(), false, false, new Usage.PerDay(1), List.of(), null, null);
        LegendaryOption atWill = LegendaryOption.of(burst(8), false);
        LegendaryOption onceADay = LegendaryOption.of(limitedTo(burst(8), new Usage.PerDay(1)), false);
        LegendaryOption recharging = LegendaryOption.of(limitedTo(burst(20), new Usage.Recharge(5)), false);
        LegendaryOption rechargingOnSix = LegendaryOption.of(limitedTo(burst(20), new Usage.Recharge(6)), false);

        // An own action against an option of its name.
        CombatantSpec.Builder ownAgainstOption = bossSpec(3, recharging).saveActions(List.of(ownOnceADay));
        assertThatThrownBy(ownAgainstOption::build).isInstanceOf(IllegalArgumentException.class).hasMessageContaining(BURST);
        CombatantSpec.Builder ownAgainstLaterOption = bossSpec(3, POUNCE, onceADay, atWill).saveActions(List.of(ownOnceADay));
        assertThatThrownBy(ownAgainstLaterOption::build).isInstanceOf(IllegalArgumentException.class);
        // Two options of one name, also when only the threshold differs.
        assertThatThrownBy(bossSpec(3, atWill, onceADay)::build).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(bossSpec(3, recharging, rechargingOnSix)::build).isInstanceOf(IllegalArgumentException.class);

        // The same limit is fine, and so are different limits under different names.
        assertThat(bossSpec(3, onceADay, POUNCE).saveActions(List.of(ownOnceADay)).build().legendaryOptions()).hasSize(2);
        assertThat(bossSpec(3, recharging, recharging).build().legendaryOptions()).hasSize(2);
        LegendaryOption aftershock = LegendaryOption.of(named(limitedTo(burst(8), new Usage.Recharge(5)), "Aftershock"), false);
        assertThat(bossSpec(3, aftershock, onceADay).saveActions(List.of(ownOnceADay)).build().saveActions()).hasSize(1);
    }

    // ---- what an option may be -----------------------------------------------------------------

    @Test
    void anOptionIsAnAttackOrASaveAction() {
        SaveAction burst = burst(8);
        LegendaryOption option = LegendaryOption.of(burst, true);
        assertThat(option).isEqualTo(new LegendaryOption(BURST, List.of(), 0, false, burst, true));
        assertThat(new LegendaryOption("Pounce", List.of(CLAW), 20, true, null, false)).isEqualTo(POUNCE);

        assertThatThrownBy(() -> new LegendaryOption("Nothing", List.of(), 0, false))
                .isInstanceOf(IllegalArgumentException.class);
        List<AttackProfile> claw = List.of(CLAW);
        assertThatThrownBy(() -> new LegendaryOption("Both", claw, 0, false, burst, false))
                .isInstanceOf(IllegalArgumentException.class);
        // A save action is used from where the boss stands.
        assertThatThrownBy(() -> new LegendaryOption(BURST, List.of(), 20, true, burst, false))
                .isInstanceOf(IllegalArgumentException.class);
        // It is paid for with the legendary action, so it cannot also cost an action.
        SaveAction onItsTurn = new SaveAction(BURST, Cost.ACTION, burst.area(), burst.save(), burst.dc(), burst.damage(),
                burst.damageType(), List.of(), false, false, burst.usage(), List.of(), null, null);
        assertThatThrownBy(() -> LegendaryOption.of(onItsTurn, false)).isInstanceOf(IllegalArgumentException.class);
    }
}
