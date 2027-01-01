package org.omnomnom.dnd.sim.application.encounter;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.omnomnom.dnd.sim.application.encounter.StoryBookTest.FIRST;
import static org.omnomnom.dnd.sim.application.encounter.StoryBookTest.LAST;
import static org.omnomnom.dnd.sim.application.encounter.StoryBookTest.SECOND;
import static org.omnomnom.dnd.sim.application.encounter.StoryBookTest.THIRD;
import static org.omnomnom.dnd.sim.application.encounter.StoryBookTest.book;
import static org.omnomnom.dnd.sim.application.encounter.StoryBookTest.foe;
import static org.omnomnom.dnd.sim.application.encounter.StoryBookTest.hero;
import static org.omnomnom.dnd.sim.application.encounter.StoryBookTest.inTurn;
import static org.omnomnom.dnd.sim.application.encounter.StoryBookTest.play;
import static org.omnomnom.dnd.sim.application.encounter.StoryBookTest.spec;
import static org.omnomnom.dnd.sim.application.encounter.StoryBookTest.strike;
import static org.omnomnom.dnd.sim.application.encounter.StoryDeedsTest.burst;
import static org.omnomnom.dnd.sim.application.encounter.StoryDeedsTest.casting;
import static org.omnomnom.dnd.sim.application.encounter.StoryDeedsTest.failing;
import static org.omnomnom.dnd.sim.application.encounter.StoryDeedsTest.fire;
import static org.omnomnom.dnd.sim.application.encounter.StoryDeedsTest.spell;

import java.util.List;
import java.util.Map;
import java.util.Set;
import org.assertj.core.groups.Tuple;
import org.junit.jupiter.api.Test;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.Encounter;
import org.omnomnom.dnd.sim.domain.combat.ResourceIds;
import org.omnomnom.dnd.sim.domain.combat.ResourceSpec;
import org.omnomnom.dnd.sim.domain.combat.SaveAction;
import org.omnomnom.dnd.sim.domain.combat.TurnApi;
import org.omnomnom.dnd.sim.domain.combat.TurnPolicy;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.event.EventLog;
import org.omnomnom.dnd.sim.domain.combat.event.EventSink;
import org.omnomnom.dnd.sim.domain.combat.spell.Spell;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellcastingSpec;
import org.omnomnom.dnd.sim.domain.content.spell.SpellCatalog;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.grid.Grid;
import org.omnomnom.dnd.sim.domain.rng.LabeledRandom;

/** What a {@link Story} says happened in which round, from fights laid out by hand. */
class StoryMomentsTest {

    private static final String HERO = "hero";
    private static final String FRIEND = "hero-2";
    private static final String FOE = "foe";
    /** With this seed the first death save of {@code hero} is a natural 20. */
    private static final long NATURAL_TWENTY = 28;

    /** The rows of one kind: who, with what, in which round, in how many fights. */
    private static List<Tuple> rows(StoryBook book, String what) {
        return book.story().course().stream()
                .filter(m -> m.what().equals(what))
                .map(m -> tuple(m.who(), m.deed(), m.round(), m.fights()))
                .toList();
    }

    private static Tuple once(String who, int round) {
        return tuple(who, null, round, 1);
    }

    // ---- first turn ----------------------------------------------------------------------------

    @Test
    void theFirstTurnOfAFightIsThatOfTheFirstWhoCanActAndOfNoOther() {
        StoryBook book = book(HERO, FRIEND, FOE);
        play(book, 2, Map.of(), hero(HERO, 40, 0, FIRST), hero(FRIEND, 40, 1, SECOND), foe(FOE, 100, 0, LAST));
        assertThat(rows(book, "firstTurn")).containsExactly(once(HERO, 1));
    }

    @Test
    void aHeroDownBeforeTheirTurnDidNotTakeTheFirstOne() {
        StoryBook book = book(HERO, FRIEND, FOE);
        StoryWatch watch = book.open(List.of(hero(HERO, 40, 0, FIRST), hero(FRIEND, 40, 1, SECOND), foe(FOE, 100, 0, LAST)),
                EventSink.NOOP);
        watch.accept(new CombatEvent.Round(1));
        watch.turnCame(HERO, StoryWatch.TurnFate.DOWN);
        watch.turnCame(FRIEND, StoryWatch.TurnFate.ACTS);
        watch.turnCame(FOE, StoryWatch.TurnFate.ACTS);
        book.close(watch, List.of(), new Encounter.RunResult(1, null));
        assertThat(rows(book, "firstTurn")).containsExactly(once(FRIEND, 1));
    }

