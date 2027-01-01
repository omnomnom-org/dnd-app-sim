package org.omnomnom.dnd.sim.application.encounter;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.entry;
import static org.omnomnom.dnd.sim.application.encounter.StoryBookTest.FIRST;
import static org.omnomnom.dnd.sim.application.encounter.StoryBookTest.LAST;
import static org.omnomnom.dnd.sim.application.encounter.StoryBookTest.NOTHING;
import static org.omnomnom.dnd.sim.application.encounter.StoryBookTest.SECOND;
import static org.omnomnom.dnd.sim.application.encounter.StoryBookTest.THIRD;
import static org.omnomnom.dnd.sim.application.encounter.StoryBookTest.foe;
import static org.omnomnom.dnd.sim.application.encounter.StoryBookTest.hero;
import static org.omnomnom.dnd.sim.application.encounter.StoryBookTest.hit;
import static org.omnomnom.dnd.sim.application.encounter.StoryBookTest.inTurn;
import static org.omnomnom.dnd.sim.application.encounter.StoryBookTest.spec;
import static org.omnomnom.dnd.sim.application.encounter.StoryBookTest.strike;
import static org.omnomnom.dnd.sim.application.encounter.StoryDeedsTest.burst;
import static org.omnomnom.dnd.sim.application.encounter.StoryDeedsTest.caster;
import static org.omnomnom.dnd.sim.application.encounter.StoryDeedsTest.failing;
import static org.omnomnom.dnd.sim.application.encounter.StoryDeedsTest.mastered;
import static org.omnomnom.dnd.sim.application.encounter.StoryDeedsTest.spell;
import static org.omnomnom.dnd.sim.application.encounter.StoryDeedsTest.strong;
import static org.omnomnom.dnd.sim.application.encounter.StoryDeedsTest.with;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.omnomnom.dnd.sim.domain.combat.AttackKind;
import org.omnomnom.dnd.sim.domain.combat.AttackProfile;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.CombatantSpec;
import org.omnomnom.dnd.sim.domain.combat.Conditions;
import org.omnomnom.dnd.sim.domain.combat.Encounter;
import org.omnomnom.dnd.sim.domain.combat.Feature;
import org.omnomnom.dnd.sim.domain.combat.LastStand;
import org.omnomnom.dnd.sim.domain.combat.LegendaryOption;
import org.omnomnom.dnd.sim.domain.combat.Limits;
import org.omnomnom.dnd.sim.domain.combat.Mastery;
import org.omnomnom.dnd.sim.domain.combat.Parry;
import org.omnomnom.dnd.sim.domain.combat.ResourceIds;
import org.omnomnom.dnd.sim.domain.combat.ResourceSpec;
import org.omnomnom.dnd.sim.domain.combat.Rider;
import org.omnomnom.dnd.sim.domain.combat.SaveAction;
import org.omnomnom.dnd.sim.domain.combat.SaveReroll;
import org.omnomnom.dnd.sim.domain.combat.SavingThrow;
import org.omnomnom.dnd.sim.domain.combat.SpellMark;
import org.omnomnom.dnd.sim.domain.combat.StrikeBack;
import org.omnomnom.dnd.sim.domain.combat.TurnApi;
import org.omnomnom.dnd.sim.domain.combat.TurnPolicy;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.event.FightWatch;
import org.omnomnom.dnd.sim.domain.combat.spell.Spell;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellKind;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellcastingSpec;
import org.omnomnom.dnd.sim.domain.content.feature.UncannyDodgeFeature;
import org.omnomnom.dnd.sim.domain.content.feature.WildShapeFeature;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterTraits;
import org.omnomnom.dnd.sim.domain.content.spell.SpellCatalog;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Area;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.grid.Grid;
import org.omnomnom.dnd.sim.domain.grid.Route;
import org.omnomnom.dnd.sim.domain.rng.LabeledRandom;

/**
 * Each part of a {@link ToldFight}, from fights laid out by hand as those of {@link StoryBookTest} are: the order is set by
 * each creature's Initiative bonus, an attack is at +20 against Armor Class 1 unless the test says otherwise, and damage is a
 * fixed number.
 */
class ToldFightWatchTest {

    private static final Grid OPEN = Grid.open(12, 6);
    private static final long SEED = 7;
    private static final String HERO = "hero";
    private static final String FRIEND = "hero-2";
    private static final String FOE = "foe";
    /** One whose first death saving throw is no natural 20, as {@link #FRIEND}'s is. */
    private static final String FALLEN = "fallen";

    private static ToldFight tell(int rounds, Map<String, TurnPolicy> policies, Combatant... fighters) {
        List<Combatant> all = List.of(fighters);
        ToldFightWatch watch = new ToldFightWatch(all);
        Encounter.RunResult result = Encounter.builder(OPEN, all, new LabeledRandom(SEED))
                .policyFor(c -> policies.getOrDefault(c.id(), TurnPolicy.IDLE))
                .sink(watch)
                .build()
                .run(rounds);
        return watch.told(new FightPick(SEED, 3), result.rounds(),
                new ToldFight.Outcome(result.winner(), StoryBook.step(all, result.winner())),
                c -> new ToldFight.Creature(c.name(), c.id(), c.side()));
    }

    private static ToldFight.Turn turn(ToldFight fight, int round, String id) {
        return fight.rounds().get(round - 1).turns().stream().filter(t -> t.id().equals(id)).findFirst().orElseThrow();
    }

    private static List<ToldFight.Turn> turns(ToldFight fight) {
        return fight.rounds().stream().flatMap(r -> r.turns().stream()).toList();
    }

    /** Every deed of the fight, in the order it is told. */
    private static List<ToldFight.Deed> deeds(ToldFight fight) {
        return fight.rounds().stream().flatMap(r -> r.turns().stream()).flatMap(t -> t.deeds().stream()).toList();
    }

    /** A deed that somebody used. */
    private static ToldFight.Deed deed(String by, String name, boolean outOfTurn, ToldFight.Hit... hits) {
        return new ToldFight.Deed(by, name, true, outOfTurn, List.of(hits), List.of(), List.of());
    }

    /** What only came about, by what {@code by} caused or to {@code by} itself. */
    private static ToldFight.Deed came(String by, String name, boolean outOfTurn, ToldFight.Hit... hits) {
        return new ToldFight.Deed(by, name, false, outOfTurn, List.of(hits), List.of(), List.of());
    }

    private static ToldFight.Hit took(String on, int taken) {
        return new ToldFight.Hit(on, taken, false, false, false, false);
    }

    private static ToldFight.Hit dropped(String on, int taken) {
        return new ToldFight.Hit(on, taken, true, false, false, false);
    }

    private static ToldFight.Hit saved(String on, int taken) {
        return new ToldFight.Hit(on, taken, false, false, false, true);
    }

    // ---- the fight as a whole ------------------------------------------------------------------

    @Test
    void aFightSaysWhichItIsWhoIsInItAndHowItStarts() {
        ToldFight fight = tell(2, Map.of(), hero(HERO, 40, 0, LAST), foe(FOE, 100, 0, FIRST));
        assertThat(fight)
                .extracting(ToldFight::seed, ToldFight::run, ToldFight::winner, ToldFight::roundCount, ToldFight::ending)
                .containsExactly(SEED, 3, null, 2, 3);
        assertThat(fight.order()).containsExactly(FOE, HERO);
        assertThat(fight.maxHp()).containsExactly(entry(FOE, 100), entry(HERO, 40));
        assertThat(fight.creatures()).containsExactly(
                entry(FOE, new ToldFight.Creature(FOE, FOE, Side.ENEMY)),
                entry(HERO, new ToldFight.Creature(HERO, HERO, Side.PARTY)));
        assertThat(fight.rounds()).extracting(ToldFight.Round::round).containsExactly(1, 2);
    }

