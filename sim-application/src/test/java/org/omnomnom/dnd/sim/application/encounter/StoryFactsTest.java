package org.omnomnom.dnd.sim.application.encounter;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.omnomnom.dnd.sim.application.encounter.StoryBookTest.FIRST;
import static org.omnomnom.dnd.sim.application.encounter.StoryBookTest.LAST;
import static org.omnomnom.dnd.sim.application.encounter.StoryBookTest.NOTHING;
import static org.omnomnom.dnd.sim.application.encounter.StoryBookTest.SECOND;
import static org.omnomnom.dnd.sim.application.encounter.StoryBookTest.THIRD;
import static org.omnomnom.dnd.sim.application.encounter.StoryBookTest.attack;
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
import static org.omnomnom.dnd.sim.application.encounter.StoryDeedsTest.mastered;
import static org.omnomnom.dnd.sim.application.encounter.StoryDeedsTest.spell;
import static org.omnomnom.dnd.sim.application.encounter.StoryDeedsTest.strong;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.stream.IntStream;
import org.assertj.core.groups.Tuple;
import org.junit.jupiter.api.Test;
import org.omnomnom.dnd.sim.domain.combat.AttackKind;
import org.omnomnom.dnd.sim.domain.combat.AttackProfile;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.CombatantSpec;
import org.omnomnom.dnd.sim.domain.combat.Encounter;
import org.omnomnom.dnd.sim.domain.combat.LegendaryOption;
import org.omnomnom.dnd.sim.domain.combat.Mastery;
import org.omnomnom.dnd.sim.domain.combat.SaveAction;
import org.omnomnom.dnd.sim.domain.combat.TurnApi;
import org.omnomnom.dnd.sim.domain.combat.TurnPolicy;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.event.EventSink;
import org.omnomnom.dnd.sim.domain.combat.event.FightWatch;
import org.omnomnom.dnd.sim.domain.combat.spell.Spell;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellKind;
import org.omnomnom.dnd.sim.domain.content.feature.StudiedAttacksFeature;
import org.omnomnom.dnd.sim.domain.content.spell.SpellCatalog;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.grid.Route;

/** The facts of a {@link Story}, each with the fight in which it is not so, from fights laid out by hand. */
class StoryFactsTest {

    private static final String HERO = "hero";
    private static final String FRIEND = "hero-2";
    private static final String FOE = "foe";

    private static final Spell HOLD = spell("Hold", 1,
            new SpellKind.Control(Ability.WIS, Condition.PARALYZED, 1, false, null, null, null));

    private static List<Tuple> facts(StoryBook book, String kind) {
        return book.story().facts().stream()
                .filter(f -> f.kind().equals(kind))
                .map(f -> tuple(f.a(), f.b()))
                .toList();
    }

    /** An attack that always hits, by its name. */
    private static AttackProfile blow(String name, int toHit) {
        return AttackProfile.builder(name, AttackKind.MELEE, toHit, Dice.of(0, 1, 5), DamageType.SLASHING).reachFt(60).build();
    }

    private static Consumer<TurnApi> with(AttackProfile profile, String at) {
        return api -> api.enemies().stream().filter(c -> c.id().equals(at)).findFirst().ifPresent(c -> api.attack(c, profile));
    }

    private static Consumer<TurnApi> cast(Spell spell, String at) {
        return api -> api.enemies().stream().filter(c -> c.id().equals(at)).findFirst()
                .ifPresent(c -> api.castSpell(spell, c));
    }

    private static Combatant sturdy(int rank) {
        return new Combatant(spec(FOE, Side.ENEMY, 100, new Cell(0, 1), rank).saveBonuses(Map.of(Ability.WIS, 50)).build());
    }

    private static Combatant mage(String id, int x, int rank, Spell... spells) {
        return new Combatant(spec(id, Side.PARTY, 40, new Cell(x, 0), rank).spellcasting(casting(spells)).build());
    }

