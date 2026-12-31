package org.omnomnom.dnd.sim.domain.ai;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import java.util.List;
import java.util.Map;
import java.util.stream.LongStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.omnomnom.dnd.sim.domain.combat.AttackKind;
import org.omnomnom.dnd.sim.domain.combat.AttackProfile;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.CombatantSpec;
import org.omnomnom.dnd.sim.domain.combat.Encounter;
import org.omnomnom.dnd.sim.domain.combat.Feature;
import org.omnomnom.dnd.sim.domain.combat.Threat;
import org.omnomnom.dnd.sim.domain.combat.TurnPolicy;
import org.omnomnom.dnd.sim.domain.combat.WeaponKnowledge;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.event.EventLog;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellcastingSpec;
import org.omnomnom.dnd.sim.domain.content.spell.SpellCatalog;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.grid.Grid;
import org.omnomnom.dnd.sim.domain.grid.Route;
import org.omnomnom.dnd.sim.domain.rng.LabeledRandom;

/**
 * A creature learns that a weapon is magic by being hit with it, each for itself. Until then it reckons with the weapon as
 * a plain one: with its damage and its attack bonus less what the magic adds.
 */
class WeaponKnowledgeTest {

    /**
     * The first seed with which the hero's first roll with either weapon at either monster is from 10 to 19: with a high
     * bonus it hits, with a hopeless one it misses. Each test asserts the hit or the miss that it needs.
     */
    private static final long SEED = LongStream.range(0, 10_000)
            .filter(seed -> Stream.of("Blade:monster", "Blade:other-monster").allMatch(label -> middling(seed, label)))
            .findFirst()
            .orElseThrow();

    private static final Grid OPEN = Grid.open(24, 12);
    private static final String MONSTER = "monster";
    private static final String OTHER = "other-monster";
    private static final String HERO = "hero";
    private static final String ALLY = "ally";
    private static final Cell HERE = new Cell(5, 5);
    private static final Cell BESIDE = new Cell(6, 5);
    private static final Cell BELOW = new Cell(5, 6);

    private static boolean middling(long seed, String label) {
        int roll = Dice.rollD20(new LabeledRandom(seed).stream("hero:" + label));
        return roll >= 10 && roll <= 19;
    }

    /** Deals a flat {@code damage}, {@code magic} of which the magic of the weapon adds, as it adds to the attack roll. */
    private static AttackProfile weapon(String name, int attackBonus, int damage, int magic) {
        return AttackProfile.builder(name, AttackKind.MELEE, attackBonus, Dice.of(0, 1, damage), DamageType.SLASHING)
                .wielding(new AttackProfile.Wielding(Ability.STR, AttackProfile.Hold.IN_HAND, null, magic))
                .build();
    }

    /** Its turn comes first whatever it rolls. */
    private static Feature first() {
        return new Feature() {
            @Override
            public String id() {
                return "first";
            }

            @Override
            public int initiativeBonus(Combatant self) {
                return 100;
            }
        };
    }

    private static CombatantSpec.Builder spec(String id, Side side, Cell at, int armorClass) {
        return CombatantSpec.builder(id, id, side, 5, AbilityScores.allTens(), armorClass, 100).position(at);
    }

    private static Combatant monster(String id, Cell at) {
        return new Combatant(spec(id, Side.ENEMY, at, 1).attacks(List.of(weapon("Claw", 5, 3, 0))).build());
    }

    private static Combatant hero(String id, Cell at, AttackProfile... weapons) {
        return new Combatant(spec(id, Side.PARTY, at, 15).attacks(List.of(weapons)).features(List.of(() -> first())).build());
    }

    private static TurnPolicy strikes(Combatant target, int weapon) {
        return api -> api.attack(target, api.self().attacks().get(weapon));
    }

    /** One round; whoever has no policy here does nothing. */
    private static EventLog round(Map<String, TurnPolicy> policies, Combatant... all) {
        EventLog log = new EventLog();
        Encounter fight = Encounter.builder(OPEN, List.of(all), new LabeledRandom(SEED))
                .policyFor(c -> policies.getOrDefault(c.id(), TurnPolicy.IDLE))
                .sink(log)
                .build();
        fight.rollInitiative();
        fight.runRound();
        return log;
    }