    // ---- down, killed, back up -----------------------------------------------------------------

    @Test
    void aHeroStruckDownBeforeTheirTurnIsBothWentDownAndDownBeforeIt() {
        StoryBook book = book(HERO, FOE);
        play(book, 2, Map.of(FOE, inTurn(api -> strike(HERO, 10).act(api))), hero(HERO, 10, 0, LAST), foe(FOE, 100, 0, FIRST));
        assertThat(rows(book, "wentDown")).containsExactly(once(HERO, 1));
        assertThat(rows(book, "downBeforeFirstTurn")).containsExactly(once(HERO, 1));
        assertThat(rows(book, "killed")).isEmpty();
    }

    @Test
    void aHeroStruckDownAfterTheyHaveActedOnlyWentDown() {
        StoryBook book = book(HERO, FOE);
        play(book, 2, Map.of(FOE, inTurn(api -> strike(HERO, 10).act(api))), hero(HERO, 10, 0, FIRST), foe(FOE, 100, 0, LAST));
        assertThat(rows(book, "wentDown")).containsExactly(once(HERO, 1));
        assertThat(rows(book, "downBeforeFirstTurn")).isEmpty();
    }

    @Test
    void aHeroKilledOutrightWentDownAndWasKilled() {
        StoryBook book = book(HERO, FOE);
        play(book, 2, Map.of(FOE, strike(HERO, 60)), hero(HERO, 10, 0, LAST), foe(FOE, 100, 0, FIRST));
        assertThat(rows(book, "wentDown")).containsExactly(once(HERO, 1));
        assertThat(rows(book, "killed")).containsExactly(once(HERO, 1));
    }

    @Test
    void aHeroWhoDiesOfTheirDeathSavesIsKilledInTheRoundOfTheLast() {
        StoryBook book = book(HERO, FRIEND, FOE);
        play(book, 8, Map.of(FOE, inTurn(api -> strike(HERO, 10).act(api))),
                hero(HERO, 10, 0, LAST), hero(FRIEND, 10, 1, THIRD), foe(FOE, 100, 0, FIRST));
        assertThat(rows(book, "wentDown")).containsExactly(once(HERO, 1));
        assertThat(rows(book, "killed")).hasSize(1).first().extracting(row -> (Integer) row.toList().get(2))
                .matches(round -> round >= 2);
    }

    @Test
    void aMonsterThatDiesIsBroughtDownAndNotAHeroKilled() {
        StoryBook book = book(HERO, FOE);
        play(book, 2, Map.of(HERO, strike(FOE, 500)), hero(HERO, 40, 0, FIRST), foe(FOE, 10, 0, LAST));
        assertThat(rows(book, "killed")).isEmpty();
        assertThat(rows(book, "wentDown")).isEmpty();
        assertThat(rows(book, "oneBroughtDown")).containsExactly(once(FOE, 1));
    }

    private static StoryBook healing(int friendHp) {
        StoryBook book = book(HERO, FRIEND, FOE);
        Combatant healer = new Combatant(spec(HERO, Side.PARTY, 40, new Cell(0, 0), SECOND)
                .resources(List.of(new ResourceSpec(ResourceIds.LAY_ON_HANDS, 20, null, null)))
                .build());
        TurnPolicy mend = inTurn(api -> api.allAllies().stream()
                .filter(c -> c.id().equals(FRIEND))
                .findFirst()
                .ifPresent(api::layOnHands));
        play(book, 1, Map.of(FOE, strike(FRIEND, 9), HERO, mend),
                healer, hero(FRIEND, friendHp, 1, THIRD), foe(FOE, 100, 0, FIRST));
        return book;
    }

    @Test
    void aHeroHealedFromZeroIsBroughtBackUp() {
        assertThat(rows(healing(5), "broughtBackUp")).containsExactly(once(FRIEND, 1));
    }

    @Test
    void aHealOfOneThatStandsBringsNobodyBackUp() {
        StoryBook book = healing(30);
        assertThat(book.story().links()).extracting(Story.Link::healing).contains(9);
        assertThat(rows(book, "broughtBackUp")).isEmpty();
    }