    /** A hero whose name is the same as every other such hero's. */
    private static Combatant named(String id, int x, int rank) {
        return new Combatant(CombatantSpec.builder(id, "Ann", Side.PARTY, 5, AbilityScores.allTens(), 1, 40)
                .position(new Cell(x, 0))
                .features(List.of(() -> new StoryBookTest.Rank(rank)))
                .build());
    }

    // ---- before --------------------------------------------------------------------------------

    @Test
    void aHeroIsBeforeAKindByTheOrderOfTheTurnsAlsoWhenTheFightIsOverBeforeEitherCame() {
        StoryBook book = book(HERO, FRIEND, "wolf-1");
        play(book, 1, Map.of(HERO, strike("wolf-1", 100)),
                hero(HERO, 40, 0, FIRST), hero(FRIEND, 40, 1, SECOND), foe("wolf-1", 10, 0, THIRD));
        assertThat(book.story().rounds().sum()).isEqualTo(1);
        assertThat(book.story().facts()).filteredOn(f -> f.kind().equals("before")).containsExactly(
                new Story.Fact("before", HERO, "wolf", List.of(1, 0, 0, 0, 0, 0)),
                new Story.Fact("before", FRIEND, "wolf", List.of(1, 0, 0, 0, 0, 0)));
    }

    @Test
    void aHeroIsBeforeAKindOnlyWhenItIsBeforeTheFirstOfThemAll() {
        StoryBook book = book(HERO, FRIEND, "wolf-1", "wolf-2", "wolf-3", "wolf-4");
        play(book, 1, Map.of(), hero(HERO, 40, 0, SECOND), hero(FRIEND, 40, 1, FIRST), foe("wolf-1", 10, 0, THIRD),
                foe("wolf-2", 10, 1, 250), foe("wolf-3", 10, 2, 50), foe("wolf-4", 10, 3, LAST));
        assertThat(facts(book, "before")).containsExactly(tuple(FRIEND, "wolf"));
    }

    @Test
    void twoHeroesOfOneNameAreTwo() {
        StoryBook book = book(HERO, FRIEND, FOE);
        Combatant first = named(HERO, 0, FIRST);
        Combatant second = named(FRIEND, 1, LAST);
        play(book, 1, Map.of(HERO, strike(FOE, 3), FRIEND, strike(FOE, 3)), first, second, foe(FOE, 100, 0, SECOND));
        assertThat(facts(book, "before")).containsExactly(tuple(HERO, FOE));
        assertThat(facts(book, "open")).containsExactly(tuple(HERO, "Blow"), tuple(FRIEND, "Blow"));
    }

    // ---- open ----------------------------------------------------------------------------------

    @Test
    void theOpeningOfAKindIsThatOfTheFirstOfItToAct() {
        StoryBook book = book(HERO, "wolf-1", "wolf-2", "wolf-3", "wolf-4");
        TurnPolicy claw = with(blow("Claw", 20), HERO)::accept;
        play(book, 1, Map.of("wolf-1", claw, "wolf-2", with(blow("Bite", 20), HERO)::accept, "wolf-3", claw, "wolf-4", claw),
                hero(HERO, 40, 0, LAST), foe("wolf-1", 10, 0, SECOND), foe("wolf-2", 10, 1, FIRST),
                foe("wolf-3", 10, 2, THIRD), foe("wolf-4", 10, 3, THIRD));
        assertThat(facts(book, "open")).containsExactly(tuple("wolf", "Bite"));
    }

    @Test
    void aKindWhoseFirstToActOnlyStandsHasNoOpening() {
        StoryBook book = book(HERO, "wolf-1", "wolf-2");
        play(book, 1, Map.of("wolf-1", with(blow("Claw", 20), HERO)::accept),
                hero(HERO, 40, 0, LAST), foe("wolf-1", 10, 0, SECOND), foe("wolf-2", 10, 1, FIRST));
        assertThat(facts(book, "open")).isEmpty();
    }