    private static boolean hit(EventLog log) {
        return log.of(CombatEvent.Attack.class).getFirst().hit();
    }

    private static double feared(Combatant monster, Combatant hero, int weapon) {
        return Footing.fearedBy(monster).worth(hero, hero.attacks().get(weapon));
    }

    @Test
    void theWeaponIsFearedAsAPlainOneUntilItHasHit() {
        Combatant hero = hero(HERO, HERE, weapon("Blade", 20, 10, 3));
        Combatant monster = monster(MONSTER, BESIDE);
        assertThat(feared(monster, hero, 0)).isEqualTo(7.0);
        assertThat(TacticalPolicy.attacksAsFeared(hero, monster)).isEqualTo(7.0);

        assertThat(hit(round(Map.of(HERO, strikes(monster, 0)), hero, monster))).isTrue();

        assertThat(feared(monster, hero, 0)).isEqualTo(10.0);
        assertThat(TacticalPolicy.attacksAsFeared(hero, monster)).isEqualTo(10.0);
    }

    @Test
    void aMissTeachesNothing() {
        Combatant hero = hero(HERO, HERE, weapon("Blade", -100, 10, 3));
        Combatant monster = new Combatant(spec(MONSTER, Side.ENEMY, BESIDE, 30).build());

        assertThat(hit(round(Map.of(HERO, strikes(monster, 0)), hero, monster))).isFalse();

        assertThat(feared(monster, hero, 0)).isEqualTo(7.0);
    }

    @Test
    void oneCreatureLearnsNothingFromAHitOnAnother() {
        Combatant hero = hero(HERO, HERE, weapon("Blade", 20, 10, 3));
        Combatant monster = monster(MONSTER, BESIDE);
        Combatant struck = monster(OTHER, BELOW);

        assertThat(hit(round(Map.of(HERO, strikes(struck, 0)), hero, monster, struck))).isTrue();

        assertThat(feared(struck, hero, 0)).isEqualTo(10.0);
        assertThat(feared(monster, hero, 0)).isEqualTo(7.0);
    }

    /** Whoever fights on the bearer's side knows what they carry. */
    @Test
    void anAllyKnowsWithoutBeingHit() {
        Combatant hero = hero(HERO, HERE, weapon("Blade", 20, 10, 3));
        Combatant ally = hero(ALLY, BESIDE);

        assertThat(WeaponKnowledge.unseenBonus(hero, hero.attacks().getFirst(), ally)).isZero();
        assertThat(feared(ally, hero, 0)).isEqualTo(10.0);
    }

    @Test
    void eachWeaponIsLearnedByItself() {
        Combatant hero = hero(HERO, HERE, weapon("Blade", 20, 10, 3), weapon("Axe", 20, 10, 3));
        Combatant monster = monster(MONSTER, BESIDE);

        assertThat(hit(round(Map.of(HERO, strikes(monster, 0)), hero, monster))).isTrue();

        assertThat(feared(monster, hero, 0)).isEqualTo(10.0);
        assertThat(feared(monster, hero, 1)).isEqualTo(7.0);
    }

    @Test
    void theSameWeaponOfAnotherHeroIsAnotherWeapon() {
        Combatant hero = hero(HERO, HERE, weapon("Blade", 20, 10, 3));
        Combatant ally = hero(ALLY, BELOW, weapon("Blade", 20, 10, 3));
        Combatant monster = monster(MONSTER, BESIDE);

        assertThat(hit(round(Map.of(HERO, strikes(monster, 0)), hero, monster, ally))).isTrue();

        assertThat(feared(monster, ally, 0)).isEqualTo(7.0);
    }

    @Test
    void anOpportunityAttackTeachesToo() {
        Combatant hero = hero(HERO, HERE, weapon("Blade", 20, 10, 3));
        Combatant monster = monster(MONSTER, BESIDE);
        Route away = new Route(List.of(BESIDE, new Cell(7, 5), new Cell(8, 5)));

        EventLog log = round(Map.of(MONSTER, api -> api.move(away)), hero, monster);

        assertThat(log.of(CombatEvent.Opportunity.class)).hasSize(1);
        assertThat(monster.hp()).isLessThan(monster.maxHp());
        assertThat(feared(monster, hero, 0)).isEqualTo(10.0);
    }