    @Test
    void aHitIsADeedOfTheTurnWithWhatWasReallyTaken() {
        ToldFight fight = tell(1, Map.of(HERO, strike(FOE, 7)), hero(HERO, 40, 0, FIRST), foe(FOE, 100, 0, LAST));
        ToldFight.Round round = fight.rounds().getFirst();
        assertThat(round.turns()).containsExactly(
                new ToldFight.Turn(HERO, ToldFight.TurnKind.ATTACKED, null, List.of(deed(HERO, "Blow", false, took(FOE, 7)))),
                new ToldFight.Turn(FOE, ToldFight.TurnKind.OTHER, null, List.of()));
        assertThat(round.hpAtEnd()).containsExactly(entry(HERO, 40), entry(FOE, 93));
        assertThat(round.stateAtEnd()).containsExactly(entry(HERO, ToldFight.State.UP), entry(FOE, ToldFight.State.UP));
    }

    @Test
    void anAttackThatMissesIsAHitThatSaysSo() {
        Combatant foe = new Combatant(spec(FOE, Side.ENEMY, 100, new Cell(0, 1), LAST).ac(30).build());
        AttackProfile weak = AttackProfile.builder("Blow", AttackKind.MELEE, 0, Dice.of(0, 1, 7), DamageType.SLASHING).reachFt(60).build();
        ToldFight fight = tell(1, Map.of(HERO, inTurn(api -> api.attack(foe, weak))), hero(HERO, 40, 0, FIRST), foe);
        assertThat(deeds(fight)).containsExactly(
                deed(HERO, "Blow", false, new ToldFight.Hit(FOE, 0, false, false, true, false)));
    }

    @Test
    void whatAGrazeTakesWithAMissIsAHitOfItsOwnInTheSameDeed() {
        AttackProfile sword = mastered("Greatsword", -20, Mastery.GRAZE);
        Combatant foe = failing(FOE, Side.ENEMY, 100, new Cell(0, 1), LAST);
        ToldFight fight = tell(1, Map.of(HERO, inTurn(api -> api.attack(foe, sword))), strong(), foe);
        assertThat(deeds(fight)).containsExactly(
                deed(HERO, "Greatsword", false, new ToldFight.Hit(FOE, 0, false, false, true, false), took(FOE, 4)));
    }

    @Test
    void theFurtherAttackOfACleaveIsASecondHitOfTheOneDeed() {
        AttackProfile axe = mastered("Axe", 20, Mastery.CLEAVE);
        Combatant first = new Combatant(spec("wolf-1", Side.ENEMY, 100, new Cell(1, 0), LAST).build());
        Combatant second = new Combatant(spec("wolf-2", Side.ENEMY, 100, new Cell(1, 1), LAST).build());
        ToldFight fight = tell(1, Map.of(HERO, inTurn(api -> api.attack(first, axe))), strong(), first, second);
        assertThat(deeds(fight)).containsExactly(deed(HERO, "Axe", false, took("wolf-1", 7), took("wolf-2", 3)));
    }

    @Test
    void twoAttacksWithOneWeaponAreTwoDeeds() {
        TurnPolicy twice = api -> {
            strike(FOE, 7).act(api);
            if (api.actionSurge()) {
                strike(FOE, 7).act(api);
            }
        };
        Combatant fighter = new Combatant(spec(HERO, Side.PARTY, 40, new Cell(0, 0), FIRST)
                .resources(List.of(new ResourceSpec(ResourceIds.ACTION_SURGE, 1, null, null)))
                .build());
        ToldFight fight = tell(1, Map.of(HERO, twice), fighter, foe(FOE, 100, 0, LAST));
        assertThat(deeds(fight)).containsExactly(
                deed(HERO, "Blow", false, took(FOE, 7)),
                deed(HERO, "Action Surge", false),
                deed(HERO, "Blow", false, took(FOE, 7)));
    }

    // ---- going down and dying ------------------------------------------------------------------

    @Test
    void aHeroBroughtDownIsToZeroAndNoKillAndItsTurnIsThatOfOneThatIsDown() {
        ToldFight fight = tell(1, Map.of(FOE, strike(FALLEN, 9)),
                hero(HERO, 40, 1, SECOND), hero(FALLEN, 5, 0, LAST), foe(FOE, 100, 0, FIRST));
        assertThat(deeds(fight)).containsExactly(deed(FOE, "Blow", false, dropped(FALLEN, 5)));
        assertThat(turn(fight, 1, FALLEN))
                .isEqualTo(new ToldFight.Turn(FALLEN, ToldFight.TurnKind.DOWN, null, List.of()));
        assertThat(fight.rounds().getFirst().stateAtEnd()).containsEntry(FALLEN, ToldFight.State.DOWN);
    }

    /** What the creature did not do: it got up by its death saving throw, which is no deed of a turn that it acted in. */
    @Test
    void aNaturalTwentyOnADeathSaveIsAHealingByTheFallenItself() {
        ToldFight fight = tell(1, Map.of(FOE, strike(FRIEND, 9)),
                hero(HERO, 40, 1, SECOND), hero(FRIEND, 5, 0, LAST), foe(FOE, 100, 0, FIRST));
        assertThat(turn(fight, 1, FRIEND)).isEqualTo(new ToldFight.Turn(FRIEND, ToldFight.TurnKind.DOWN, null, List.of(
                new ToldFight.Deed(FRIEND, "Death Saving Throw", false, true, List.of(), List.of(new ToldFight.Healed(FRIEND, 1, true)),
                        List.of()))));
        assertThat(fight.rounds().getFirst().stateAtEnd()).containsEntry(FRIEND, ToldFight.State.UP);
    }

    @Test
    void aMonsterThatDiesAtZeroIsBothToZeroAndAKillAndItsTurnIsThatOfTheDead() {
        Combatant dying = new Combatant(spec(FOE, Side.ENEMY, 5, new Cell(0, 1), LAST).diesAtZero(true).build());
        ToldFight fight = tell(1, Map.of(HERO, strike(FOE, 7)), hero(HERO, 40, 0, FIRST), dying,
                foe("other", 100, 1, SECOND));
        assertThat(deeds(fight)).containsExactly(
                deed(HERO, "Blow", false, new ToldFight.Hit(FOE, 5, true, true, false, false)));
        assertThat(turn(fight, 1, FOE).kind()).isEqualTo(ToldFight.TurnKind.DEAD);
        assertThat(fight.rounds().getFirst().stateAtEnd()).containsEntry(FOE, ToldFight.State.DEAD);
    }

    @Test
    void whatKillsTheFallenIsAKillWithoutASecondToZero() {
        SaveAction breath = breath(false);
        Combatant dragon = new Combatant(spec(FOE, Side.ENEMY, 100, new Cell(0, 0), FIRST)
                .saveActions(List.of(breath))
                .attacks(List.of(hit(5)))
                .build());
        Combatant fallen = failing(FALLEN, Side.PARTY, 5, new Cell(2, 0), SECOND);
        Combatant other = failing(HERO, Side.PARTY, 400, new Cell(3, 0), LAST);
        TurnPolicy twice = inTurn(api -> api.attack(fallen, hit(5)), api -> api.useSaveAction(breath, fallen.position()));
        ToldFight fight = tell(2, Map.of(FOE, twice), other, fallen, dragon);
        assertThat(turn(fight, 2, FOE).deeds().getFirst().hits())
                .contains(new ToldFight.Hit(FALLEN, 0, false, true, false, false, 1));
        assertThat(fight.rounds().getLast().stateAtEnd()).containsEntry(FALLEN, ToldFight.State.DEAD);
        // The hit says it: nobody died of a roll of its own, though one was rolled before.
        assertThat(turns(fight)).isNotEmpty().noneMatch(ToldFight.Turn::died);
    }

    @Test
    void aHitOnOneAtZeroSaysThatItCostADeathSavingThrow() {
        SaveAction breath = breath(false);
        Combatant dragon = new Combatant(spec(FOE, Side.ENEMY, 100, new Cell(0, 0), FIRST).saveActions(List.of(breath)).build());
        Combatant fallen = failing(FALLEN, Side.PARTY, 10, new Cell(2, 0), SECOND);
        ToldFight fight = tell(2,
                Map.of(FOE, inTurn(api -> api.attack(fallen, hit(14)), api -> api.useSaveAction(breath, fallen.position()))),
                failing(HERO, Side.PARTY, 400, new Cell(3, 0), LAST), fallen, dragon);
        assertThat(turn(fight, 1, FOE).deeds()).containsExactly(deed(FOE, "Blow", false, dropped(FALLEN, 10)));
        assertThat(turn(fight, 2, FOE).deeds().getFirst().hits())
                .contains(new ToldFight.Hit(FALLEN, 0, false, false, false, false, 1));
    }

