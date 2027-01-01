package org.omnomnom.dnd.sim.application.encounter;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.BinaryOperator;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.omnomnom.dnd.sim.domain.combat.AttackKind;
import org.omnomnom.dnd.sim.domain.combat.AttackProfile;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.CombatantSpec;
import org.omnomnom.dnd.sim.domain.combat.Encounter;
import org.omnomnom.dnd.sim.domain.combat.Feature;
import org.omnomnom.dnd.sim.domain.combat.ResourceIds;
import org.omnomnom.dnd.sim.domain.combat.ResourceSpec;
import org.omnomnom.dnd.sim.domain.combat.TurnApi;
import org.omnomnom.dnd.sim.domain.combat.TurnPolicy;
import org.omnomnom.dnd.sim.domain.combat.event.EventSink;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.grid.Grid;
import org.omnomnom.dnd.sim.domain.grid.Route;
import org.omnomnom.dnd.sim.domain.rng.LabeledRandom;

/**
 * Each number of a {@link Story}, from a fight laid out by hand: the order is set by each creature's Initiative bonus,
 * every attack is at +20 against Armor Class 1 and deals a fixed number, and each creature does what its test says.
 */
class StoryBookTest {

    private static final Grid OPEN = Grid.open(12, 6);
    /** With this seed none of the attack rolls of these fights is a natural 1. */
    private static final long SEED = 7;

    /** Puts a creature first, second, ... whatever it rolls. */
    record Rank(int bonus) implements Feature {
        @Override
        public String id() {
            return "rank";
        }

        @Override
        public int initiativeBonus(Combatant self) {
            return bonus;
        }
    }

    static final int FIRST = 300;
    static final int SECOND = 200;
    static final int THIRD = 100;
    static final int LAST = 0;

    static AttackProfile hit(int damage) {
        return AttackProfile.builder("Blow", AttackKind.MELEE, 20, Dice.of(0, 1, damage), DamageType.SLASHING).reachFt(60).build();
    }

    static CombatantSpec.Builder spec(String id, Side side, int hp, Cell at, int rank) {
        return CombatantSpec.builder(id, id, side, 5, AbilityScores.allTens(), 1, hp)
                .position(at)
                .features(List.of(() -> new Rank(rank)));
    }

    static Combatant hero(String id, int hp, int x, int rank) {
        return new Combatant(spec(id, Side.PARTY, hp, new Cell(x, 0), rank).build());
    }

    static Combatant foe(String id, int hp, int x, int rank) {
        return new Combatant(spec(id, Side.ENEMY, hp, new Cell(x, 1), rank).build());
    }

    /** Attacks the creature with this id for {@code damage}, if it is up. */
    static TurnPolicy strike(String target, int damage) {
        return api -> api.enemies().stream()
                .filter(c -> c.id().equals(target))
                .findFirst()
                .ifPresent(c -> api.attack(c, hit(damage)));
    }

    /** What each creature does, turn by turn: its nth turn does the nth deed, and after the last nothing. */
    @SafeVarargs
    static TurnPolicy inTurn(Consumer<TurnApi>... deeds) {
        int[] turn = {0};
        return api -> {
            if (turn[0] < deeds.length) {
                deeds[turn[0]].accept(api);
            }
            turn[0]++;
        };
    }

    static Consumer<TurnApi> attack(String target, int damage) {
        return api -> strike(target, damage).act(api);
    }

    static final Consumer<TurnApi> NOTHING = api -> {};

    /** One fight of at most {@code rounds} rounds; a creature whose id has no policy does nothing. */
    static void play(StoryBook book, int rounds, Map<String, TurnPolicy> policies, Combatant... fighters) {
        List<Combatant> all = List.of(fighters);
        StoryWatch watch = book.open(all, EventSink.NOOP);
        Encounter.RunResult result = Encounter.builder(OPEN, all, new LabeledRandom(SEED))
                .policyFor(c -> policies.getOrDefault(c.id(), TurnPolicy.IDLE))
                .sink(watch)
                .build()
                .run(rounds);
        book.close(watch, all, result);
    }