    @Test
    void aNaturalTwentyOnADeathSaveBringsAHeroBackUp() {
        StoryBook book = book(HERO, FOE, FRIEND);
        List<Combatant> all = List.of(hero(HERO, 10, 0, SECOND), foe(FOE, 100, 0, FIRST), hero(FRIEND, 40, 1, LAST));
        EventLog log = new EventLog();
        StoryWatch watch = book.open(all, log);
        Map<String, TurnPolicy> policies = Map.of(FOE, inTurn(api -> strike(HERO, 10).act(api)));
        Encounter.RunResult result = Encounter.builder(Grid.open(12, 6), all, new LabeledRandom(NATURAL_TWENTY))
                .policyFor(c -> policies.getOrDefault(c.id(), TurnPolicy.IDLE))
                .sink(watch)
                .build()
                .run(1);
        book.close(watch, all, result);
        assertThat(log.events()).filteredOn(CombatEvent.DeathSave.class::isInstance)
                .extracting(e -> ((CombatEvent.DeathSave) e).d20())
                .containsExactly(20);
        assertThat(rows(book, "broughtBackUp")).containsExactly(once(HERO, 1));
    }

    // ---- turns lost ----------------------------------------------------------------------------

    @Test
    void aTurnLostAfterHasteEndsIsToldInItsRound() {
        StoryBook book = book(HERO, FRIEND, FOE);
        SpellcastingSpec haste = new SpellcastingSpec(Ability.CHA, List.of(new SpellcastingSpec.Slot(3, 1)), List.of(),
                List.of(SpellCatalog.HASTE), false);
        Combatant bard = new Combatant(spec(HERO, Side.PARTY, 40, new Cell(0, 0), FIRST)
                .saveBonuses(Map.of(Ability.CON, -1000))
                .spellcasting(haste)
                .build());
        Combatant fighter = hero(FRIEND, 40, 1, THIRD);
        play(book, 3, Map.of(HERO, inTurn(api -> api.castSpell(SpellCatalog.HASTE, fighter)), FOE, inTurn(api -> strike(HERO, 1).act(api))),
                bard, fighter, foe(FOE, 100, 0, SECOND));
        assertThat(rows(book, "lostTurn")).containsExactly(once(FRIEND, 1));
    }

    // ---- brought down --------------------------------------------------------------------------

    private static StoryBook wolves(int struck) {
        StoryBook book = book(HERO, FRIEND, "wolf-1", "wolf-2");
        play(book, 1, Map.of(HERO, strike("wolf-1", 10), FRIEND, strike("wolf-2", struck)),
                hero(HERO, 40, 0, FIRST), hero(FRIEND, 40, 1, SECOND), foe("wolf-1", 10, 0, LAST), foe("wolf-2", 10, 1, LAST));
        return book;
    }

    @Test
    void oneOfAKindBroughtDownIsNotTheLast() {
        StoryBook book = wolves(5);
        assertThat(rows(book, "oneBroughtDown")).containsExactly(once("wolf", 1));
        assertThat(rows(book, "lastBroughtDown")).isEmpty();
    }

    @Test
    void whenAllOfAKindAreDownTheLastWasBroughtDownAndOneOfThemOnlyOnceForTheRound() {
        StoryBook book = wolves(10);
        assertThat(rows(book, "oneBroughtDown")).containsExactly(once("wolf", 1));
        assertThat(rows(book, "lastBroughtDown")).containsExactly(once("wolf", 1));
    }

    // ---- the end -------------------------------------------------------------------------------

    @Test
    void aFightOverInRoundOneEndedThere() {
        assertThat(rows(wolves(10), "ended")).containsExactly(once(null, 1));
    }

    @Test
    void aFightCutByItsRoundCapEndedInThatRound() {
        assertThat(rows(wolves(5), "ended")).containsExactly(once(null, 1));
        StoryBook book = book(HERO, FOE);
        play(book, 3, Map.of(), hero(HERO, 40, 0, FIRST), foe(FOE, 100, 0, LAST));
        assertThat(rows(book, "ended")).containsExactly(once(null, 3));
    }

    // ---- big deeds -----------------------------------------------------------------------------

    private static Combatant mage(Spell... spells) {
        return new Combatant(spec(HERO, Side.PARTY, 40, new Cell(0, 0), FIRST).spellcasting(casting(spells)).build());
    }

    private static StoryBook doing(Combatant actor, TurnPolicy policy) {
        StoryBook book = book(HERO, FOE);
        play(book, 1, Map.of(HERO, policy), actor, failing(FOE, Side.ENEMY, 100, new Cell(0, 1), LAST));
        return book;
    }

