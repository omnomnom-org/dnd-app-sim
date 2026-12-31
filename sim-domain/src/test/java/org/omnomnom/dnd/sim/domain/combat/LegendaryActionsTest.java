package org.omnomnom.dnd.sim.domain.combat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.ParameterizedTest;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.event.EventLog;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.grid.Grid;
import org.omnomnom.dnd.sim.domain.rng.LabeledRandom;
import org.omnomnom.dnd.sim.testsupport.Walks;

/** Legendary actions: a port of {@code sim/src/combat/legendary.spec.ts}, then what the options of a stat block allow. */
class LegendaryActionsTest {

    static final AttackProfile CLAW =
            AttackProfile.builder("Claw", AttackKind.MELEE, 20, Dice.of(2, 6, 4), DamageType.SLASHING).reachFt(5).build();

    /** A boss that can spend each of its legendary actions on one Claw attack from where it stands. */
    static Combatant boss(int legendary) {
        return new Combatant(CombatantSpec.builder("boss", "Boss", Side.ENEMY, 1,
                        AbilityScores.of(20, 10, 18, 10, 12, 14), 18, 300)
                .attacks(List.of(CLAW))
                .legendaryActions(legendary)
                .legendaryOptions(List.of(new LegendaryOption("Claw", List.of(CLAW), 0, false)))
                .position(new Cell(5, 5))
                .build());
    }

    static Combatant hero(String id, Cell pos) {
        return new Combatant(CombatantSpec.builder(id, id, Side.PARTY, 11, AbilityScores.of(16, 12, 14, 10, 10, 10), 16, 90)
                .attacks(List.of(AttackProfile.builder("sword", AttackKind.MELEE, 8, Dice.of(1, 8, 3), DamageType.SLASHING)
                        .reachFt(5).build()))
                .position(pos)
                .build());
    }

    @Test
    void aBossAttacksBetweenOtherCreaturesTurnsUpToItsBudgetEachRound() {
        Combatant b = boss(3);
        List<Combatant> all = List.of(hero("h0", new Cell(4, 5)), hero("h1", new Cell(6, 5)), b);
        EventLog log = new EventLog();
        // Heroes stand and swing; the boss's own policy does nothing, so every legendary event comes from the
        // between-turns legendary action path.
        Encounter e = Encounter.builder(Grid.open(12, 12), all, new LabeledRandom(5))
                .policyFor(c -> c.side() == Side.PARTY
                        ? api -> {
                            var t = api.enemies();
                            if (!t.isEmpty()) {
                                api.attack(t.get(0), api.self().attacks().get(0));
                            }
                        }
                        : TurnPolicy.IDLE)
                .sink(log)
                .build();
        e.rollInitiative();
        e.runRound();
        var firstRound = log.of(CombatEvent.Legendary.class);
        assertThat(firstRound)
                .isNotEmpty()
                .hasSizeLessThanOrEqualTo(3)
                .allMatch(x -> x.source().equals("boss"));

        int afterFirst = firstRound.size();
        e.runRound();
        assertThat(log.of(CombatEvent.Legendary.class)).hasSizeGreaterThan(afterFirst);
    }

    /** "You can't attack the charmer": it turns on the nearest of the others. */
    @Test
    void aBossTurnsOnSomebodyElseThanTheOneThatHasCharmedIt() {
        Combatant boss = boss(3);
        boss.applyEffect(EffectSpec.of("h0", "Charm", Ending.OPEN, Condition.CHARMED));
        EventLog log = new EventLog();
        Encounter e = Encounter.builder(Grid.open(12, 12), List.of(hero("h0", new Cell(4, 5)), hero("h1", new Cell(6, 5)), boss), new LabeledRandom(5))
                .policyFor(c -> TurnPolicy.IDLE).sink(log).build();
        e.rollInitiative();
        e.runRound();
        assertThat(log.of(CombatEvent.Legendary.class)).isNotEmpty().extracting(CombatEvent.Legendary::target).containsOnly("h1");
    }