    @Test
    void aFirstTurnWithNothingAtTheOtherSideLeavesNoOpeningEvenWhenTheNextHasOne() {
        StoryBook book = book(HERO, FOE);
        play(book, 2, Map.of(HERO, inTurn(TurnApi::dash, attack(FOE, 5))), hero(HERO, 40, 0, FIRST), foe(FOE, 100, 0, LAST));
        assertThat(facts(book, "open")).isEmpty();
    }

    @Test
    void helpIsNoOpeningAndTheBlowAfterItInTheSameTurnIs() {
        Spell mend = new Spell("Mend", "Mend", 1, Spell.CastingTime.BONUS, 60, false,
                new SpellKind.Heal((slot, level) -> Dice.of(0, 1, 5), false, null, Set.of(), false));
        StoryBook book = book(HERO, FOE);
        Combatant healer = mage(HERO, 0, FIRST, mend);
        play(book, 1, Map.of(HERO, api -> {
            api.castSpell(mend, healer);
            strike(FOE, 5).act(api);
        }), healer, foe(FOE, 100, 0, LAST));
        assertThat(book.story().deeds()).extracting(Story.Deed::name).containsExactly("Blow", "Mend");
        assertThat(facts(book, "open")).containsExactly(tuple(HERO, "Blow"));
    }

    @Test
    void aMarkIsNoOpeningAndTheBlowAfterItIs() {
        Spell mark = new Spell("Quarry", "Quarry", 1, Spell.CastingTime.BONUS, 60, true,
                new SpellKind.Mark(Dice.of(1, 6), DamageType.FORCE, false));
        StoryBook book = book(HERO, FOE);
        play(book, 1, Map.of(HERO, api -> {
            cast(mark, FOE).accept(api);
            strike(FOE, 5).act(api);
        }), mage(HERO, 0, FIRST, mark), foe(FOE, 100, 0, LAST));
        assertThat(book.story().deeds()).extracting(Story.Deed::name).containsExactly("Blow", "Quarry");
        assertThat(facts(book, "open")).containsExactly(tuple(HERO, "Blow"));
    }

    @Test
    void ofTwoDeedsInTheFirstTurnTheFirstIsTheOpening() {
        StoryBook book = book(HERO, FOE);
        play(book, 1, Map.of(HERO, api -> {
            with(blow("Axe", 20), FOE).accept(api);
            api.useSaveAction(burst("Blast", SaveAction.Cost.BONUS_ACTION, 3), new Cell(0, 0));
        }), failing(HERO, Side.PARTY, 40, new Cell(0, 0), FIRST), foe(FOE, 100, 0, LAST));
        assertThat(facts(book, "open")).containsExactly(tuple(HERO, "Axe"));
    }

    @Test
    void whatIsDoneOutsideOnesOwnTurnIsNoOpening() {
        AttackProfile bite = AttackProfile.builder("Bite", AttackKind.MELEE, 20, Dice.of(0, 1, 4), DamageType.PIERCING)
                .reachFt(5)
                .build();
        StoryBook book = book(HERO, FOE, "boss");
        Combatant biter = new Combatant(spec(FOE, Side.ENEMY, 100, new Cell(0, 1), LAST).attacks(List.of(bite)).build());
        Combatant boss = new Combatant(spec("boss", Side.ENEMY, 100, new Cell(6, 1), THIRD)
                .legendaryActions(1)
                .legendaryOptions(List.of(new LegendaryOption("Pounce", List.of(blow("Tail", 20)), 0, false)))
                .build());
        play(book, 1, Map.of(HERO, api -> api.move(new Route(List.of(new Cell(0, 0), new Cell(1, 0), new Cell(2, 0))))),
                hero(HERO, 40, 0, FIRST), biter, boss);
        assertThat(book.story().deeds()).extracting(Story.Deed::name).containsExactlyInAnyOrder("Bite", "Tail");
        assertThat(facts(book, "open")).isEmpty();
    }