    /** A node per id, but {@code wolf-1} and {@code wolf-2} are both a "wolf". */
    static StoryBook book(String... ids) {
        Map<String, String> nodes = new LinkedHashMap<>();
        for (String id : ids) {
            nodes.put(id, id.startsWith("wolf") ? "wolf" : id);
        }
        return new StoryBook(nodes, SEED);
    }

    @Test
    void aHitCountsWhatWasLostAndTheTurnAsAttacked() {
        StoryBook book = book("hero", "foe");
        play(book, 1, Map.of("hero", strike("foe", 7)), hero("hero", 40, 0, FIRST), foe("foe", 100, 0, LAST));
        Story story = book.story();
        assertThat(story.nodes()).containsOnlyKeys("hero", "foe");
        assertThat(story.nodes().get("foe")).extracting(Story.Node::hpLost, Story.Node::fallen, Story.Node::other)
                .containsExactly(7, 0, 1);
        assertThat(story.nodes().get("hero"))
                .extracting(Story.Node::came, Story.Node::acted, Story.Node::attacked, Story.Node::broughtDown, Story.Node::hpLost)
                .containsExactly(1, 1, 1, 0, 0);
        assertThat(story.ladder()).containsExactly(0, 0, 0, 1, 0, 0);
        assertThat(story.rounds()).isEqualTo(new Story.Rounds(1, 1, 1));
        assertThat(story.endedIn()).isEqualTo(new Story.EndedIn(Map.of(), Map.of(), Map.of(1, 1)));
    }

    @Test
    void aKillIsOneCreditForWhoeverDidTheDamageAndTheFightIsWonUnhurt() {
        StoryBook book = book("hero", "foe");
        play(book, 3, Map.of("hero", strike("foe", 9)), hero("hero", 40, 0, FIRST), foe("foe", 5, 0, LAST));
        Story story = book.story();
        assertThat(story.nodes().get("hero")).extracting(Story.Node::broughtDown, Story.Node::fallen).containsExactly(1, 0);
        assertThat(story.nodes().get("foe"))
                .extracting(Story.Node::fallen, Story.Node::hpLost, Story.Node::came, Story.Node::downBeforeFirstTurnFights)
                .containsExactly(1, 5, 0, 1);
        assertThat(story.ladder()).containsExactly(1, 0, 0, 0, 0, 0);
        assertThat(story.endedIn().won()).containsExactly(Map.entry(1, 1));
        assertThat(story.nodes().get("hero").firstTurn()).containsExactly(1, 0, 0, 0, 0, 0);
        assertThat(story.nodes().get("foe").firstTurn()).containsExactly(0, 0, 0, 0, 0, 0);
    }

    @Test
    void aHeroBroughtDownBeforeItsTurnIsCountedSoAndItsTurnAsDown() {
        StoryBook book = book("hero", "hero-2", "foe");
        play(book, 1, Map.of("foe", strike("hero", 9)),
                hero("hero", 5, 0, SECOND), hero("hero-2", 40, 1, LAST), foe("foe", 100, 0, FIRST));
        assertThat(book.story().nodes().get("hero"))
                .extracting(Story.Node::wentDownFights, Story.Node::firstDownRoundSum, Story.Node::downBeforeFirstTurnFights,
                        Story.Node::fallen, Story.Node::came, Story.Node::down, Story.Node::acted)
                .containsExactly(1, 1, 1, 1, 1, 1, 0);
        assertThat(book.story().nodes().get("foe").broughtDown()).isEqualTo(1);
    }

    @Test
    void aHeroBroughtDownAfterItHasActedIsDownInThatRoundAndNotBeforeItsFirstTurn() {
        StoryBook book = book("hero", "hero-2", "foe");
        play(book, 2, Map.of("foe", inTurn(NOTHING, attack("hero", 9))),
                hero("hero", 5, 0, FIRST), hero("hero-2", 40, 1, LAST), foe("foe", 100, 0, SECOND));
        assertThat(book.story().nodes().get("hero"))
                .extracting(Story.Node::wentDownFights, Story.Node::firstDownRoundSum, Story.Node::downBeforeFirstTurnFights)
                .containsExactly(1, 2, 0);
    }