    @Test
    void anOrdinaryMonsterTakesNoLegendaryActions() {
        List<Combatant> all = List.of(hero("h0", new Cell(4, 5)), hero("h1", new Cell(6, 5)), boss(0));
        EventLog log = new EventLog();
        Encounter e = Encounter.builder(Grid.open(12, 12), all, new LabeledRandom(5)).sink(log).build();
        e.rollInitiative();
        e.runRound();
        assertThat(log.of(CombatEvent.Legendary.class)).isEmpty();
    }

    @Test
    void refreshesItsLegendaryBudgetAtTheStartOfItsOwnTurn() {
        Combatant b = boss(3);
        b.spendLegendary();
        b.spendLegendary();
        assertThat(b.legendaryRemaining()).isEqualTo(1);
        b.refreshLegendary();
        assertThat(b.legendaryRemaining()).isEqualTo(3);
    }

    @Test
    void aCreatureWithLegendaryActionsMustHaveAnOptionToSpendThemOn() {
        CombatantSpec.Builder withoutOptions = CombatantSpec.builder("boss", "Boss", Side.ENEMY, 1,
                        AbilityScores.of(20, 10, 18, 10, 12, 14), 18, 300)
                .attacks(List.of(CLAW))
                .legendaryActions(3);
        assertThatThrownBy(withoutOptions::build)
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("legendary option");
        // Options without legendary actions are harmless: there is nothing to spend on them.
        assertThat(withoutOptions.legendaryActions(0).build().legendaryActions()).isZero();
    }

    /**
     * Only a fight set up by hand can look like this: no fight starts with two creatures on one cell and the engine
     * never puts two there. The hero starts elsewhere and is put on the boss's cell once the fight is built.
     */
    @Test
    void aBossDoesNotStrikeInMeleeAnOpponentStandingOnItsOwnCell() {
        Combatant b = boss(3);
        Combatant hero = hero("h0", new Cell(0, 0));
        EventLog log = new EventLog();
        Encounter e = Encounter.builder(Grid.open(20, 12), List.of(hero, b), new LabeledRandom(5)).sink(log).build();
        hero.setPosition(new Cell(5, 5));
        e.rollInitiative();
        e.runRound();
        assertThat(log.of(CombatEvent.Legendary.class)).isEmpty();
        assertThat(b.legendaryRemaining()).isEqualTo(3);
    }

    // ---- what an option allows ------------------------------------------------------------------

    static final LegendaryOption POUNCE = new LegendaryOption("Pounce", List.of(CLAW), 20, true);
    static final LegendaryOption BLINK = new LegendaryOption("Blink", List.of(CLAW), 30, false);

    static Combatant bossWith(LegendaryOption... options) {
        return new Combatant(CombatantSpec.builder("boss", "Boss", Side.ENEMY, 1,
                        AbilityScores.of(20, 10, 18, 10, 12, 14), 18, 300)
                .attacks(List.of(CLAW))
                .legendaryActions(3)
                .legendaryOptions(List.of(options))
                .position(new Cell(5, 5))
                .build());
    }

    /** One round in which nobody acts on their own turn, so everything the boss does is a legendary action. */
    private static EventLog idleRound(Combatant boss, Combatant hero) {
        EventLog log = new EventLog();
        Encounter e = Encounter.builder(Grid.open(20, 12), List.of(hero, boss), new LabeledRandom(5))
                .policyFor(c -> TurnPolicy.IDLE)
                .sink(log)
                .build();
        e.rollInitiative();
        e.runRound();
        return log;
    }

    @Test
    void aBossMovesAsItsOptionAllowsAndThenStrikes() {
        Combatant b = bossWith(POUNCE);
        Combatant hero = hero("h0", new Cell(9, 5)); // 20 ft away: three steps bring the claw into reach
        EventLog log = idleRound(b, hero);
        assertThat(log.of(CombatEvent.Legendary.class)).hasSize(1).allMatch(x -> x.source().equals("boss") && x.target().equals("h0"));
        assertThat(b.position()).isEqualTo(new Cell(8, 5));
        assertThat(log.of(CombatEvent.Move.class)).containsExactly(Walks.straight("boss", new Cell(5, 5), new Cell(8, 5), 15));
    }