    @Test
    void aSpellFromASlotIsABigDeed() {
        Spell burn = spell("Burn", 1, fire(5));
        Combatant mage = mage(burn);
        StoryBook book = doing(mage, api -> api.castSpell(burn, api.enemies().getFirst()));
        assertThat(rows(book, "bigDeed")).containsExactly(tuple(HERO, "Burn", 1, 1));
    }

    @Test
    void aCantripAndAWeaponAreNoBigDeeds() {
        Spell spark = new Spell("Spark", "Spark", 0, Spell.CastingTime.BONUS, 60, false, fire(5));
        Combatant mage = new Combatant(spec(HERO, Side.PARTY, 40, new Cell(0, 0), FIRST)
                .spellcasting(new SpellcastingSpec(Ability.INT, List.of(), List.of(spark), List.of(), false))
                .build());
        StoryBook book = doing(mage, api -> {
            api.castSpell(spark, api.enemies().getFirst());
            strike(FOE, 3).act(api);
        });
        assertThat(book.story().deeds()).extracting(Story.Deed::name).containsExactly("Blow", "Spark");
        assertThat(rows(book, "bigDeed")).isEmpty();
    }

    @Test
    void anActionThatIsNoAttackIsABigDeed() {
        SaveAction blast = burst("Blast", SaveAction.Cost.ACTION, 6);
        Combatant actor = new Combatant(spec(HERO, Side.PARTY, 40, new Cell(0, 0), FIRST).saveActions(List.of(blast)).build());
        StoryBook book = doing(actor, api -> api.useSaveAction(blast, new Cell(0, 0)));
        assertThat(rows(book, "bigDeed")).containsExactly(tuple(HERO, "Blast", 1, 1));
    }

    @Test
    void aDashIsNoBigDeed() {
        assertThat(rows(doing(hero(HERO, 40, 0, FIRST), TurnApi::dash), "bigDeed")).isEmpty();
    }

    // ---- everybody hurt ------------------------------------------------------------------------

    /** A monster breathes on three heroes, the third of them standing at {@code third}. */
    private static StoryBook breathing(Cell third) {
        return breathing(third, 0);
    }

    /** The second hero has so many Temporary Hit Points. */
    private static StoryBook breathing(Cell third, int tempHp) {
        Combatant warded = failing(FRIEND, Side.PARTY, 40, new Cell(1, 0), LAST);
        warded.grantTempHp(tempHp);
        SaveAction breath = burst("Breath", SaveAction.Cost.ACTION, 6);
        StoryBook book = book(HERO, FRIEND, "hero-3", FOE);
        Combatant dragon = new Combatant(spec(FOE, Side.ENEMY, 100, new Cell(1, 1), SECOND).saveActions(List.of(breath)).build());
        play(book, 1, Map.of(FOE, api -> api.useSaveAction(breath, new Cell(1, 1))),
                failing(HERO, Side.PARTY, 40, new Cell(0, 0), LAST), warded,
                failing("hero-3", Side.PARTY, 40, third, LAST), dragon);
        return book;
    }

    @Test
    void aDeedThatHurtsEveryHeroIsToldWithItsName() {
        assertThat(rows(breathing(new Cell(2, 0)), "hurtAllStanding")).containsExactly(tuple(FOE, "Breath", 1, 1));
    }

    @Test
    void aDeedThatMissesOneOfThemIsNot() {
        StoryBook book = breathing(new Cell(9, 0));
        assertThat(book.story().nodes().get("hero-3").hpLost()).isZero();
        assertThat(book.story().nodes().get(HERO).hpLost()).isPositive();
        assertThat(rows(book, "hurtAllStanding")).isEmpty();
    }

    @Test
    void aDeedThatTemporaryHitPointsTakeWholeFromOneOfThemIsNotEither() {
        assertThat(rows(breathing(new Cell(2, 0), 6), "hurtAllStanding")).isEmpty();
        assertThat(rows(breathing(new Cell(2, 0), 5), "hurtAllStanding")).containsExactly(tuple(FOE, "Breath", 1, 1));
    }