    @Test
    void theMonstersOfAKindAreOneNodeThatGoesDownOnceAFight() {
        StoryBook book = book("hero", "hero-2", "wolf-1", "wolf-2");
        play(book, 2, Map.of("hero", strike("wolf-1", 9), "hero-2", strike("wolf-2", 9)),
                hero("hero", 40, 0, FIRST), hero("hero-2", 40, 1, SECOND), foe("wolf-1", 5, 0, THIRD), foe("wolf-2", 5, 1, LAST));
        assertThat(book.story().nodes()).containsOnlyKeys("hero", "hero-2", "wolf");
        assertThat(book.story().nodes().get("wolf"))
                .extracting(Story.Node::fallen, Story.Node::wentDownFights, Story.Node::firstDownRoundSum,
                        Story.Node::downBeforeFirstTurnFights, Story.Node::hpLost)
                .containsExactly(2, 1, 1, 1, 10);
    }

    @Test
    void anOpportunityAttackDoesDamageAndIsNoTurnOfAttack() {
        StoryBook book = book("hero", "foe");
        TurnPolicy away = api -> api.move(new Route(List.of(new Cell(0, 0), new Cell(1, 0), new Cell(2, 0), new Cell(3, 0))));
        Combatant biter = new Combatant(spec("foe", Side.ENEMY, 100, new Cell(0, 1), LAST)
                .attacks(List.of(AttackProfile.builder("Claw", AttackKind.MELEE, 20, Dice.of(0, 1, 6), DamageType.SLASHING)
                        .reachFt(5).build()))
                .build());
        play(book, 1, Map.of("hero", away), hero("hero", 40, 0, FIRST), biter);
        assertThat(book.story().nodes().get("hero"))
                .extracting(Story.Node::hpLost, Story.Node::attacked, Story.Node::other)
                .containsExactly(6, 0, 1);
        assertThat(book.story().nodes().get("foe"))
                .extracting(Story.Node::acted, Story.Node::attacked, Story.Node::other)
                .containsExactly(1, 0, 1);
    }

    /** Lay on Hands on a companion, with and without an attack in the same turn, and on oneself. */
    @ParameterizedTest
    @CsvSource({"friend, false, 0, 1, 1, 0", "friend, true, 1, 0, 1, 0", "paladin, false, 0, 0, 0, 1", "paladin, true, 1, 0, 0, 0"})
    void aTurnThatOnlyHelpsACompanionSupportsAndOneThatAlsoAttacksAttacks(
            String healed, boolean attacks, int attacked, int helpedOnly, int helped, int other) {
        StoryBook book = book("paladin", "friend", "foe");
        Combatant paladin = new Combatant(spec("paladin", Side.PARTY, 40, new Cell(1, 0), FIRST)
                .resources(List.of(ResourceSpec.longRest(ResourceIds.LAY_ON_HANDS, 10))).build());
        TurnPolicy lay = api -> {
            api.layOnHands(api.allAllies().stream().filter(c -> c.id().equals(healed)).findFirst().orElse(api.self()));
            if (attacks) {
                strike("foe", 3).act(api);
            }
        };
        Combatant friend = hero("friend", 40, 0, LAST);
        play(book, 1, Map.of("paladin", lay), paladin, friend, foe("foe", 100, 1, SECOND));
        assertThat(book.story().nodes().get("paladin"))
                .extracting(Story.Node::attacked, Story.Node::helpedOnly, Story.Node::helped, Story.Node::other)
                .containsExactly(attacked, helpedOnly, helped, other);
    }