    @Test
    void aBossInReachStrikesWithoutMoving() {
        Combatant b = bossWith(POUNCE);
        EventLog log = idleRound(b, hero("h0", new Cell(6, 5)));
        assertThat(log.of(CombatEvent.Legendary.class)).hasSize(1);
        assertThat(log.of(CombatEvent.Move.class)).isEmpty();
    }

    @Test
    void aBossKeepsALegendaryActionItCannotUse() {
        Combatant b = bossWith(POUNCE);
        EventLog log = idleRound(b, hero("h0", new Cell(11, 5))); // 30 ft away: more than the 20 ft the option allows
        assertThat(log.of(CombatEvent.Legendary.class)).isEmpty();
        assertThat(b.position()).isEqualTo(new Cell(5, 5));
        assertThat(b.legendaryRemaining()).isEqualTo(3);
    }

    @Test
    void aBossThatCannotActTakesNoLegendaryActions() {
        Combatant b = bossWith(POUNCE);
        b.addCondition(Condition.STUNNED);
        assertThat(idleRound(b, hero("h0", new Cell(6, 5))).of(CombatEvent.Legendary.class)).isEmpty();
    }

    @Test
    void aHeldBossCanTeleportButNotWalk() {
        Combatant walker = bossWith(POUNCE);
        walker.addCondition(Condition.RESTRAINED);
        assertThat(idleRound(walker, hero("h0", new Cell(8, 5))).of(CombatEvent.Legendary.class)).isEmpty();

        Combatant teleporter = bossWith(BLINK);
        teleporter.addCondition(Condition.RESTRAINED);
        assertThat(idleRound(teleporter, hero("h0", new Cell(8, 5))).of(CombatEvent.Legendary.class)).hasSize(1);
        // three free cells beside the hero are equally near, two steps away: the one with the lowest y is taken
        assertThat(teleporter.position()).isEqualTo(new Cell(7, 4));
    }

    @Test
    void aBossUsesTheOptionThatDealsTheMost() {
        AttackProfile tail = AttackProfile.builder("Tail", AttackKind.MELEE, 20, Dice.of(3, 8, 6), DamageType.BLUDGEONING).reachFt(15).build();
        Combatant b = new Combatant(CombatantSpec.builder("boss", "Boss", Side.ENEMY, 1,
                        AbilityScores.of(20, 10, 18, 10, 12, 14), 18, 300)
                .attacks(List.of(CLAW, tail))
                .legendaryActions(3)
                .legendaryOptions(List.of(POUNCE, new LegendaryOption("Tail Swipe", List.of(tail), 0, false)))
                .position(new Cell(5, 5))
                .build());
        // 15 ft away: the tail reaches from where the boss stands and hits harder than a claw after a pounce.
        EventLog log = idleRound(b, hero("h0", new Cell(8, 5)));
        assertThat(log.of(CombatEvent.Legendary.class)).hasSize(1);
        assertThat(log.of(CombatEvent.Move.class)).isEmpty();
    }

    // ---- an option's move is a walk like any other, or a teleport --------------------------------

    /** One round on {@code grid} in which nobody acts on their own turn; the creatures act in the order listed. */
    private static EventLog idleRound(Grid grid, Combatant... all) {
        EventLog log = new EventLog();
        Encounter e = Encounter.builder(grid, List.of(all), new LabeledRandom(5)).policyFor(c -> TurnPolicy.IDLE).sink(log).build();
        e.rollInitiative();
        e.runRound();
        return log;
    }

    private static Combatant minion(String id, Cell pos) {
        return new Combatant(CombatantSpec.builder(id, id, Side.ENEMY, 1, AbilityScores.allTens(), 10, 20).position(pos).build());
    }

    private static List<Cell> cells(int... xy) {
        List<Cell> cells = new ArrayList<>();
        for (int i = 0; i < xy.length; i += 2) {
            cells.add(new Cell(xy[i], xy[i + 1]));
        }
        return cells;
    }