    /** The third hero stands out of the breath's reach; a brute that goes first may strike it down. */
    private static StoryBook breathingAfter(boolean felled) {
        SaveAction breath = burst("Breath", SaveAction.Cost.ACTION, 6);
        StoryBook book = book(HERO, FRIEND, "hero-3", FOE, "brute");
        Combatant dragon = new Combatant(spec(FOE, Side.ENEMY, 100, new Cell(1, 1), THIRD).saveActions(List.of(breath)).build());
        TurnPolicy brute = felled ? strike("hero-3", 50) : TurnPolicy.IDLE;
        play(book, 1, Map.of(FOE, api -> api.useSaveAction(breath, new Cell(1, 1)), "brute", brute),
                failing(HERO, Side.PARTY, 40, new Cell(0, 0), LAST), failing(FRIEND, Side.PARTY, 40, new Cell(1, 0), LAST),
                failing("hero-3", Side.PARTY, 40, new Cell(9, 0), LAST), dragon, foe("brute", 100, 6, FIRST));
        return book;
    }

    @Test
    void aHeroAlreadyDownIsNotOneOfThoseThatStand() {
        assertThat(rows(breathingAfter(false), "hurtAllStanding")).isEmpty();
        assertThat(rows(breathingAfter(true), "hurtAllStanding")).containsExactly(tuple(FOE, "Breath", 1, 1));
    }

    @Test
    void oneHeroIsNotEverybodyAndAHeroesDeedIsNotTold() {
        SaveAction breath = burst("Breath", SaveAction.Cost.ACTION, 6);
        StoryBook alone = book(HERO, FOE);
        play(alone, 1, Map.of(FOE, api -> api.useSaveAction(breath, new Cell(1, 1))),
                failing(HERO, Side.PARTY, 40, new Cell(0, 0), LAST),
                new Combatant(spec(FOE, Side.ENEMY, 100, new Cell(1, 1), FIRST).saveActions(List.of(breath)).build()));
        assertThat(rows(alone, "hurtAllStanding")).isEmpty();
        StoryBook heroes = book(HERO, "wolf-1", "wolf-2");
        play(heroes, 1, Map.of(HERO, api -> api.useSaveAction(breath, new Cell(0, 0))),
                new Combatant(spec(HERO, Side.PARTY, 40, new Cell(0, 0), FIRST).saveActions(List.of(breath)).build()),
                failing("wolf-1", Side.ENEMY, 100, new Cell(0, 1), LAST), failing("wolf-2", Side.ENEMY, 100, new Cell(1, 1), LAST));
        assertThat(rows(heroes, "bigDeed")).isNotEmpty();
        assertThat(rows(heroes, "hurtAllStanding")).isEmpty();
    }

    // ---- which rows are told -------------------------------------------------------------------

    @Test
    void aHeroHitAndStillStandingDidNotGoDown() {
        StoryBook book = book(HERO, FOE);
        play(book, 1, Map.of(FOE, strike(HERO, 5)), hero(HERO, 40, 0, LAST), foe(FOE, 100, 0, FIRST));
        assertThat(book.story().nodes().get(HERO).hpLost()).isPositive();
        assertThat(rows(book, "wentDown")).isEmpty();
    }

    private static StoryMemory remembering() {
        return new StoryMemory(List.of(hero(HERO, 40, 0, FIRST), foe(FOE, 100, 0, LAST)), id -> id);
    }

    @Test
    void onlyAHeroIsToldToBeBroughtBackUp() {
        StoryMemory memory = remembering();
        memory.healed(FOE, FOE, 5, true);
        memory.healed(HERO, HERO, 5, true);
        assertThat(memory.moments()).extracting(StoryHappenings.Key::who).containsExactly(HERO);
    }

    /** An aura or a death burst costs nothing and is no use of anything, though it is a deed and no plain attack. */
    @Test
    void whatCostsNothingIsNoBigDeed() {
        StoryMemory memory = remembering();
        for (String cost : List.of(CombatEvent.AbilityUse.NO_COST, SaveAction.Cost.ACTION.code())) {
            memory.deedBegins(FOE, cost, true);
            memory.deedEnds();
            memory.accept(CombatEvent.AbilityUse.harmless(FOE, cost, cost));
        }
        assertThat(memory.moments()).extracting(StoryHappenings.Key::deed)
                .containsExactly(SaveAction.Cost.ACTION.code());
    }