    /**
     * No rule of the engine aims a deed at the other side in another's turn; should one come to, it is not taken for the
     * opening of whoever's turn it is.
     */
    @Test
    void whatAnotherAimsInTheOpenersTurnIsNoOpening() {
        StoryMemory memory = new StoryMemory(List.of(hero(HERO, 40, 0, FIRST), foe(FOE, 100, 0, LAST)), id -> id);
        memory.turnCame(HERO, FightWatch.TurnFate.ACTS);
        for (String by : List.of(FOE, HERO)) {
            memory.aimedAtFoes(by);
            memory.deedBegins(by, "Blow", false);
            memory.deedEnds();
            memory.used(by, "Blow", false);
        }
        assertThat(memory.facts()).containsExactly(new StoryFacts.Key(StoryFacts.Kind.OPEN, HERO, "Blow"));
    }

    @Test
    void whatIsAimedAfterTheTurnIsOverIsNoOpening() {
        StoryBook book = book(HERO, FOE);
        StoryWatch watch = book.open(List.of(hero(HERO, 40, 0, FIRST), foe(FOE, 100, 0, LAST)), EventSink.NOOP);
        watch.accept(new CombatEvent.Round(1));
        watch.turnCame(HERO, FightWatch.TurnFate.ACTS);
        watch.turnEnded(HERO);
        watch.aimedAtFoes(HERO);
        watch.deedBegins(HERO, "Blow", false);
        watch.deedEnds();
        watch.used(HERO, "Blow", false);
        book.close(watch, List.of(), new Encounter.RunResult(1, null));
        assertThat(book.story().deeds()).extracting(Story.Deed::name).containsExactly("Blow");
        assertThat(facts(book, "open")).isEmpty();
    }

    @Test
    void aHeroWhoLosesTheirFirstTurnOpensInTheFirstTheyCanAct() {
        StoryBook book = book(HERO, FOE);
        Combatant warlock = new Combatant(spec(FOE, Side.ENEMY, 100, new Cell(0, 1), FIRST)
                .spellcasting(casting(HOLD))
                .build());
        Combatant held = failing(HERO, Side.PARTY, 40, new Cell(0, 0), LAST);
        play(book, 3, Map.of(FOE, inTurn(cast(HOLD, HERO)), HERO, strike(FOE, 5)), held, warlock);
        assertThat(book.story().nodes().get(HERO).lost()).isPositive();
        assertThat(facts(book, "open")).contains(tuple(HERO, "Blow"));
    }

    // ---- landed and caught2 --------------------------------------------------------------------

    @Test
    void aHitIsLandedAndNotCaughtTwo() {
        StoryBook book = book(HERO, FOE);
        play(book, 1, Map.of(HERO, strike(FOE, 5)), hero(HERO, 40, 0, FIRST), foe(FOE, 100, 0, LAST));
        assertThat(facts(book, "open")).containsExactly(tuple(HERO, "Blow"));
        assertThat(facts(book, "landed")).containsExactly(tuple(HERO, "Blow"));
        assertThat(facts(book, "caught2")).isEmpty();
    }

    @Test
    void aMissIsAnOpeningThatDidNotLandAlsoWhenTheSecondSwingDoes() {
        StoryBook book = book(HERO, "wolf-1", "wolf-2");
        Combatant fighter = new Combatant(spec(HERO, Side.PARTY, 40, new Cell(0, 0), FIRST).extraAttacks(1).build());
        AttackProfile axe = AttackProfile.builder("Axe", AttackKind.MELEE, 0, Dice.of(0, 1, 5), DamageType.SLASHING)
                .reachFt(60)
                .build();
        Combatant armoured = new Combatant(spec("wolf-1", Side.ENEMY, 100, new Cell(0, 1), LAST).ac(60).build());
        Combatant bare = foe("wolf-2", 100, 1, LAST);
        play(book, 1, Map.of(HERO, api -> {
            api.attack(armoured, axe);
            api.attack(bare, axe);
        }), fighter, armoured, bare);
        assertThat(book.story().deeds()).containsExactly(new Story.Deed(HERO, "Axe", 2, 5, false));
        assertThat(facts(book, "open")).containsExactly(tuple(HERO, "Axe"));
        assertThat(facts(book, "landed")).isEmpty();
    }