    @Test
    void aTurnThatAConditionDeniesIsLostAndTheTurnOfTheDeadIsDead() {
        StoryBook book = book("hero", "held", "gone", "foe");
        Combatant held = hero("held", 40, 1, SECOND);
        held.addCondition(Condition.PARALYZED);
        Combatant gone = hero("gone", 5, 2, LAST);
        play(book, 2, Map.of("foe", inTurn(attack("gone", 20))),
                hero("hero", 40, 0, THIRD), held, gone, foe("foe", 100, 0, FIRST));
        assertThat(book.story().nodes().get("held")).extracting(Story.Node::came, Story.Node::lost, Story.Node::acted)
                .containsExactly(2, 2, 0);
        assertThat(book.story().nodes().get("gone")).extracting(Story.Node::came, Story.Node::dead, Story.Node::down)
                .containsExactly(2, 2, 0);
    }

    /** It is struck in round 1 and strikes back; in round 2 nobody has hurt it since, and in round 3 it hits somebody else. */
    @Test
    void aTurnStrikesBackOnlyAtWhoHasHurtItSinceItsPreviousTurn() {
        StoryBook book = book("hero", "foe", "other");
        play(book, 3,
                Map.of("foe", inTurn(attack("hero", 2), NOTHING, attack("hero", 2)),
                        "hero", inTurn(attack("foe", 1), attack("foe", 1), attack("other", 1))),
                hero("hero", 40, 0, SECOND), foe("foe", 100, 0, FIRST), foe("other", 100, 1, LAST));
        assertThat(book.story().nodes().get("hero")).extracting(Story.Node::attacked, Story.Node::struckBack)
                .containsExactly(3, 1);
    }

    @Test
    void aBlowThatTheTemporaryHitPointsTakeWholeLeavesNoGrudge() {
        StoryBook book = book("hero", "foe");
        Combatant hero = hero("hero", 40, 0, SECOND);
        hero.grantTempHp(5);
        play(book, 1, Map.of("foe", inTurn(attack("hero", 2)), "hero", strike("foe", 1)), hero, foe("foe", 100, 0, FIRST));
        assertThat(book.story().nodes().get("hero"))
                .extracting(Story.Node::hpLost, Story.Node::attacked, Story.Node::struckBack)
                .containsExactly(0, 1, 0);
    }

    /** The foe has hurt the friend, whose turn it is, and it is the hero that hits the foe in it. */
    @Test
    void aCompanionsReactionInSomebodyElsesTurnIsNoStrikeBack() {
        StoryBook book = book("hero", "friend", "foe", "other");
        List<Combatant> all = List.of(hero("hero", 40, 0, FIRST), hero("friend", 40, 1, SECOND),
                foe("foe", 100, 0, THIRD), foe("other", 100, 1, LAST));
        StoryWatch watch = book.open(all, EventSink.NOOP);
        watch.hurt("foe", "friend", 2, false, false);
        watch.turnCame("friend", StoryWatch.TurnFate.ACTS);
        watch.aimed("friend", "other");
        watch.hurt("hero", "foe", 3, false, false);
        watch.turnEnded("friend");
        book.close(watch, all, new Encounter.RunResult(1, null));
        assertThat(book.story().nodes().get("friend")).extracting(Story.Node::attacked, Story.Node::struckBack)
                .containsExactly(1, 0);
    }

    /** One wolf has had its turn when the other one falls, which has not. */
    @Test
    void aMonsterThatFallsBeforeItsOwnFirstTurnIsCountedSoAlthoughOneOfItsKindHasActed() {
        StoryBook book = book("hero", "wolf-1", "wolf-2");
        play(book, 1, Map.of("hero", strike("wolf-2", 9)),
                hero("hero", 40, 0, SECOND), foe("wolf-1", 5, 1, FIRST), foe("wolf-2", 5, 0, LAST));
        assertThat(book.story().nodes().get("wolf"))
                .extracting(Story.Node::acted, Story.Node::fallen, Story.Node::downBeforeFirstTurnFights)
                .containsExactly(1, 1, 1);
    }