    /** Two stenches that nothing tells of, in two turns, are two deeds: neither of them took from both heroes. */
    @Test
    void whatWasNotToldOfWhenATurnComesIsOver() {
        StoryMemory memory = new StoryMemory(
                List.of(hero(HERO, 40, 0, FIRST), hero(FRIEND, 40, 1, SECOND), foe(FOE, 100, 0, LAST)), id -> id);
        memory.turnEnded(HERO);
        for (String struck : List.of(HERO, FRIEND)) {
            memory.deedBegins(FOE, "Stench", false);
            memory.hurt(FOE, struck, 3, false, false);
            memory.deedEnds();
            memory.turnCame(struck, StoryWatch.TurnFate.ACTS);
        }
        memory.accept(new CombatEvent.Round(2));
        assertThat(memory.moments()).extracting(StoryHappenings.Key::what)
                .containsExactly(StoryHappenings.What.FIRST_TURN);
    }

    /** What acts after the last turn of a round may be told of by nothing before the next one starts. */
    @Test
    void whatWasNotToldOfWhenTheRoundTurnsIsOfTheRoundItHappenedIn() {
        StoryMemory memory = new StoryMemory(
                List.of(hero(HERO, 40, 0, FIRST), hero(FRIEND, 40, 1, SECOND), foe(FOE, 100, 0, LAST)), id -> id);
        memory.accept(new CombatEvent.Round(1));
        memory.deedBegins(FOE, "Stench", false);
        memory.hurt(FOE, HERO, 3, false, false);
        memory.hurt(FOE, FRIEND, 3, false, false);
        memory.deedEnds();
        memory.accept(new CombatEvent.Round(2));
        assertThat(memory.moments()).containsExactly(
                new StoryHappenings.Key(StoryHappenings.What.HURT_ALL_STANDING, FOE, "Stench", 1));
    }

    /** A hero that cannot regain Hit Points is healed of nothing and stays down. */
    @Test
    void aHealThatGivesNothingBringsNobodyBackUp() {
        StoryMemory memory = remembering();
        memory.healed(HERO, HERO, 0, true);
        assertThat(memory.moments()).isEmpty();
    }

    @Test
    void aUseIsBigWhenAnyPieceOfItIs() {
        StoryMemory memory = remembering();
        for (boolean big : List.of(true, false)) {
            memory.deedBegins(FOE, "Ray", big);
            memory.deedEnds();
        }
        memory.accept(CombatEvent.AbilityUse.harmless(FOE, "Ray", SaveAction.Cost.ACTION.code()));
        assertThat(memory.moments()).extracting(StoryHappenings.Key::deed).containsExactly("Ray");
    }

    private static StoryHappenings.Key key(String who, int round) {
        return new StoryHappenings.Key(StoryHappenings.What.WENT_DOWN, who, null, round);
    }

    private static StoryHappenings counted(int fights, StoryHappenings.Key key) {
        StoryHappenings happenings = new StoryHappenings();
        for (int i = 0; i < fights; i++) {
            happenings.add(Set.of(key));
        }
        return happenings;
    }

    @Test
    void aRowIsToldWhenOneFightInTwentyRoundedDownSawIt() {
        assertThat(counted(1, key(HERO, 1)).told(39)).hasSize(1);
        assertThat(counted(1, key(HERO, 1)).told(40)).isEmpty();
        assertThat(counted(2, key(HERO, 1)).told(50)).hasSize(1);
        assertThat(counted(1, key(HERO, 1)).told(50)).isEmpty();
        assertThat(counted(14, key(HERO, 1)).told(300)).isEmpty();
        assertThat(counted(15, key(HERO, 1)).told(300)).hasSize(1);
    }

    @Test
    void roundsAfterTheTwelfthAreNotTold() {
        assertThat(counted(1, key(HERO, 12)).told(1)).hasSize(1);
        assertThat(counted(1, key(HERO, 13)).told(1)).isEmpty();
    }

    @Test
    void onlyTheMostFrequentRowsAreToldInTheOrderOfTheirRounds() {
        StoryHappenings happenings = new StoryHappenings();
        for (int i = 0; i < StoryHappenings.MOST; i++) {
            happenings.add(Set.of(key("a" + (1000 + i), 2)));
        }
        happenings.add(Set.of(key("b", 1), key("z", 3)));
        happenings.add(Set.of(key("z", 3)));
        List<Story.Moment> told = happenings.told(1);
        assertThat(told).hasSize(StoryHappenings.MOST);
        // Of those seen once, the one of the later round and then the later names give way.
        assertThat(told.getFirst().who()).isEqualTo("b");
        assertThat(told.getLast()).isEqualTo(new Story.Moment("wentDown", "z", null, 3, 2));
        assertThat(told).extracting(Story.Moment::who).isNotEmpty().doesNotContain("a1398", "a1399").contains("a1397");
    }
}