    /**
     * A walk out of reach is weighed with the plain weapon until the walker has been hit with the magic one. Against Armor
     * Class 15 a +8 of which the walker knows +5 hits 11 times in 20 for 7; the +8 itself 14 times in 20 for 10.
     */
    @Test
    void aWalkRisksThePlainWeaponUntilTheWalkerHasBeenHitWithTheMagicOne() {
        Combatant hero = hero(HERO, HERE, weapon("Blade", 8, 10, 3));
        Combatant monster = new Combatant(spec(MONSTER, Side.ENEMY, BESIDE, 15).build());
        Route away = new Route(List.of(BESIDE, new Cell(7, 5)));
        List<Threat> threats = List.of(new Threat(hero, hero.attacks().getFirst()));

        assertThat(MovementTactics.exposure(monster, away, threats, OPEN)).isCloseTo(0.55 * 7, within(1e-12));

        assertThat(hit(round(Map.of(HERO, strikes(monster, 0)), hero, monster))).isTrue();

        assertThat(MovementTactics.exposure(monster, away, threats, OPEN)).isCloseTo(0.7 * 10, within(1e-12));
    }

    /**
     * The blade deals 20, of which the monster knows 10, and the club 15: the monster goes for the club's bearer, and once
     * the blade has hit it for the blade's.
     */
    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void theMonsterTurnsOnTheMagicWeaponOnceItHasBeenHitWithIt(boolean struck) {
        Combatant blade = hero(HERO, new Cell(4, 5), weapon("Blade", 20, 20, 10));
        Combatant club = hero(ALLY, new Cell(6, 5), weapon("Club", 20, 15, 0));
        Combatant monster = monster(MONSTER, HERE);
        TurnPolicy first = struck ? strikes(monster, 0) : TurnPolicy.IDLE;

        EventLog log = round(Map.of(HERO, first, MONSTER, TacticalPolicy.DEFAULT), blade, club, monster);

        CombatEvent.Attack answer = log.of(CombatEvent.Attack.class).stream()
                .filter(e -> e.attacker().equals(MONSTER)).findFirst().orElseThrow();
        assertThat(answer.target()).isEqualTo(struck ? HERO : ALLY);
    }

    /**
     * A monster that casts, with the two cantrips of a level 5 bard: the wisp is worth 5.4, the mockery 3.5 and 0.12 of
     * what the bow deals. It deals 16, of which the monster knows 13 until it has been hit: the mockery is worth it only then.
     */
    @ParameterizedTest
    @CsvSource({"false, Starry Wisp", "true, Vicious Mockery"})
    void theMockeryReckonsWithTheMagicOfAWeaponOnlyOnceItHasHit(boolean struck, String cantrip) {
        // a bow of 16, 3 of which its magic adds; Armor Class 12, so that the +3 of the wisp hits it six times in ten
        AttackProfile bow = AttackProfile.builder("Bow", AttackKind.RANGED, 20, Dice.of(0, 1, 16), DamageType.PIERCING)
                .rangeFt(80).rangeLongFt(320)
                .wielding(new AttackProfile.Wielding(Ability.DEX, AttackProfile.Hold.IN_HAND, null, 3))
                .build();
        Combatant hero = new Combatant(spec(HERO, Side.PARTY, HERE, 12).attacks(List.of(bow)).features(List.of(() -> first())).build());
        SpellcastingSpec casting = new SpellcastingSpec(
                Ability.CHA, List.of(), List.of(SpellCatalog.STARRY_WISP, SpellCatalog.VICIOUS_MOCKERY), List.of(), false);
        Combatant monster = new Combatant(spec(MONSTER, Side.ENEMY, new Cell(10, 5), 1).spellcasting(casting).build());
        TurnPolicy first = struck ? strikes(monster, 0) : TurnPolicy.IDLE;

        EventLog log = round(Map.of(HERO, first, MONSTER, TacticalPolicy.DEFAULT), hero, monster);

        assertThat(log.of(CombatEvent.SpellCast.class)).extracting(CombatEvent.SpellCast::spell).containsExactly(cantrip);
    }
}