    @Test
    void aBossWalksRoundAWallToItsTarget() {
        // A wall four cells long stands between the boss and the hero. Its south end is three steps round, 15 ft,
        // within the pounce's 20 ft: down, round the corner, and up beside the hero.
        Grid walled = Grid.builder(20, 12).fillRect(6, 3, 1, 4, true, null).build();
        Combatant b = bossWith(POUNCE);
        Combatant hero = hero("h0", new Cell(7, 5));

        EventLog log = idleRound(walled, hero, b);

        assertThat(b.position()).isEqualTo(new Cell(7, 6));
        assertThat(log.of(CombatEvent.Move.class))
                .containsExactly(new CombatEvent.Move("boss", new Cell(5, 5), new Cell(7, 6), 15, cells(5, 5, 5, 6, 6, 7, 7, 6)));
        assertThat(log.of(CombatEvent.Legendary.class)).hasSize(1).allMatch(x -> x.target().equals("h0"));
    }

    @Test
    void aBossDoesNotSetOutWhenTheWayRoundIsLongerThanItsOptionAllows() {
        // The same wall one cell longer: the way round its south end is five steps, 25 ft, and so is the way round
        // its north end. A pounce is 20 ft. By distance the hero is 10 ft away.
        Grid walled = Grid.builder(20, 12).fillRect(6, 3, 1, 5, true, null).build();
        Combatant b = bossWith(POUNCE);

        EventLog log = idleRound(walled, hero("h0", new Cell(7, 5)), b);

        assertThat(b.position()).isEqualTo(new Cell(5, 5));
        assertThat(log.of(CombatEvent.Move.class)).isEmpty();
        assertThat(log.of(CombatEvent.Legendary.class)).isEmpty();
        assertThat(b.legendaryRemaining()).isEqualTo(3);
    }

    @Test
    void ofTwoWaysRoundAWallABossTakesTheOneThatLeavesNoReach() {
        // A wall three cells long stands between the boss and its target. Round its north end and round its south
        // end are equally long, and with nobody about the boss goes north, to the cell with the lower y. A guard
        // stands where its reach covers the north way and not the south one. It is farther from the boss than the
        // target is, so the target is still the one pounced on.
        Grid walled = Grid.builder(20, 12).fillRect(6, 4, 1, 3, true, null).build();
        // every hero of this class carries a sword that reaches 5 ft
        Combatant wary = bossWith(POUNCE);
        EventLog log = idleRound(walled, hero("target", new Cell(7, 5)), hero("guard", new Cell(5, 2)), wary);
        assertThat(wary.position()).isEqualTo(new Cell(7, 6));
        assertThat(log.of(CombatEvent.Opportunity.class)).isEmpty();
        assertThat(log.of(CombatEvent.Legendary.class)).isNotEmpty().allMatch(x -> x.target().equals("target"));

        // the same field with a guard that cannot react: nobody's reach is in the way, and the boss goes north
        Combatant unwatched = bossWith(POUNCE);
        Combatant stunned = hero("guard", new Cell(5, 2));
        stunned.addCondition(Condition.STUNNED);
        idleRound(walled, hero("target", new Cell(7, 5)), stunned, unwatched);
        assertThat(unwatched.position()).isEqualTo(new Cell(7, 4));
    }

    @Test
    void aBossWalksNoFartherThanItsOwnSpeedLetsIt() {
        // A pounce allows 20 ft and the hero is three steps away, but this boss has a Speed of 10 ft.
        Combatant slow = new Combatant(CombatantSpec.builder("boss", "Boss", Side.ENEMY, 1,
                        AbilityScores.of(20, 10, 18, 10, 12, 14), 18, 300)
                .attacks(List.of(CLAW))
                .speedFt(10)
                .legendaryActions(3)
                .legendaryOptions(List.of(POUNCE))
                .position(new Cell(5, 5))
                .build());

        EventLog log = idleRound(Grid.open(20, 12), hero("h0", new Cell(9, 5)), slow);

        assertThat(slow.position()).isEqualTo(new Cell(5, 5));
        assertThat(log.of(CombatEvent.Legendary.class)).isEmpty();
        assertThat(slow.legendaryRemaining()).isEqualTo(3);

        // two steps away, it gets there
        Combatant near = bossWith(POUNCE);
        assertThat(idleRound(Grid.open(20, 12), hero("h0", new Cell(8, 5)), near).of(CombatEvent.Legendary.class)).hasSize(1);
    }