    /** A Critical Hit fails two: the log says so once for each. */
    @Test
    void eachDeathSavingThrowThatOneHitFailsIsCounted() {
        ToldFightWatch watch = new ToldFightWatch(List.of(hero(FALLEN, 10, 0, LAST), foe(FOE, 100, 0, FIRST)));
        watch.accept(new CombatEvent.Round(1));
        watch.turnAhead(FOE);
        watch.hurt(FOE, FALLEN, 0, false, false);
        watch.accept(CombatEvent.DeathSave.failedByDamage(FALLEN));
        watch.accept(CombatEvent.DeathSave.failedByDamage(FALLEN));
        ToldFight fight = watch.told(new FightPick(SEED, 0), 1, new ToldFight.Outcome(null, 3),
                c -> new ToldFight.Creature(c.name(), c.id(), c.side()));
        assertThat(turn(fight, 1, FOE).deeds().getFirst().hits())
                .containsExactly(new ToldFight.Hit(FALLEN, 0, false, false, false, false, 2));
    }

    @Test
    void theTurnWhoseDeathSavingThrowKillsSaysThatItsCreatureDied() {
        Combatant foe = new Combatant(spec(FOE, Side.ENEMY, 100, new Cell(0, 0), FIRST).build());
        Combatant fallen = new Combatant(spec("fallen-3", Side.PARTY, 5, new Cell(2, 0), SECOND).build());
        ToldFight fight = tell(5, Map.of(FOE, inTurn(api -> api.attack(fallen, hit(9)))),
                hero(HERO, 400, 5, LAST), fallen, foe);
        assertThat(turn(fight, 3, "fallen-3")).isEqualTo(
                new ToldFight.Turn("fallen-3", ToldFight.TurnKind.DOWN, null, true, List.of()));
        assertThat(turns(fight)).filteredOn(ToldFight.Turn::died).hasSize(1);
        assertThat(fight.rounds().get(2).stateAtEnd()).containsEntry("fallen-3", ToldFight.State.DEAD);
    }

    @Test
    void aTurnThatTheEndOfTheFightForestallsIsNotThere() {
        Combatant dying = new Combatant(spec(FOE, Side.ENEMY, 5, new Cell(0, 1), LAST).diesAtZero(true).build());
        ToldFight fight = tell(3, Map.of(HERO, strike(FOE, 7)), hero(HERO, 40, 0, FIRST), dying);
        assertThat(fight.winner()).isEqualTo(Side.PARTY);
        assertThat(fight.rounds()).singleElement()
                .satisfies(r -> assertThat(r.turns()).extracting(ToldFight.Turn::id).containsExactly(HERO));
    }

    @Test
    void aHeroRaisedAndDownAgainInOneRoundHasBothBlowsAndTheHealingBetweenThem() {
        Combatant healer = new Combatant(spec(HERO, Side.PARTY, 40, new Cell(0, 0), SECOND)
                .resources(List.of(new ResourceSpec(ResourceIds.LAY_ON_HANDS, 20, null, null)))
                .build());
        Consumer<TurnApi> mend = api -> api.allAllies().stream()
                .filter(c -> c.id().equals(FALLEN))
                .findFirst()
                .ifPresent(api::layOnHands);
        ToldFight fight = tell(1, Map.of(FOE, strike(FALLEN, 9), HERO, inTurn(mend), "late", strike(FALLEN, 9)),
                healer, hero(FALLEN, 8, 1, LAST), foe(FOE, 100, 0, FIRST), foe("late", 100, 1, THIRD));
        assertThat(deeds(fight)).containsExactly(
                deed(FOE, "Blow", false, dropped(FALLEN, 8)),
                new ToldFight.Deed(HERO, "Lay on Hands", true, false, List.of(), List.of(new ToldFight.Healed(FALLEN, 8, true)), List.of()),
                deed("late", "Blow", false, dropped(FALLEN, 8)));
        assertThat(turn(fight, 1, HERO).kind()).isEqualTo(ToldFight.TurnKind.HELPED_ONLY);
        assertThat(fight.rounds().getFirst().hpAtEnd()).containsEntry(FALLEN, 0);
    }

    @Test
    void aHealThatGivesNothingBackIsNotListed() {
        Combatant healed = hero(HERO, 40, 0, FIRST);
        ToldFightWatch watch = new ToldFightWatch(List.of(healed));
        watch.turnAhead(HERO);
        watch.turnCame(HERO, FightWatch.TurnFate.ACTS);
        watch.accept(new CombatEvent.Round(1));
        watch.turnAhead(HERO);
        watch.turnCame(HERO, FightWatch.TurnFate.ACTS);
        watch.healed(HERO, HERO, 0, false);
        ToldFight fight = watch.told(new FightPick(SEED, 0), 1, new ToldFight.Outcome(null, 3),
                c -> new ToldFight.Creature(c.name(), c.id(), c.side()));
        assertThat(deeds(fight)).isEmpty();
    }

    @Test
    void damageThatTemporaryHitPointsSwallowWholeIsAHitOfNothing() {
        Combatant foe = foe(FOE, 100, 0, LAST);
        foe.grantTempHp(10);
        ToldFight fight = tell(1, Map.of(HERO, strike(FOE, 7)), hero(HERO, 40, 0, FIRST), foe);
        assertThat(deeds(fight)).containsExactly(deed(HERO, "Blow", false, took(FOE, 0)));
        assertThat(fight.rounds().getFirst().hpAtEnd()).containsEntry(FOE, 100);
    }

    // ---- saving throws -------------------------------------------------------------------------

    private static SaveAction breath(boolean halfOnSuccess) {
        return new SaveAction("Fire Breath", SaveAction.Cost.ACTION, new Area.Cone(30), Ability.DEX, 10,
                Dice.of(0, 1, 9), DamageType.FIRE, List.of(), halfOnSuccess, false, new SaveAction.Usage.AtWill(), List.of(), null,
                null);
    }

    @ParameterizedTest
    @CsvSource({"true, 4", "false, 0"})
    void whoSucceedsOnTheSaveIsSaidToHaveSavedWithWhatItTookAllTheSame(boolean halfOnSuccess, int taken) {
        SaveAction breath = breath(halfOnSuccess);
        Combatant dragon = new Combatant(spec(FOE, Side.ENEMY, 100, new Cell(0, 0), FIRST).saveActions(List.of(breath)).build());
        Combatant nimble = new Combatant(spec(HERO, Side.PARTY, 40, new Cell(2, 0), LAST).saveBonuses(Map.of(Ability.DEX, 100)).build());
        Combatant slow = failing(FRIEND, Side.PARTY, 40, new Cell(3, 0), LAST);
        ToldFight fight = tell(1, Map.of(FOE, inTurn(api -> api.useSaveAction(breath, nimble.position()))), dragon, nimble, slow);
        assertThat(deeds(fight)).containsExactly(deed(FOE, "Fire Breath", false, saved(HERO, taken), took(FRIEND, 9)));
        assertThat(turn(fight, 1, FOE).kind()).isEqualTo(ToldFight.TurnKind.ATTACKED);
    }

    // ---- out of turn ---------------------------------------------------------------------------

    @Test
    void anOpportunityAttackIsADeedOutOfTurnInTheTurnOfWhoLeaves() {
        AttackProfile bite = AttackProfile.builder("Bite", AttackKind.MELEE, 20, Dice.of(0, 1, 4), DamageType.PIERCING)
                .reachFt(5)
                .build();
        Combatant biter = new Combatant(spec(FOE, Side.ENEMY, 100, new Cell(0, 1), LAST).attacks(List.of(bite)).build());
        ToldFight fight = tell(1,
                Map.of(HERO, api -> api.move(new Route(List.of(new Cell(0, 0), new Cell(1, 0), new Cell(2, 0))))),
                hero(HERO, 40, 0, FIRST), biter);
        assertThat(turn(fight, 1, HERO).deeds()).containsExactly(deed(FOE, "Bite", true, took(HERO, 4)));
        assertThat(turn(fight, 1, HERO).kind()).isEqualTo(ToldFight.TurnKind.OTHER);
    }