    @Test
    void aHoldThatTakesIsLandedWithoutAnyDamage() {
        StoryBook book = book(HERO, FOE);
        play(book, 1, Map.of(HERO, cast(HOLD, FOE)::accept), mage(HERO, 0, FIRST, HOLD),
                failing(FOE, Side.ENEMY, 100, new Cell(0, 1), LAST));
        assertThat(facts(book, "open")).containsExactly(tuple(HERO, "Hold"));
        assertThat(facts(book, "landed")).containsExactly(tuple(HERO, "Hold"));
    }

    @Test
    void aHoldThatFailsIsOpenAndNotLanded() {
        StoryBook book = book(HERO, FOE);
        play(book, 1, Map.of(HERO, cast(HOLD, FOE)::accept), mage(HERO, 0, FIRST, HOLD), sturdy(LAST));
        assertThat(facts(book, "open")).containsExactly(tuple(HERO, "Hold"));
        assertThat(facts(book, "landed")).isEmpty();
    }

    /** One blow of 5 at a foe that has so many Temporary Hit Points. */
    private static StoryBook struckThrough(int tempHp) {
        StoryBook book = book(HERO, FOE);
        Combatant warded = foe(FOE, 100, 0, LAST);
        warded.grantTempHp(tempHp);
        play(book, 1, Map.of(HERO, strike(FOE, 5)), hero(HERO, 40, 0, FIRST), warded);
        assertThat(warded.tempHp()).isLessThan(tempHp);
        return book;
    }

    @Test
    void aHitThatTakesNoHitPointsIsOpenAndNotLanded() {
        StoryBook whole = struckThrough(5);
        assertThat(facts(whole, "open")).containsExactly(tuple(HERO, "Blow"));
        assertThat(facts(whole, "landed")).isEmpty();
        assertThat(facts(struckThrough(4), "landed")).containsExactly(tuple(HERO, "Blow"));
    }

    @Test
    void aMissThatLeavesItsAttackerAnEdgeIsNotLanded() {
        StoryBook book = book(HERO, FOE);
        Combatant fighter = new Combatant(spec(HERO, Side.PARTY, 40, new Cell(0, 0), FIRST)
                .features(List.of(() -> new StoryBookTest.Rank(FIRST), StudiedAttacksFeature::new))
                .build());
        Combatant armoured = new Combatant(spec(FOE, Side.ENEMY, 100, new Cell(0, 1), LAST).ac(60).build());
        play(book, 1, Map.of(HERO, with(blow("Axe", 0), FOE)::accept), fighter, armoured);
        assertThat(facts(book, "open")).containsExactly(tuple(HERO, "Axe"));
        assertThat(facts(book, "landed")).isEmpty();
    }

    /** One swing with a weapon of this mastery at a foe whose Temporary Hit Points take all of it. */
    private static StoryBook soaked(Mastery mastery) {
        StoryBook book = book(HERO, FOE);
        Combatant warded = foe(FOE, 100, 0, LAST);
        warded.grantTempHp(20);
        play(book, 1, Map.of(HERO, with(mastered("Blade", 20, mastery), FOE)::accept), strong(), warded);
        assertThat(warded.tempHp()).isLessThan(20);
        return book;
    }

    @Test
    void aVexingHitThatTakesNothingIsNotLanded() {
        assertThat(facts(soaked(Mastery.VEX), "landed")).isEmpty();
    }

    @Test
    void aSappingHitThatTakesNothingHasStillPutAHindranceOnItsTarget() {
        assertThat(facts(soaked(Mastery.SAP), "landed")).containsExactly(tuple(HERO, "Blade"));
    }