    @Test
    void aBossWalksRoundCreaturesAndStopsOnAFreeCellBesideItsTarget() {
        // On the straight line to the hero lie a hero at 0 Hit Points, and then a minion on the cell beside the
        // target. The boss ends on the free cell beside the target with the lowest y, and on nobody.
        Combatant b = bossWith(POUNCE);
        Combatant target = hero("target", new Cell(8, 5));
        Combatant downed = hero("downed", new Cell(6, 5));
        downed.takeDamage(90);
        downed.stabilize();
        Combatant minion = minion("minion", new Cell(7, 5));

        EventLog log = idleRound(Grid.open(20, 12), target, downed, b, minion);

        assertThat(b.position()).isEqualTo(new Cell(7, 4));
        assertThat(log.of(CombatEvent.Move.class))
                .containsExactly(new CombatEvent.Move("boss", new Cell(5, 5), new Cell(7, 4), 10, cells(5, 5, 6, 4, 7, 4)));
        // one legendary action after each other creature's turn: the first walks and strikes, the rest strike
        assertThat(log.of(CombatEvent.Legendary.class)).isNotEmpty().allMatch(x -> x.target().equals("target"));
    }

    @Test
    void aBossDoesNotMoveWhenNoFreeCellLetsItsWeaponReach() {
        // The hero stands in the corner and minions stand on the three cells round it. The corner is 15 ft from the
        // boss, within a pounce and within a blink, but there is nowhere to strike from.
        for (LegendaryOption option : List.of(POUNCE, BLINK)) {
            Combatant b = new Combatant(CombatantSpec.builder("boss", "Boss", Side.ENEMY, 1,
                            AbilityScores.of(20, 10, 18, 10, 12, 14), 18, 300)
                    .attacks(List.of(CLAW))
                    .legendaryActions(3)
                    .legendaryOptions(List.of(option))
                    .position(new Cell(3, 1))
                    .build());

            EventLog log = idleRound(Grid.open(20, 12), hero("cornered", new Cell(0, 0)), b,
                    minion("m0", new Cell(1, 0)), minion("m1", new Cell(0, 1)), minion("m2", new Cell(1, 1)));

            assertThat(b.position()).as(option.name()).isEqualTo(new Cell(3, 1));
            assertThat(log.of(CombatEvent.Move.class)).as(option.name()).isEmpty();
            assertThat(log.of(CombatEvent.Legendary.class)).as(option.name()).isEmpty();
            assertThat(b.legendaryRemaining()).as(option.name()).isEqualTo(3);
        }
    }

    @Test
    void aTeleportLandsOnTheNearestFreeCellFromWhichTheWeaponReaches() {
        // Three cells beside the hero are two steps from the boss. The one with the lowest y is taken by a minion:
        // the boss lands on the next, and attacks.
        Combatant b = bossWith(BLINK);
        EventLog log = idleRound(Grid.open(20, 12), hero("h0", new Cell(8, 5)), b, minion("m0", new Cell(7, 4)));

        assertThat(b.position()).isEqualTo(new Cell(7, 5));
        assertThat(log.of(CombatEvent.Move.class))
                .containsExactly(new CombatEvent.Move("boss", new Cell(5, 5), new Cell(7, 5), 10, cells(5, 5, 7, 5)));
        assertThat(log.of(CombatEvent.Legendary.class)).isNotEmpty();
    }

    @Test
    void aTeleportTakesAFartherCellWhenTheNearerOnesAreTaken() {
        // All three cells two steps away are taken. Of the two beside the hero that are three steps away, the one
        // with the lower y is the landing.
        Combatant b = bossWith(BLINK);
        EventLog log = idleRound(Grid.open(20, 12), hero("h0", new Cell(8, 5)), b,
                minion("m0", new Cell(7, 4)), minion("m1", new Cell(7, 5)), minion("m2", new Cell(7, 6)));

        assertThat(b.position()).isEqualTo(new Cell(8, 4));
        assertThat(log.of(CombatEvent.Move.class))
                .containsExactly(new CombatEvent.Move("boss", new Cell(5, 5), new Cell(8, 4), 15, cells(5, 5, 8, 4)));
        assertThat(log.of(CombatEvent.Legendary.class)).isNotEmpty();
    }