    @Test
    void aLegendaryActionIsADeedOutOfTurnAtTheEndOfAnothersTurn() {
        Combatant boss = new Combatant(spec(FOE, Side.ENEMY, 100, new Cell(0, 1), LAST)
                .legendaryActions(1)
                .legendaryOptions(List.of(new LegendaryOption("Pounce", List.of(hit(3)), 0, false)))
                .build());
        ToldFight fight = tell(1, Map.of(HERO, strike(FOE, 7)), hero(HERO, 40, 0, FIRST), boss);
        assertThat(turn(fight, 1, HERO).deeds()).containsExactly(
                deed(HERO, "Blow", false, took(FOE, 7)), deed(FOE, "Blow", true, took(HERO, 3)));
    }

    /** A creature whose blows are turned into misses, with this counterattack if any. */
    private static Combatant parrying(String name, AttackProfile counter) {
        return new Combatant(spec(FOE, Side.ENEMY, 100, new Cell(0, 1), LAST)
                .ac(21)
                .features(List.of(() -> new StoryBookTest.Rank(LAST), () -> new MonsterTraits.Parries(new Parry(name, 30, counter))))
                .build());
    }

    @Test
    void aRiposteIsAReactionOfItsOwnBesideTheAttackItTurns() {
        AttackProfile rapier = AttackProfile.builder("Rapier", AttackKind.MELEE, 20, Dice.of(0, 1, 6), DamageType.PIERCING)
                .reachFt(5)
                .build();
        ToldFight fight = tell(1, Map.of(HERO, strike(FOE, 7)), hero(HERO, 40, 0, FIRST), parrying("Riposte", rapier));
        assertThat(turn(fight, 1, HERO).deeds()).containsExactly(
                deed(HERO, "Blow", false, new ToldFight.Hit(FOE, 0, false, false, true, false)),
                deed(FOE, "Rapier", true, took(HERO, 6)),
                deed(FOE, "Riposte", true));
    }

    private static Feature rebuke() {
        return new Feature() {
            @Override
            public String id() {
                return "rebuke";
            }

            @Override
            public Optional<StrikeBack> strikesBack(Combatant self, Combatant source, int distanceFt) {
                return Optional.of(new StrikeBack("Rebuke", Ability.DEX, 10, Dice.of(0, 1, 8), DamageType.FIRE, true));
            }
        };
    }

    @Test
    void whatStrikesBackOnTheSaveOfItsTargetSaysThatItSaved() {
        Combatant nimble = new Combatant(spec(HERO, Side.PARTY, 40, new Cell(0, 0), FIRST).saveBonuses(Map.of(Ability.DEX, 100)).build());
        Combatant rebuking = new Combatant(with(spec(FOE, Side.ENEMY, 100, new Cell(0, 1), LAST), LAST, rebuke()).build());
        ToldFight fight = tell(1, Map.of(HERO, strike(FOE, 7)), nimble, rebuking);
        assertThat(deeds(fight)).containsExactly(
                deed(HERO, "Blow", false, took(FOE, 7)), deed(FOE, "Rebuke", true, saved(HERO, 4)));
    }

    // ---- Reactions -----------------------------------------------------------------------------

    /** Every way that a fight spends a Reaction. */
    enum Reacting {
        OPPORTUNITY_ATTACK, STRIKE_BACK, PARRY, PARRY_AND_COUNTER, SAVE_REROLL, SHIELD, BLUNTING
    }

    private static final AttackProfile BITE = AttackProfile.builder("Bite", AttackKind.MELEE, 20, Dice.of(0, 1, 4), DamageType.PIERCING)
            .reachFt(5)
            .build();

    private static Feature secondChance() {
        return new Feature() {
            @Override
            public String id() {
                return "second-chance";
            }

            @Override
            public Optional<SaveReroll> rerollsForAnAlly(Combatant self, SavingThrow save, int distanceFt) {
                return Optional.of(new SaveReroll("Second Chance", 0, true));
            }
        };
    }

    /** The hero that has this Reaction and no other. */
    private static Combatant reactor(Reacting kind) {
        CombatantSpec.Builder spec = spec(HERO, Side.PARTY, 40, new Cell(0, 0), FIRST);
        AttackProfile rapier = AttackProfile.builder("Rapier", AttackKind.MELEE, 20, Dice.of(0, 1, 6), DamageType.PIERCING)
                .reachFt(5)
                .build();
        return new Combatant(switch (kind) {
            case OPPORTUNITY_ATTACK -> spec.build();
            case STRIKE_BACK -> with(spec, FIRST, rebuke()).build();
            case PARRY -> with(spec.ac(21), FIRST, new MonsterTraits.Parries(new Parry("Parry", 30, null))).build();
            case PARRY_AND_COUNTER -> with(spec.ac(21), FIRST, new MonsterTraits.Parries(new Parry("Riposte", 30, rapier))).build();
            case SAVE_REROLL -> with(spec, FIRST, secondChance()).build();
            case SHIELD -> spec.ac(36).spellcasting(StoryDeedsTest.casting(SpellCatalog.SHIELD)).build();
            case BLUNTING -> with(spec, FIRST, new UncannyDodgeFeature()).build();
        });
    }