    /** A grudge is kept until the next turn comes, and a turn that is lost is that turn. */
    @Test
    void aTurnThatIsNotActedEndsTheGrudge() {
        StoryBook book = book("hero", "friend", "foe");
        Combatant hero = hero("hero", 40, 0, SECOND);
        Combatant biter = foe("foe", 100, 0, FIRST);
        Combatant friend = new Combatant(spec("friend", Side.PARTY, 40, new Cell(1, 0), LAST).build());
        StoryWatch watch = book.open(List.of(hero, friend, biter), EventSink.NOOP);
        watch.hurt("foe", "hero", 2, false, false);
        watch.turnCame("hero", StoryWatch.TurnFate.LOST);
        watch.turnCame("hero", StoryWatch.TurnFate.ACTS);
        watch.aimed("hero", "foe");
        watch.hurt("hero", "foe", 3, false, false);
        watch.turnEnded("hero");
        book.close(watch, List.of(hero, friend, biter), new Encounter.RunResult(1, null));
        assertThat(book.story().nodes().get("hero")).extracting(Story.Node::attacked, Story.Node::struckBack)
                .containsExactly(1, 0);
    }

    /** Deeds and blows outside one's own turn are no turn of attack, and hurting one's own side is credit for nobody. */
    @Test
    void whatIsDoneOutsideTheTurnAndWhatHurtsFriendsCountsForNoTurnAndNoCredit() {
        StoryBook book = book("hero", "friend", "foe");
        Combatant hero = hero("hero", 40, 0, FIRST);
        Combatant friend = hero("friend", 40, 1, SECOND);
        Combatant biter = foe("foe", 100, 0, LAST);
        StoryWatch watch = book.open(List.of(hero, friend, biter), EventSink.NOOP);
        watch.turnCame("hero", StoryWatch.TurnFate.ACTS);
        watch.aimed("friend", "foe");
        watch.aimedAtFoes("friend");
        watch.hurt("hero", "friend", 40, true, false);
        watch.turnEnded("hero");
        watch.turnCame("foe", StoryWatch.TurnFate.ACTS);
        watch.aimed("hero", "foe");
        watch.turnEnded("foe");
        book.close(watch, List.of(hero, friend, biter), new Encounter.RunResult(1, null));
        assertThat(book.story().nodes().get("hero")).extracting(Story.Node::attacked, Story.Node::other, Story.Node::broughtDown)
                .containsExactly(0, 1, 0);
        assertThat(book.story().nodes().get("friend")).extracting(Story.Node::fallen, Story.Node::came)
                .containsExactly(1, 0);
        assertThat(book.story().nodes().get("foe")).extracting(Story.Node::other).isEqualTo(1);
    }

    /** The six ways a fight ends, each from the state of the heroes at its end. */
    @ParameterizedTest
    @CsvSource({
        "PARTY, UP, 0", "PARTY, DOWN, 1", "PARTY, DEAD, 2", "NOBODY, UP, 3", "ENEMY, DOWN, 4", "ENEMY, DEAD, 5", "NOBODY, DOWN, 4"
    })
    void theStepTellsWhoWonAndWhatBecameOfTheHeroes(String winner, String second, int step) {
        StoryBook book = book("hero", "hero-2", "foe");
        Combatant first = hero("hero", 40, 0, FIRST);
        Combatant other = hero("hero-2", 40, 1, SECOND);
        if (!"UP".equals(second)) {
            other.takeDamage("DEAD".equals(second) ? 100 : 40);
        }
        if (step > 3) {
            first.takeDamage("DEAD".equals(second) ? 100 : 40);
        }
        List<Combatant> all = List.of(first, other, foe("foe", 100, 0, LAST));
        Side won = "NOBODY".equals(winner) ? null : Side.valueOf(winner);
        book.close(book.open(all, EventSink.NOOP), all, new Encounter.RunResult(4, won));
        assertThat(book.story().ladder().get(step)).isEqualTo(1);
        assertThat(book.story().ladder().stream().mapToInt(Integer::intValue).sum()).isEqualTo(1);
        Map<Integer, Integer> ended = step < 3 ? book.story().endedIn().won() : book.story().endedIn().lost();
        assertThat(step == 3 ? book.story().endedIn().undecided() : ended).containsExactly(Map.entry(4, 1));
    }