    @Test
    void aMissThatGrazesTakesHitPointsAndSoItHasLanded() {
        StoryBook book = book(HERO, FOE);
        Combatant armoured = new Combatant(spec(FOE, Side.ENEMY, 100, new Cell(0, 1), LAST).ac(60).build());
        play(book, 1, Map.of(HERO, with(mastered("Blade", 0, Mastery.GRAZE), FOE)::accept), strong(), armoured);
        assertThat(book.story().nodes().get(FOE).hpLost()).isEqualTo(4);
        assertThat(facts(book, "landed")).containsExactly(tuple(HERO, "Blade"));
    }

    /** The first hero's turn has come and something of theirs is aimed at the other side. */
    private static StoryMemory aiming() {
        StoryMemory memory = new StoryMemory(List.of(hero(HERO, 40, 0, FIRST), hero(FRIEND, 40, 1, SECOND),
                foe("wolf-1", 100, 0, LAST), foe("wolf-2", 100, 1, LAST)), id -> id);
        memory.turnCame(HERO, FightWatch.TurnFate.ACTS);
        memory.aimedAtFoes(HERO);
        return memory;
    }

    @Test
    void piecesOfOneUseThatFollowEachOtherReachTogether() {
        StoryMemory memory = aiming();
        for (String struck : List.of("wolf-1", "wolf-2")) {
            memory.deedBegins(HERO, "Bolt", true);
            memory.hurt(HERO, struck, 5, false, false);
            memory.deedEnds();
        }
        memory.used(HERO, "Bolt", true);
        assertThat(memory.facts()).extracting(StoryFacts.Key::kind)
                .containsExactly(StoryFacts.Kind.OPEN, StoryFacts.Kind.LANDED, StoryFacts.Kind.CAUGHT2);
    }

    @Test
    void whatAUseDoesToOnesOwnSideReachesNobody() {
        StoryMemory memory = aiming();
        memory.deedBegins(HERO, "Blast", true);
        memory.hurt(HERO, FRIEND, 5, false, false);
        memory.tookHold(HERO, FRIEND);
        memory.deedEnds();
        memory.used(HERO, "Blast", true);
        assertThat(memory.facts()).extracting(StoryFacts.Key::kind).containsExactly(StoryFacts.Kind.OPEN);
    }

    @Test
    void anAimIsThatOfTheUseThatBeginsAfterItAndOfNoOther() {
        Combatant ranger = mage(HERO, 0, FIRST, SpellCatalog.HUNTERS_MARK);
        StoryMemory memory = new StoryMemory(List.of(ranger, foe("wolf-1", 100, 0, LAST)), id -> id);
        memory.turnCame(HERO, FightWatch.TurnFate.ACTS);
        memory.aimedAtFoes(HERO);
        // The mark is aimed and opens nothing; what heals a friend after it was not aimed at the other side.
        for (String spell : List.of(SpellCatalog.HUNTERS_MARK.name(), "Cure Wounds")) {
            memory.deedBegins(HERO, spell, true);
            memory.deedEnds();
            memory.used(HERO, spell, true);
        }
        assertThat(memory.facts()).isEmpty();
    }

    @Test
    void anAimThatCameToNothingIsGoneWhenATurnComes() {
        StoryMemory memory = new StoryMemory(List.of(hero(HERO, 40, 0, FIRST), foe("wolf-1", 100, 0, LAST)), id -> id);
        memory.aimedAtFoes(HERO);
        memory.turnCame(HERO, FightWatch.TurnFate.ACTS);
        memory.deedBegins(HERO, "Cure Wounds", true);
        memory.deedEnds();
        memory.used(HERO, "Cure Wounds", true);
        assertThat(memory.facts()).isEmpty();
    }

    private static StoryBook blasting(int foes) {
        SaveAction blast = burst("Blast", SaveAction.Cost.ACTION, 6);
        StoryBook book = book(HERO, "wolf-1", "wolf-2");
        Combatant caster = new Combatant(spec(HERO, Side.PARTY, 40, new Cell(0, 0), FIRST).saveActions(List.of(blast)).build());
        Combatant near = failing("wolf-1", Side.ENEMY, 100, new Cell(0, 1), LAST);
        Combatant far = failing("wolf-2", Side.ENEMY, 100, new Cell(foes > 1 ? 1 : 9, 1), LAST);
        play(book, 1, Map.of(HERO, api -> api.useSaveAction(blast, new Cell(0, 0))), caster, near, far);
        return book;
    }