    /**
     * The turn in which the hero reacts: its own wherever a Reaction can fall into it, as it walks away and takes an
     * opportunity attack. The opportunity attack is never in its maker's turn, and a save that takes a turn is an ally's.
     */
    private static ToldFight.Turn turnWith(Reacting kind) {
        CombatantSpec.Builder foe = spec(FOE, Side.ENEMY, 100, new Cell(0, 1), LAST).attacks(List.of(BITE));
        if (kind == Reacting.SAVE_REROLL) {
            Combatant held = failing(FRIEND, Side.PARTY, 40, new Cell(1, 0), LAST);
            ToldFight fight = tell(1, Map.of(FOE, inTurn(cast(HOLD, FRIEND))), reactor(kind), held,
                    new Combatant(foe.spellcasting(StoryDeedsTest.casting(HOLD)).build()));
            return turn(fight, 1, FOE);
        }
        // With its action spent: a caster keeps the one spell slot of its own turn for that until then.
        TurnPolicy walks = api -> {
            api.dash();
            api.move(new Route(List.of(new Cell(0, 0), new Cell(1, 0), new Cell(2, 0))));
        };
        return turn(tell(1, Map.of(HERO, walks), reactor(kind), new Combatant(foe.build())), 1, HERO);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            OPPORTUNITY_ATTACK | foe:Bite
            STRIKE_BACK        | foe:Bite hero:Rebuke
            PARRY              | foe:Bite hero:Parry
            PARRY_AND_COUNTER  | foe:Bite hero:Rapier hero:Riposte
            SAVE_REROLL        | hero:Second_Chance
            SHIELD             | foe:Bite hero:Shield
            BLUNTING           | foe:Bite hero:Uncanny_Dodge
            """)
    void everyReactionIsOutOfTurnAlsoInOnesOwn(Reacting kind, String outOfTurn) {
        assertThat(turnWith(kind).deeds())
                .filteredOn(ToldFight.Deed::outOfTurn)
                .extracting(d -> d.by() + ":" + d.name().replace(' ', '_'))
                .containsExactlyInAnyOrder(outOfTurn.split(" "));
    }

    /** A Shield is logged as any spell is, without what it cost. */
    @Test
    void aShieldInItsCastersOwnTurnIsNoDeedOfThatTurn() {
        assertThat(turnWith(Reacting.SHIELD).deeds()).containsExactly(
                deed(HERO, "Dash", false),
                deed(FOE, "Bite", true, new ToldFight.Hit(HERO, 0, false, false, true, false)),
                deed(HERO, "Shield", true));
    }

    @Test
    void theDeedOfAReactionIsOneOfItsOwnAndWhatFollowsIsNot() {
        ToldFightWatch watch = inHerosTurn();
        toldUnderWay(watch, HERO, "Axe");
        watch.deedBegins(HERO, "Bite", false);
        watch.deedEnds();
        watch.reacted(HERO);
        toldUnderWay(watch, HERO, "Bite");
        watch.reacted(HERO);
        watch.used(HERO, "Shield", false);
        toldAfter(watch, HERO, "Cut");
        assertThat(onlyTurn(watch).deeds()).containsExactly(
                deed(HERO, "Axe", false), deed(HERO, "Bite", true), deed(HERO, "Shield", true), deed(HERO, "Cut", false));
    }

    @Test
    void aReactionThatNoDeedCameForIsForgottenWithTheTurn() {
        ToldFightWatch watch = inHerosTurn();
        watch.reacted(FOE);
        watch.turnAhead(FOE);
        watch.turnCame(FOE, FightWatch.TurnFate.ACTS);
        toldAfter(watch, FOE, "Bite");
        assertThat(turnsOf(watch).get(1).deeds()).containsExactly(deed(FOE, "Bite", false));
    }

    // ---- saving throw and damage of one creature -----------------------------------------------

    /** A save is put to the damage that follows it, once: what comes after is a hit of its own. */
    @Test
    void aSecondLotOfDamageAfterASaveIsAHitOfItsOwn() {
        ToldFightWatch watch = inHerosTurn();
        watch.deedBegins(HERO, "Burst", false);
        watch.saved(HERO, FOE);
        watch.hurt(HERO, FOE, 3, false, false);
        watch.hurt(HERO, FOE, 2, false, false);
        watch.deedEnds();
        watch.used(HERO, "Burst", false);
        assertThat(onlyTurn(watch).deeds()).containsExactly(deed(HERO, "Burst", false, saved(FOE, 3), took(FOE, 2)));
    }

    // ---- damage that no use accounts for -------------------------------------------------------

    private static Feature dying(SaveAction atDeath) {
        return new Feature() {
            @Override
            public String id() {
                return "bursting";
            }

            @Override
            public Optional<SaveAction> onDeath() {
                return Optional.of(atDeath);
            }
        };
    }

    @Test
    void aBurstAtDeathIsOneDeedOfTheDeadBesideTheBlowThatKilled() {
        Feature bursting = dying(burst("Death Burst", SaveAction.Cost.NOTHING, 3));
        Combatant mephit = new Combatant(with(spec(FOE, Side.ENEMY, 5, new Cell(0, 1), LAST).diesAtZero(true), LAST, bursting).build());
        ToldFight fight = tell(1, Map.of(HERO, strike(FOE, 7)), failing(HERO, Side.PARTY, 40, new Cell(0, 0), FIRST), mephit);
        assertThat(deeds(fight)).containsExactly(
                deed(HERO, "Blow", false, new ToldFight.Hit(FOE, 5, true, true, false, false)),
                deed(FOE, "Death Burst", true, took(HERO, 3)));
    }

    @Test
    void whatAnAuraHurtsIsADeedOfItsBearerEachTime() {
        Feature aura = new Feature() {
            @Override
            public String id() {
                return "reeking";
            }

            @Override
            public Optional<SaveAction> aura(Combatant self) {
                return Optional.of(burst("Fire Aura", SaveAction.Cost.NOTHING, 3));
            }
        };
        Combatant demon = new Combatant(with(spec(FOE, Side.ENEMY, 100, new Cell(0, 1), LAST), LAST, aura).build());
        ToldFight fight = tell(2, Map.of(), failing(HERO, Side.PARTY, 40, new Cell(0, 0), FIRST), demon);
        assertThat(turn(fight, 1, HERO).deeds()).containsExactly(came(FOE, "Fire Aura", true, took(HERO, 3)));
        assertThat(turn(fight, 2, HERO).deeds()).containsExactly(came(FOE, "Fire Aura", true, took(HERO, 3)));
    }

    // ---- what only comes about -----------------------------------------------------------------

    private static final class Standing implements Feature {
        @Override
        public String id() {
            return "standing";
        }

        @Override
        public int startOfTurnHealing(Combatant self) {
            return 5;
        }

        @Override
        public Optional<LastStand> saveAgainstDropping(Combatant self, int dealt, Set<DamageType> types, boolean critical) {
            return Optional.of(LastStand.unfailing("Relentless Rage", 9));
        }
    }

    /** Neither is a use of anything, and each goes by what gave the Hit Points: from the one it has kept they rise to 9. */
    @Test
    void whatACreatureHasBackByItselfGoesByItsCause() {
        Combatant tough = new Combatant(with(spec(FOE, Side.ENEMY, 20, new Cell(0, 1), LAST), LAST, new Standing()).build());
        ToldFight fight = tell(1, Map.of(HERO, strike(FOE, 30)), hero(HERO, 40, 0, FIRST), tough);
        assertThat(deeds(fight)).containsExactly(
                deed(HERO, "Blow", false, took(FOE, 19)),
                new ToldFight.Deed(FOE, "Relentless Rage", false, true, List.of(), List.of(new ToldFight.Healed(FOE, 8, false)),
                        List.of()),
                new ToldFight.Deed(FOE, "Regeneration", false, false, List.of(), List.of(new ToldFight.Healed(FOE, 5, false)),
                        List.of()));
    }

    private static final class Soaking implements Feature {
        @Override
        public String id() {
            return "soaking";
        }

        @Override
        public boolean absorbs(DamageType type) {
            return type == DamageType.FIRE;
        }
    }

    /** The blow takes 7, and of the 9 of the breath that follows it takes in as much. */
    @Test
    void whatIsTakenInAsHitPointsIsAbsorption() {
        SaveAction breath = breath(false);
        Combatant foe = new Combatant(with(spec(FOE, Side.ENEMY, 100, new Cell(1, 0), LAST)
                .saveBonuses(Map.of(Ability.DEX, -50)), LAST, new Soaking()).build());
        Combatant hero = new Combatant(spec(HERO, Side.PARTY, 40, new Cell(0, 0), FIRST).saveActions(List.of(breath)).build());
        ToldFight fight = tell(2,
                Map.of(HERO, inTurn(api -> api.attack(foe, hit(7)), api -> api.useSaveAction(breath, foe.position()))),
                hero, foe);
        assertThat(turn(fight, 2, HERO).deeds()).contains(new ToldFight.Deed(
                FOE, "Absorption", false, true, List.of(), List.of(new ToldFight.Healed(FOE, 7, false)), List.of()));
        assertThat(fight.rounds().getLast().hpAtEnd()).containsEntry(FOE, 100);
    }

    /** What a hold put on earlier brings is no start of the deed of its name that the same creature then begins. */
    @Test
    void whatCameAboutIsNotTakenForADeedOfItsNameThatBeginsAfterIt() {
        ToldFightWatch watch = inHerosTurn();
        watch.accept(CombatEvent.ConditionChange.gained(HERO, Condition.PRONE, FOE, "Roar"));
        toldAfter(watch, FOE, "Roar");
        assertThat(onlyTurn(watch).deeds()).extracting(ToldFight.Deed::used).containsExactly(false, true);
    }

    @Test
    void whatRestoresIsNotTakenForAUseThatFollowsNorForOneOfTheDeedUnderWay() {
        ToldFightWatch watch = inHerosTurn();
        watch.restored(HERO, "Absorption", 0, false);
        watch.deedBegins(HERO, "Burst", false);
        watch.restored(HERO, "Absorption", 3, false);
        watch.restored(HERO, "Absorption", 2, false);
        watch.deedEnds();
        watch.used(HERO, "Burst", false);
        watch.used(HERO, "Absorption", false);
        assertThat(onlyTurn(watch).deeds()).containsExactly(
                deed(HERO, "Burst", false),
                new ToldFight.Deed(HERO, "Absorption", false, false, List.of(),
                        List.of(new ToldFight.Healed(HERO, 3, false), new ToldFight.Healed(HERO, 2, false)), List.of()),
                deed(HERO, "Absorption", false));
    }

    /** What is lasting is told under the name of what brought it, and a blow of that name in the same turn is another. */
    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void whatIsNoUseIsNotOneWithAUseOfItsNameThatFollows(boolean onItsOwnSide) {
        ToldFightWatch watch = inHerosTurn();
        watch.deedBegins(FOE, "Bite", false);
        watch.hurt(FOE, HERO, 2, false, false);
        watch.deedEnds();
        watch.accept(onItsOwnSide
                ? new CombatEvent.CaughtFriends(FOE, "Bite", 1, 2, 2)
                : new CombatEvent.AbilityUse(FOE, "Bite", CombatEvent.AbilityUse.NO_COST, 1, 2, 2));
        toldAfter(watch, FOE, "Bite");
        assertThat(onlyTurn(watch).deeds()).containsExactly(came(FOE, "Bite", true, took(HERO, 2)), deed(FOE, "Bite", true));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            stunning-strike   | Stunning Strike
            mastery-topple    | Topple
            Hypnotic Pattern  | Hypnotic Pattern
            """)
    void aCauseIsANameToShow(String cause, String shown) {
        ToldFightWatch watch = inHerosTurn();
        watch.accept(CombatEvent.ConditionChange.gained(FOE, Condition.STUNNED, HERO, cause));
        watch.turnAhead(FOE);
        watch.turnCame(FOE, FightWatch.TurnFate.LOST);
        watch.turnEnded(FOE);
        assertThat(turnsOf(watch)).first().satisfies(t -> assertThat(t.deeds()).extracting(ToldFight.Deed::name)
                .containsExactly(shown));
        assertThat(turnsOf(watch).get(1).lostTo()).isEqualTo(new ToldFight.LostTo(HERO, shown));
    }