    @Test
    void theShortestAndTheLongestFightAreKept() {
        StoryBook book = book("hero", "foe");
        Combatant hero = hero("hero", 40, 0, FIRST);
        List<Combatant> all = List.of(hero, foe("foe", 100, 0, LAST));
        // Neither the first fight nor the last is the shortest or the longest.
        for (int rounds : new int[] {6, 2, 9, 5}) {
            book.close(book.open(all, EventSink.NOOP), all, new Encounter.RunResult(rounds, null));
        }
        assertThat(book.story().rounds()).isEqualTo(new Story.Rounds(22, 2, 9));
        assertThat(book.story().endedIn().undecided()).containsExactly(Map.entry(2, 1), Map.entry(5, 1), Map.entry(6, 1), Map.entry(9, 1));
    }

    // ---- merging -------------------------------------------------------------------------------

    /** One fight of dice: three against two, everybody attacking the first enemy that is up. */
    private static void skirmish(StoryBook book, long seed) {
        AttackProfile axe = AttackProfile.builder("Axe", AttackKind.MELEE, 5, Dice.of(2, 8, 3), DamageType.SLASHING).reachFt(60).build();
        List<Combatant> all = List.of(
                hero("hero", 30, 0, 0), hero("hero-2", 24, 1, 0), hero("hero-3", 20, 2, 0),
                foe("wolf-1", 45, 0, 0), foe("wolf-2", 45, 1, 0));
        StoryWatch watch = book.open(all, EventSink.NOOP);
        Encounter.RunResult result = Encounter.builder(OPEN, all, new LabeledRandom(seed))
                .policyFor(c -> api -> api.enemies().stream().findFirst().ifPresent(target -> api.attack(target, axe)))
                .sink(watch)
                .build()
                .run(10);
        book.close(watch, all, result);
    }

    private static Story told(int from, int to) {
        StoryBook book = book("hero", "hero-2", "hero-3", "wolf-1", "wolf-2");
        for (int seed = from; seed < to; seed++) {
            skirmish(book, seed);
        }
        return book.story();
    }

    private static <T> List<T> added(List<T> a, List<T> b, BinaryOperator<T> add) {
        return IntStream.range(0, a.size()).mapToObj(i -> add.apply(a.get(i), b.get(i))).toList();
    }

    private static Map<Integer, Integer> added(Map<Integer, Integer> a, Map<Integer, Integer> b) {
        Map<Integer, Integer> sum = new TreeMap<>(a);
        b.forEach((round, fights) -> sum.merge(round, fights, Integer::sum));
        return sum;
    }

    private static Story.Node added(Story.Node a, Story.Node b) {
        return new Story.Node(a.came() + b.came(), a.acted() + b.acted(), a.attacked() + b.attacked(),
                a.helpedOnly() + b.helpedOnly(), a.helped() + b.helped(), a.other() + b.other(), a.lost() + b.lost(),
                a.down() + b.down(), a.dead() + b.dead(), a.struckBack() + b.struckBack(),
                a.wentDownFights() + b.wentDownFights(), a.firstDownRoundSum() + b.firstDownRoundSum(),
                a.downBeforeFirstTurnFights() + b.downBeforeFirstTurnFights(), a.broughtDown() + b.broughtDown(),
                a.fallen() + b.fallen(), a.hpLost() + b.hpLost(), added(a.firstTurn(), b.firstTurn(), Integer::sum));
    }

    /** As the page merges the answers of its steps: field by field, the shortest and the longest taken. */
    private static Story merged(Story a, Story b) {
        Map<String, Story.Node> nodes = new LinkedHashMap<>();
        a.nodes().forEach((name, node) -> nodes.put(name, added(node, b.nodes().get(name))));
        return new Story(added(a.ladder(), b.ladder(), Integer::sum),
                new Story.Rounds(a.rounds().sum() + b.rounds().sum(), Math.min(a.rounds().min(), b.rounds().min()),
                        Math.max(a.rounds().max(), b.rounds().max())),
                new Story.EndedIn(added(a.endedIn().won(), b.endedIn().won()), added(a.endedIn().lost(), b.endedIn().lost()),
                        added(a.endedIn().undecided(), b.endedIn().undecided())),
                nodes, links(nodes, a, b), deeds(nodes, a, b),
                new Story.Hp(a.hp().hpMax(), added(a.hp().won(), b.hp().won()), added(a.hp().lost(), b.hp().lost()),
                        added(a.hp().undecided(), b.hp().undecided())),
                facts(a, b), List.of(), List.of());
    }