    @Test
    void aTeleportGoesNoFartherThanItsOptionAllowsAndCrossesAWall() {
        Grid walled = Grid.builder(20, 12).fillRect(8, 0, 1, 12, true, null).build();
        Combatant inRange = bossWith(BLINK);
        // 35 ft away: the cells beside the hero are 30 ft from the boss, as far as a blink goes
        EventLog log = idleRound(walled, hero("h0", new Cell(12, 5)), inRange);
        assertThat(inRange.position()).isEqualTo(new Cell(11, 4));
        assertThat(log.of(CombatEvent.Legendary.class)).hasSize(1);

        Combatant tooFar = bossWith(BLINK);
        EventLog none = idleRound(walled, hero("h0", new Cell(13, 5)), tooFar);
        assertThat(tooFar.position()).isEqualTo(new Cell(5, 5));
        assertThat(none.of(CombatEvent.Legendary.class)).isEmpty();
        assertThat(tooFar.legendaryRemaining()).isEqualTo(3);
    }

    /** A hero that goes before the boss, with a whip that reaches 20 ft, hits for 7 and may leave what it hits with a condition. */
    private static Combatant sentry(Cell pos, Condition lashedInto) {
        Feature lash = new Feature() {
            @Override
            public String id() {
                return "lash";
            }

            @Override
            public Optional<HitEffect> onHitEffect(OnHitContext ctx) {
                return Optional.of(new HitEffect(Ability.CON, 40, lashedInto));
            }
        };
        AttackProfile whip = AttackProfile.builder("Whip", AttackKind.MELEE, 30, Dice.of(0, 1, 7), DamageType.SLASHING).reachFt(20).build();
        return new Combatant(CombatantSpec.builder("sentry", "Sentry", Side.PARTY, 11, AbilityScores.of(10, 40, 10, 10, 10, 10), 16, 90)
                .attacks(List.of(whip))
                .features(lashedInto != null ? List.of(FeatureFactory.shared(lash)) : List.of())
                .position(pos)
                .build());
    }

    /** The first to act, so that the boss's legendary action follows its turn at once. Its Dexterity sees to that. */
    private static Combatant quickHero(String id, Cell pos) {
        return new Combatant(CombatantSpec.builder(id, id, Side.PARTY, 11, AbilityScores.of(10, 60, 10, 10, 10, 10), 16, 90)
                .position(pos)
                .build());
    }

    @Test
    void aBossTakesTheOpportunityAttacksItsWalkProvokesAndThenStrikes() {
        // The target and the sentry are both 15 ft away; the target is listed first, so it is the one pounced on.
        // The walk leaves the sentry's 20 ft reach on its second step.
        Combatant b = bossWith(POUNCE);
        Combatant target = quickHero("target", new Cell(8, 5));
        Combatant sentry = sentry(new Cell(2, 5), null);

        EventLog log = idleRound(Grid.open(20, 12), target, sentry, b);

        assertThat(b.position()).isEqualTo(new Cell(7, 5));
        assertThat(b.hp()).isEqualTo(300 - 7);
        List<CombatEvent> afterTheFirstTurn = log.events().stream()
                .filter(e -> e instanceof CombatEvent.Move || e instanceof CombatEvent.Opportunity || e instanceof CombatEvent.Legendary)
                .limit(4)
                .toList();
        assertThat(afterTheFirstTurn.subList(0, 3)).containsExactly(
                new CombatEvent.Move("boss", new Cell(5, 5), new Cell(6, 5), 5, cells(5, 5, 6, 5)),
                new CombatEvent.Opportunity("sentry", "boss", true, 7, 7),
                new CombatEvent.Move("boss", new Cell(6, 5), new Cell(7, 5), 5, cells(6, 5, 7, 5)));
        assertThat(afterTheFirstTurn.get(3)).isInstanceOf(CombatEvent.Legendary.class);
    }