    // ---- turns taken and conditions ------------------------------------------------------------

    private static final Spell HOLD = spell("Hold", 1,
            new SpellKind.Control(Ability.WIS, Condition.PARALYZED, 3, false, null, null, null));

    private static Consumer<TurnApi> cast(Spell spell, String at) {
        return api -> api.enemies().stream().filter(c -> c.id().equals(at)).findFirst().ifPresent(c -> api.castSpell(spell, c));
    }

    @Test
    void aSpellThatTakesHoldIsListedAndTheTurnItTakesSaysWhoAndWithWhat() {
        ToldFight fight = tell(1, Map.of(HERO, inTurn(cast(HOLD, FOE))),
                caster(HERO, 0, FIRST, HOLD), failing(FOE, Side.ENEMY, 100, new Cell(0, 1), LAST));
        assertThat(turn(fight, 1, HERO).deeds()).containsExactly(new ToldFight.Deed(
                HERO, "Hold", true, false, List.of(), List.of(), List.of(new ToldFight.Hold(FOE, Condition.PARALYZED))));
        assertThat(turn(fight, 1, FOE)).isEqualTo(new ToldFight.Turn(
                FOE, ToldFight.TurnKind.LOST, new ToldFight.LostTo(HERO, "Hold"), List.of()));
    }

    /** A command brings no condition but Prone, and that to nobody who lies already: the turn still says what took it. */
    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void aCommandedTurnSaysWithWhatAlsoWhereTheCreatureLayAlready(boolean lying) {
        Rider grovel = new Rider(Set.of(), Rider.Until.END_OF_TARGET_TURN, null, Limits.NONE.compelling(Limits.Compulsion.GROVEL), null,
                false);
        SaveAction command = new SaveAction("Command", SaveAction.Cost.ACTION, new Area.Single(60, 1), Ability.WIS, 15, null, null,
                List.of(), false, false, new SaveAction.Usage.AtWill(), List.of(grovel), null, SpellMark.at(1));
        Combatant hero = failing(HERO, Side.PARTY, 40, new Cell(0, 0), LAST);
        if (lying) {
            hero.addCondition(Condition.PRONE);
        }
        Combatant devil = new Combatant(spec(FOE, Side.ENEMY, 100, new Cell(0, 1), FIRST).saveActions(List.of(command)).build());
        ToldFight fight = tell(1, Map.of(FOE, inTurn(api -> api.useSaveAction(command, hero.position()))), hero, devil);
        ToldFight.Turn taken = turn(fight, 1, HERO);
        assertThat(taken.kind()).isEqualTo(ToldFight.TurnKind.LOST);
        assertThat(taken.lostTo()).isEqualTo(new ToldFight.LostTo(FOE, "Command"));
    }

    @Test
    void aTurnThatTwoHoldDownGoesToTheOlderHold() {
        ToldFight fight = tell(1, Map.of(HERO, inTurn(cast(HOLD, FOE)), FRIEND, inTurn(cast(HOLD, FOE))),
                caster(HERO, 0, SECOND, HOLD), caster(FRIEND, 1, FIRST, HOLD),
                failing(FOE, Side.ENEMY, 100, new Cell(0, 1), LAST));
        assertThat(turn(fight, 1, FOE).lostTo()).isEqualTo(new ToldFight.LostTo(FRIEND, "Hold"));
    }

    @Test
    void aConditionThatAHitBringsIsOnTheDeed() {
        AttackProfile trip = AttackProfile.builder("Trip", AttackKind.MELEE, 20, Dice.of(0, 1, 2), DamageType.SLASHING)
                .reachFt(5)
                .onHit(Rider.of(Condition.PRONE, Rider.Until.OPEN))
                .build();
        Combatant foe = foe(FOE, 100, 0, LAST);
        ToldFight fight = tell(1, Map.of(HERO, inTurn(api -> api.attack(foe, trip))), hero(HERO, 40, 0, FIRST), foe);
        assertThat(deeds(fight)).containsExactly(new ToldFight.Deed(
                HERO, "Trip", true, false, List.of(took(FOE, 2)), List.of(), List.of(new ToldFight.Hold(FOE, Condition.PRONE))));
    }

    @Test
    void aHeroThatFallsAndLiesThereIsNobodysDeed() {
        ToldFight fight = tell(1, Map.of(FOE, strike(FALLEN, 9)),
                hero(HERO, 40, 1, LAST), hero(FALLEN, 5, 0, SECOND), foe(FOE, 100, 0, FIRST));
        assertThat(deeds(fight)).singleElement()
                .satisfies(d -> assertThat(d.conditions()).isEmpty());
    }

    private static Combatant bard(int saves) {
        SpellcastingSpec casting = new SpellcastingSpec(Ability.CHA, List.of(new SpellcastingSpec.Slot(3, 4)), List.of(),
                List.of(SpellCatalog.HASTE), false);
        return new Combatant(spec(HERO, Side.PARTY, 40, new Cell(0, 0), FIRST)
                .saveBonuses(Map.of(Ability.CON, saves))
                .spellcasting(casting)
                .build());
    }

    @Test
    void aHasteThatEndsTakesTheTurnOfTheCompanion() {
        Consumer<TurnApi> haste = api -> api.allAllies().stream()
                .filter(c -> c.id().equals(FRIEND))
                .findFirst()
                .ifPresent(c -> api.castSpell(SpellCatalog.HASTE, c));
        ToldFight fight = tell(1, Map.of(HERO, inTurn(haste), FOE, strike(HERO, 5)),
                bard(-1000), hero(FRIEND, 40, 1, LAST), foe(FOE, 100, 0, SECOND));
        assertThat(turn(fight, 1, FRIEND)).isEqualTo(new ToldFight.Turn(
                FRIEND, ToldFight.TurnKind.LOST, new ToldFight.LostTo(HERO, "Haste"), List.of()));
        assertThat(turn(fight, 1, HERO).kind()).isEqualTo(ToldFight.TurnKind.HELPED_ONLY);
    }

    @ParameterizedTest
    @CsvSource({"-1000, DOWN", "1000, LOST"})
    void aConcentrationThatBreaksFreesTheCreature(int saves, ToldFight.TurnKind kind) {
        Combatant holder = new Combatant(spec(HERO, Side.PARTY, 40, new Cell(0, 0), FIRST)
                .saveBonuses(Map.of(Ability.CON, saves))
                .spellcasting(new SpellcastingSpec(Ability.INT, List.of(new SpellcastingSpec.Slot(1, 3)), List.of(), List.of(HELD), false))
                .build());
        AttackProfile blade = AttackProfile.builder("Blade", AttackKind.MELEE, 20, Dice.of(0, 1, 5), DamageType.SLASHING).reachFt(60)
                .build();
        TurnPolicy stab = api -> api.enemies().stream()
                .filter(c -> c.id().equals(HERO))
                .findFirst()
                .ifPresent(c -> api.attack(c, blade));
        ToldFight fight = tell(1, Map.of(HERO, inTurn(cast(HELD, FOE)), "other", stab),
                holder, failing(FOE, Side.ENEMY, 100, new Cell(0, 1), LAST), foe("other", 100, 1, SECOND));
        ToldFight.Turn held = turn(fight, 1, FOE);
        assertThat(held.kind()).isEqualTo(kind == ToldFight.TurnKind.LOST ? kind : ToldFight.TurnKind.OTHER);
        assertThat(held.lostTo() == null).isEqualTo(kind != ToldFight.TurnKind.LOST);
    }