    @Test
    void aBurstThatCatchesTwoIsCaughtTwo() {
        StoryBook book = blasting(2);
        assertThat(facts(book, "landed")).containsExactly(tuple(HERO, "Blast"));
        assertThat(facts(book, "caught2")).containsExactly(tuple(HERO, "Blast"));
    }

    @Test
    void aBurstThatCatchesOneIsNot() {
        StoryBook book = blasting(1);
        assertThat(facts(book, "landed")).containsExactly(tuple(HERO, "Blast"));
        assertThat(facts(book, "caught2")).isEmpty();
    }

    @Test
    void whatACleaveTakesAlongIsPartOfTheSameOpening() {
        AttackProfile axe = mastered("Axe", 20, Mastery.CLEAVE);
        StoryBook book = book(HERO, "wolf-1", "wolf-2");
        Combatant first = new Combatant(spec("wolf-1", Side.ENEMY, 100, new Cell(1, 0), LAST).build());
        Combatant second = new Combatant(spec("wolf-2", Side.ENEMY, 100, new Cell(1, 1), LAST).build());
        play(book, 1, Map.of(HERO, api -> api.attack(first, axe, List.of(second))), strong(), first, second);
        assertThat(facts(book, "caught2")).containsExactly(tuple(HERO, "Axe"));
    }

    @Test
    void factsAreCountedByTheStepOfTheirFightEachOnceForAFight() {
        StoryBook book = book(HERO, FOE);
        play(book, 1, Map.of(HERO, strike(FOE, 100)), hero(HERO, 40, 0, FIRST), foe(FOE, 10, 0, LAST));
        play(book, 1, Map.of(HERO, strike(FOE, 100)), hero(HERO, 40, 0, FIRST), foe(FOE, 10, 0, LAST));
        play(book, 1, Map.of(HERO, strike(FOE, 5)), hero(HERO, 40, 0, FIRST), foe(FOE, 100, 0, LAST));
        assertThat(book.story().facts()).extracting(Story.Fact::kind, Story.Fact::n).containsExactly(
                tuple("open", List.of(2, 0, 0, 1, 0, 0)), tuple("landed", List.of(2, 0, 0, 1, 0, 0)),
                tuple("before", List.of(2, 0, 0, 1, 0, 0)));
    }

    @Test
    void anActorThatDoesNothingHasNoOpening() {
        StoryBook book = book(HERO, FOE);
        play(book, 1, Map.of(HERO, NOTHING::accept), hero(HERO, 40, 0, FIRST), foe(FOE, 100, 0, LAST));
        assertThat(facts(book, "open")).isEmpty();
    }

    @Test
    void onlyTheMostFrequentFactsAreToldAFactBeforeWhatBuildsOnIt() {
        StoryFacts facts = new StoryFacts(2);
        List<StoryFacts.Key> many = IntStream.range(0, StoryFacts.MOST)
                .mapToObj(i -> new StoryFacts.Key(StoryFacts.Kind.BEFORE, "a" + i, "b"))
                .toList();
        facts.add(0, Set.copyOf(many));
        facts.add(1, Set.of(new StoryFacts.Key(StoryFacts.Kind.LANDED, "z", "deed"),
                new StoryFacts.Key(StoryFacts.Kind.OPEN, "z", "deed")));
        facts.add(1, Set.of(new StoryFacts.Key(StoryFacts.Kind.LANDED, "z", "deed"),
                new StoryFacts.Key(StoryFacts.Kind.OPEN, "z", "deed")));
        assertThat(facts.told()).hasSize(StoryFacts.MOST);
        assertThat(facts.told().subList(0, 3)).extracting(Story.Fact::kind, Story.Fact::a).containsExactly(
                tuple("open", "z"), tuple("landed", "z"), tuple("before", "a0"));
    }
}