    /** A fact missing in one of the two is a plain zero; the most frequent stand first, as in an answer. */
    private static List<Story.Fact> facts(Story a, Story b) {
        List<String> kinds = List.of("open", "landed", "caught2", "before");
        return Stream.concat(a.facts().stream(), b.facts().stream())
                .collect(Collectors.toMap(fact -> List.of(fact.kind(), fact.a(), fact.b()), fact -> fact,
                        (x, y) -> new Story.Fact(x.kind(), x.a(), x.b(), added(x.n(), y.n(), Integer::sum))))
                .values().stream()
                .sorted(Comparator.<Story.Fact>comparingInt(fact -> -fact.n().stream().mapToInt(Integer::intValue).sum())
                        .thenComparingInt(fact -> kinds.indexOf(fact.kind()))
                        .thenComparing(Story.Fact::a)
                        .thenComparing(Story.Fact::b))
                .toList();
    }

    private static List<Story.Link> links(Map<String, Story.Node> nodes, Story a, Story b) {
        List<String> order = List.copyOf(nodes.keySet());
        return Stream.concat(a.links().stream(), b.links().stream())
                .collect(Collectors.toMap(link -> List.of(link.from(), link.to()), link -> link, (x, y) -> new Story.Link(x.from(),
                        x.to(), x.damage() + y.damage(), x.toZero() + y.toZero(), x.kills() + y.kills(), x.healing() + y.healing(),
                        x.raised() + y.raised(), x.turnsTaken() + y.turnsTaken())))
                .values().stream()
                .sorted(Comparator.<Story.Link>comparingInt(link -> order.indexOf(link.from()))
                        .thenComparingInt(link -> order.indexOf(link.to())))
                .toList();
    }

    private static List<Story.Deed> deeds(Map<String, Story.Node> nodes, Story a, Story b) {
        List<String> order = List.copyOf(nodes.keySet());
        return Stream.concat(a.deeds().stream(), b.deeds().stream())
                .collect(Collectors.toMap(deed -> List.of(deed.by(), deed.name()), deed -> deed, (x, y) -> new Story.Deed(x.by(),
                        x.name(), x.uses() + y.uses(), x.damage() + y.damage(), x.big() || y.big())))
                .values().stream()
                .sorted(Comparator.<Story.Deed>comparingInt(deed -> order.indexOf(deed.by())).thenComparing(Story.Deed::name))
                .toList();
    }

    /** As the page adds two courses: the shorter is continued with its last value. */
    private static Story.Course added(Story.Course a, Story.Course b) {
        return new Story.Course(a.fights() + b.fights(), continued(a.party(), b.party()), continued(a.monsters(), b.monsters()));
    }

    private static List<Integer> continued(List<Integer> a, List<Integer> b) {
        return IntStream.range(0, Math.max(a.size(), b.size())).mapToObj(i -> at(a, i) + at(b, i)).toList();
    }

    private static int at(List<Integer> course, int i) {
        return course.isEmpty() ? 0 : course.get(Math.min(i, course.size() - 1));
    }

    @Test
    void theStoriesOfTwoStepsAddUpToTheStoryOfTheFightsOfBoth() {
        Story whole = told(0, 200);
        // The course is added only as far as every part carries a row, and the example fights of two parts are not added.
        assertThat(merged(told(0, 50), told(50, 200))).usingRecursiveComparison().ignoringFields("course", "examples")
                .isEqualTo(whole);
        assertThat(whole.facts()).isNotEmpty();
        assertThat(whole.ladder().stream().filter(fights -> fights > 0)).hasSizeGreaterThan(2);
    }
}