    private static final Spell HELD = new Spell("Held", "Held", 1, Spell.CastingTime.ACTION, 60, true,
            new SpellKind.Control(Ability.WIS, Condition.PARALYZED, 3, false, null, null, null));

    // ---- a changed form ------------------------------------------------------------------------

    @Test
    void aChangeOfFormIsADeedAndTheCreatureKeepsItsIdAndItsHitPoints() {
        CombatantSpec beast = spec("wolf", Side.PARTY, 11, new Cell(0, 0), LAST).attacks(List.of(hit(2))).build();
        Combatant druid = new Combatant(with(spec(HERO, Side.PARTY, 40, new Cell(0, 0), FIRST)
                .resources(List.of(new ResourceSpec(ResourceIds.WILD_SHAPE, 1, null, null))), FIRST, new WildShapeFeature(beast, 5))
                .build());
        TurnPolicy shift = inTurn(TurnApi::takeForm, NOTHING);
        ToldFight fight = tell(1, Map.of(HERO, shift, FOE, strike(HERO, 3)), druid, foe(FOE, 100, 0, LAST));
        assertThat(turn(fight, 1, HERO).deeds()).containsExactly(deed(HERO, "Wild Shape", false));
        assertThat(turn(fight, 1, FOE).deeds()).containsExactly(deed(FOE, "Blow", false, took(HERO, 0)));
        assertThat(fight.maxHp()).containsEntry(HERO, 40);
        assertThat(fight.rounds().getFirst().hpAtEnd()).containsEntry(HERO, 40);
    }

    @Test
    void aDashIsADeed() {
        ToldFight fight = tell(1, Map.of(HERO, TurnApi::dash), hero(HERO, 40, 0, FIRST), foe(FOE, 100, 0, LAST));
        assertThat(deeds(fight)).containsExactly(deed(HERO, "Dash", false));
    }

    // ---- what the fight tells of in other orders -----------------------------------------------

    /** A Reaction attack in one's own turn that goes on by Cleave is still one deed of a Reaction. */
    @Test
    void aReactionThatGoesOnInAFurtherSwingStaysOutOfTurn() {
        ToldFightWatch watch = inHerosTurn();
        watch.reacted(HERO);
        watch.deedBegins(HERO, "Axe", false);
        watch.deedBegins(HERO, "Axe", false);
        watch.deedEnds();
        watch.deedEnds();
        watch.used(HERO, "Axe", false);
        assertThat(onlyTurn(watch).deeds()).containsExactly(deed(HERO, "Axe", true));
    }

    /** A watch in the turn of {@link #HERO}, which acts, with {@link #FOE} across from it. */
    private static ToldFightWatch inHerosTurn() {
        ToldFightWatch watch = new ToldFightWatch(List.of(hero(HERO, 40, 0, FIRST), foe(FOE, 100, 0, LAST)));
        watch.accept(new CombatEvent.Initiative(List.of(
                new CombatEvent.Initiative.Entry(HERO, 20), new CombatEvent.Initiative.Entry(FOE, 10))));
        watch.accept(new CombatEvent.Round(1));
        watch.turnAhead(HERO);
        watch.turnCame(HERO, FightWatch.TurnFate.ACTS);
        return watch;
    }

    private static ToldFight.Turn onlyTurn(ToldFightWatch watch) {
        return watch.told(new FightPick(SEED, 0), 1, new ToldFight.Outcome(null, 3),
                        c -> new ToldFight.Creature(c.name(), c.id(), c.side()))
                .rounds().getFirst().turns().getFirst();
    }

    @Test
    void damageAndHealingAndHoldsThatNoUseAccountsForHaveNamesOfTheirOwn() {
        ToldFightWatch watch = inHerosTurn();
        watch.hurt(HERO, FOE, 3, false, false);
        watch.hurt(HERO, FOE, 2, false, false);
        watch.deedBegins(FOE, "Bite", false);
        watch.hurt(HERO, FOE, 1, false, false);
        watch.deedEnds();
        watch.healed(FOE, FOE, 4, false);
        watch.accept(CombatEvent.ConditionChange.gained(FOE, Condition.PRONE, HERO, "Shove"));
        watch.accept(CombatEvent.ConditionChange.gained(HERO, Condition.PRONE, HERO, "Unconscious"));
        // Bite did nothing and nothing told of its use, so it is no deed.
        assertThat(onlyTurn(watch).deeds()).containsExactly(
                came(HERO, StoryWatch.UNNAMED, false, took(FOE, 3), took(FOE, 2)),
                came(HERO, StoryWatch.UNNAMED, false, took(FOE, 1)),
                new ToldFight.Deed(FOE, "Other healing", false, true, List.of(), List.of(new ToldFight.Healed(FOE, 4, false)),
                        List.of()),
                new ToldFight.Deed(HERO, "Shove", false, false, List.of(), List.of(),
                        List.of(new ToldFight.Hold(FOE, Condition.PRONE))));
    }

    @Test
    void whatCostsNothingIsNoDeedAndASpellAsAReactionIsOneOutOfTurn() {
        ToldFightWatch watch = inHerosTurn();
        watch.accept(new CombatEvent.AbilityUse(HERO, "Passive", CombatEvent.AbilityUse.NO_COST, 1, 0, 0));
        watch.accept(new CombatEvent.SpellCast(HERO, "Rebuke", 1, 1, 0, 0, 0, CombatEvent.AbilityUse.REACTION));
        watch.accept(new CombatEvent.SpellCast(HERO, "Bolt", 1, 1, 0, 0, 0));
        watch.accept(new CombatEvent.Dash(HERO, "bonus"));
        assertThat(onlyTurn(watch).deeds()).containsExactly(
                deed(HERO, "Rebuke", true), deed(HERO, "Bolt", false), deed(HERO, "Dash", false));
    }

    @Test
    void aTurnThatNoHoldOfAnotherTakesSaysNothingOfWho() {
        ToldFightWatch watch = inHerosTurn();
        watch.turnEnded(HERO);
        watch.turnAhead(FOE);
        watch.turnCame(FOE, FightWatch.TurnFate.LOST);
        watch.turnEnded(FOE);
        ToldFight fight = watch.told(new FightPick(SEED, 0), 1, new ToldFight.Outcome(null, 3),
                c -> new ToldFight.Creature(c.name(), c.id(), c.side()));
        assertThat(turn(fight, 1, FOE)).isEqualTo(new ToldFight.Turn(FOE, ToldFight.TurnKind.LOST, null, List.of()));
    }

    @Test
    void aHoldThatIsOverIsForgottenAndTheNewestTakesTheTurn() {
        ToldHolds holds = new ToldHolds();
        holds.gained(CombatEvent.ConditionChange.gained(FOE, Condition.PRONE, HERO, "Shove"));
        holds.gained(CombatEvent.ConditionChange.gained(FOE, Condition.STUNNED, HERO, "Stun"));
        holds.gained(CombatEvent.ConditionChange.gained(FOE, Condition.PARALYZED, FRIEND, "Hold"));
        assertThat(holds.incapacitating(FOE, Conditions.INCAPACITATING)).isEqualTo(new ToldFight.LostTo(FRIEND, "Hold"));
        holds.lost(CombatEvent.ConditionChange.lost(FOE, Condition.PARALYZED, FRIEND, "concentration"));
        holds.lost(CombatEvent.ConditionChange.lost(FOE, Condition.STUNNED, HERO, "save"));
        assertThat(holds.incapacitating(FOE, Conditions.INCAPACITATING)).isNull();
    }