    /**
     * A boss Paralyzed on its way stays where it was struck; one that is Stunned walks on, since that condition does
     * not make the Speed 0. Neither can attack when the walk is over, and both have spent the legendary action.
     */
    @ParameterizedTest
    @CsvSource({"PARALYZED, 6", "STUNNED, 7"})
    void aBossStruckOutOfActionOnItsWayHasSpentTheLegendaryActionAndMakesNoAttack(Condition struckInto, int endsOnColumn) {
        Combatant b = bossWith(POUNCE);
        Combatant target = quickHero("target", new Cell(8, 5));
        Combatant sentry = sentry(new Cell(2, 5), struckInto);
        int[] leftAfterTheWalk = {-1};
        int[] targetsHitPoints = {-1};
        EventLog log = new EventLog();
        // The sentry acts second: by then the boss has tried its pounce after the target's turn. What the sentry did to
        // it is over as the sentry's turn starts, so the fight is looked at then.
        Encounter e = Encounter.builder(Grid.open(20, 12), List.of(target, sentry, b), new LabeledRandom(5))
                .policyFor(c -> c == sentry ? api -> {
                    leftAfterTheWalk[0] = b.legendaryRemaining();
                    targetsHitPoints[0] = target.hp();
                } : TurnPolicy.IDLE)
                .sink(event -> {
                    if (leftAfterTheWalk[0] < 0) {
                        log.accept(event);
                    }
                })
                .build();
        e.rollInitiative();
        e.runRound();

        assertThat(b.position()).isEqualTo(new Cell(endsOnColumn, 5));
        assertThat(leftAfterTheWalk[0]).as("the legendary action is spent").isEqualTo(2);
        assertThat(log.of(CombatEvent.Move.class))
                .startsWith(new CombatEvent.Move("boss", new Cell(5, 5), new Cell(6, 5), 5, cells(5, 5, 6, 5)))
                .hasSize(endsOnColumn - 5);
        assertThat(log.of(CombatEvent.Opportunity.class)).containsExactly(new CombatEvent.Opportunity("sentry", "boss", true, 7, 7));
        assertThat(log.of(CombatEvent.Legendary.class)).isEmpty();
        assertThat(targetsHitPoints[0]).isEqualTo(90);
    }

    @Test
    void aLegendaryAttackIsNotMadeAsAReaction() {
        List<Boolean> asAReaction = new ArrayList<>();
        Feature witness = new Feature() {
            @Override
            public String id() {
                return "witness";
            }

            @Override
            public List<ExtraDamage> onHit(OnHitContext ctx) {
                asAReaction.add(ctx.reaction());
                return List.of();
            }
        };
        Combatant b = new Combatant(CombatantSpec.builder("boss", "Boss", Side.ENEMY, 1,
                        AbilityScores.of(20, 10, 18, 10, 12, 14), 18, 300)
                .attacks(List.of(CLAW))
                .features(List.of(FeatureFactory.shared(witness)))
                .legendaryActions(3)
                .legendaryOptions(List.of(new LegendaryOption("Claw", List.of(CLAW), 0, false)))
                .position(new Cell(5, 5))
                .build());
        Combatant easy = new Combatant(CombatantSpec.builder("easy", "Easy", Side.PARTY, 1, AbilityScores.allTens(), 1, 500)
                .position(new Cell(6, 5))
                .build());

        EventLog log = new EventLog();
        Encounter e = Encounter.builder(Grid.open(20, 12), List.of(easy, b), new LabeledRandom(5)).sink(log).build();
        e.rollInitiative();
        for (int round = 0; round < 3; round++) {
            e.runRound();
        }

        assertThat(log.of(CombatEvent.Legendary.class)).hasSize(3);
        assertThat(log.of(CombatEvent.Attack.class)).as("a legendary attack is logged as its own event").isEmpty();
        // every claw that hit asked its owner's features, and none was told it was a reaction
        assertThat(asAReaction).isNotEmpty().doesNotContain(true);
    }
}