    // ---- what only some order of the telling shows ----------------------------------------------

    private static List<ToldFight.Turn> turnsOf(ToldFightWatch watch) {
        return watch.told(new FightPick(SEED, 0), 1, new ToldFight.Outcome(null, 3),
                        c -> new ToldFight.Creature(c.name(), c.id(), c.side()))
                .rounds().getFirst().turns();
    }

    /** One use as a fight reports it that tells of it while it is under way. */
    private static void toldUnderWay(ToldFightWatch watch, String by, String name) {
        watch.deedBegins(by, name, false);
        watch.used(by, name, false);
        watch.deedEnds();
    }

    /** One use as a fight reports it that tells of it once it is over. */
    private static void toldAfter(ToldFightWatch watch, String by, String name) {
        watch.deedBegins(by, name, false);
        watch.deedEnds();
        watch.used(by, name, false);
    }

    @Test
    void whatBeginsAfterTheTurnIsOverIsOutOfTurn() {
        ToldFightWatch watch = inHerosTurn();
        toldAfter(watch, HERO, "Cut");
        watch.turnEnded(HERO);
        toldAfter(watch, HERO, "Afterglow");
        assertThat(onlyTurn(watch).deeds()).containsExactly(deed(HERO, "Cut", false), deed(HERO, "Afterglow", true));
    }

    @Test
    void onlyWhatTheCreatureOfTheTurnAimsAtOthersInItsTurnMakesTheTurn() {
        ToldFightWatch watch = inHerosTurn();
        watch.aimedAtFoes(FOE);
        watch.aimed(FOE, HERO);
        watch.aimed(HERO, HERO);
        watch.turnEnded(HERO);
        watch.aimedAtFoes(HERO);
        assertThat(onlyTurn(watch).kind()).isEqualTo(ToldFight.TurnKind.OTHER);
    }

    @Test
    void whatComesBeforeTheFirstTurnIsListedInIt() {
        ToldFightWatch watch = new ToldFightWatch(List.of(hero(HERO, 40, 0, FIRST), foe(FOE, 100, 0, LAST)));
        watch.accept(new CombatEvent.Initiative(List.of(
                new CombatEvent.Initiative.Entry(HERO, 20), new CombatEvent.Initiative.Entry(FOE, 10))));
        watch.accept(new CombatEvent.Round(1));
        toldAfter(watch, FOE, "Howl");
        watch.turnAhead(HERO);
        watch.turnCame(HERO, FightWatch.TurnFate.ACTS);
        assertThat(onlyTurn(watch).deeds()).containsExactly(deed(FOE, "Howl", true));
    }

    @Test
    void aUseToldUnderWayInOneTurnDoesNotSwallowThatOfTheNext() {
        ToldFightWatch watch = inHerosTurn();
        toldUnderWay(watch, HERO, "Axe");
        watch.turnEnded(HERO);
        watch.turnAhead(FOE);
        watch.turnCame(FOE, FightWatch.TurnFate.ACTS);
        watch.used(HERO, "Axe", false);
        assertThat(turnsOf(watch).get(1).deeds()).containsExactly(deed(HERO, "Axe", true));
    }

    @Test
    void twoUsesOfOneNameAreTwoDeedsHoweverTheyAreTold() {
        ToldFightWatch watch = inHerosTurn();
        toldUnderWay(watch, HERO, "Axe");
        toldUnderWay(watch, HERO, "Axe");
        toldAfter(watch, HERO, "Shove");
        toldAfter(watch, HERO, "Shove");
        watch.healed(HERO, HERO, 5, false);
        watch.used(HERO, "Second Wind", false);
        toldAfter(watch, HERO, "Second Wind");
        assertThat(onlyTurn(watch).deeds()).extracting(ToldFight.Deed::name)
                .containsExactly("Axe", "Axe", "Shove", "Shove", "Second Wind", "Second Wind");
    }

    @Test
    void aConditionThatACreaturePutsOnItselfByADeedIsOnThatDeed() {
        ToldFightWatch watch = inHerosTurn();
        watch.deedBegins(HERO, "Vanish", false);
        watch.accept(CombatEvent.ConditionChange.gained(HERO, Condition.INVISIBLE, HERO, "Vanish"));
        watch.deedEnds();
        assertThat(onlyTurn(watch).deeds()).containsExactly(new ToldFight.Deed(HERO, "Vanish", false, false, List.of(), List.of(),
                List.of(new ToldFight.Hold(HERO, Condition.INVISIBLE))));
    }

    @Test
    void anAbilityThatCostsTheReactionIsOutOfTurnAlsoInOnesOwn() {
        ToldFightWatch watch = inHerosTurn();
        watch.accept(new CombatEvent.AbilityUse(HERO, "Brace", CombatEvent.AbilityUse.REACTION, 1, 0, 0));
        assertThat(onlyTurn(watch).deeds()).containsExactly(deed(HERO, "Brace", true));
    }

    /** What took the turn is asked of a lost one only, and of the creature whose turn it is. */
    @ParameterizedTest
    @CsvSource({HERO + ",DOWN", FOE + ",LOST"})
    void whoTakesATurnIsSaidOnlyOfALostTurnOfThatCreature(String victim, FightWatch.TurnFate fate) {
        ToldFightWatch watch = inHerosTurn();
        watch.turnAhead(HERO);
        watch.turnCame(HERO, fate);
        watch.accept(new CombatEvent.ControlDenied(victim, FOE));
        assertThat(turnsOf(watch).get(1).lostTo()).isNull();
    }

    @Test
    void aTurnThatIsNotLostSaysNothingOfTheHoldOnItsCreature() {
        ToldFightWatch watch = inHerosTurn();
        watch.turnAhead(HERO);
        watch.turnCame(HERO, FightWatch.TurnFate.DOWN);
        watch.accept(CombatEvent.ConditionChange.gained(HERO, Condition.UNCONSCIOUS, FOE, "Sleep"));
        watch.turnEnded(HERO);
        assertThat(turnsOf(watch).get(1).lostTo()).isNull();
    }

    @Test
    void whoTheEngineNamesStandsOverTheHoldTheLogToldOf() {
        ToldFightWatch watch = inHerosTurn();
        watch.accept(CombatEvent.ConditionChange.gained(HERO, Condition.PARALYZED, FRIEND, "Hold"));
        watch.turnAhead(HERO);
        watch.turnCame(HERO, FightWatch.TurnFate.LOST);
        watch.accept(new CombatEvent.ControlDenied(HERO, FOE));
        watch.turnEnded(HERO);
        assertThat(turnsOf(watch).get(1).lostTo()).isEqualTo(new ToldFight.LostTo(FOE, null));
    }

    @Test
    void aHoldThatTheLogSaysIsOverTakesNoTurn() {
        ToldFightWatch watch = inHerosTurn();
        watch.accept(CombatEvent.ConditionChange.gained(HERO, Condition.PARALYZED, FOE, "Hold"));
        watch.accept(CombatEvent.ConditionChange.lost(HERO, Condition.PARALYZED, FOE, "save"));
        watch.turnAhead(HERO);
        watch.turnCame(HERO, FightWatch.TurnFate.LOST);
        watch.turnEnded(HERO);
        assertThat(turnsOf(watch).get(1).lostTo()).isNull();
    }

    @Test
    void onlyTheHoldThatIsOverIsForgotten() {
        ToldHolds holds = new ToldHolds();
        holds.gained(CombatEvent.ConditionChange.gained(FOE, Condition.PARALYZED, HERO, "Hold"));
        holds.gained(CombatEvent.ConditionChange.gained(FOE, Condition.PRONE, HERO, "Shove"));
        holds.gained(CombatEvent.ConditionChange.gained(FOE, Condition.PARALYZED, FRIEND, "Web"));
        holds.lost(CombatEvent.ConditionChange.lost(FOE, Condition.PARALYZED, FRIEND, "save"));
        holds.lost(CombatEvent.ConditionChange.lost(FOE, Condition.PRONE, HERO, "stood"));
        assertThat(holds.incapacitating(FOE, Conditions.INCAPACITATING)).isEqualTo(new ToldFight.LostTo(HERO, "Hold"));
    }
}
