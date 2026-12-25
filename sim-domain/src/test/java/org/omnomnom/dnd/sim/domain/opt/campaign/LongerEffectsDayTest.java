package org.omnomnom.dnd.sim.domain.opt.campaign;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.omnomnom.dnd.sim.adapter.out.content.SqliteContentSource;
import org.omnomnom.dnd.sim.domain.combat.AttackKind;
import org.omnomnom.dnd.sim.domain.combat.AttackProfile;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.CombatantSpec;
import org.omnomnom.dnd.sim.domain.combat.Encounter;
import org.omnomnom.dnd.sim.domain.combat.Limits;
import org.omnomnom.dnd.sim.domain.combat.Recharge;
import org.omnomnom.dnd.sim.domain.combat.RepeatSave;
import org.omnomnom.dnd.sim.domain.combat.ResourceSpec;
import org.omnomnom.dnd.sim.domain.combat.Rider;
import org.omnomnom.dnd.sim.domain.combat.TurnPolicy;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.event.EventLog;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterCatalog;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.grid.Grid;
import org.omnomnom.dnd.sim.domain.rng.LabeledRandom;
import org.omnomnom.dnd.sim.domain.scenario.Difficulty;
import org.omnomnom.dnd.sim.domain.scenario.Scenario;
import org.omnomnom.dnd.sim.domain.scenario.Shape;

/**
 * What a monster's longer effects and the adventuring day have to do with each other: none of them outlasts the fight, and a
 * hero that is of stone or at 0 Hit Points when a fight ends has no rest and no further fight.
 */
class LongerEffectsDayTest {

    private static final String HERO = "hero";
    private static final String FOCUS = "focus";
    private static final String GOBLIN = "goblin-minion";
    private static final String MEPHIT = "ice-mephit";
    private static final int NEVER = -1000;
    private static final int SURE = 1000;
    private static final int COST = 3;
    private static final Cell HERE = new Cell(5, 5);

    /** What a hero can have on it when a fight is won: what the monster's bite does, and the conditions that show it then. */
    private enum Lasting {
        STONE(new Rider(Set.of(Condition.RESTRAINED), Rider.Until.OPEN, new RepeatSave(Ability.CON, 13, true), Limits.NONE, null, false)
                .followedBy(Rider.of(Condition.PETRIFIED, Rider.Until.OPEN)), Condition.PETRIFIED),
        PARALYZED(new Rider(Set.of(Condition.PARALYZED), Rider.Until.MINUTE, new RepeatSave(Ability.CON, 13, true), Limits.NONE, null, false),
                Condition.PARALYZED),
        ASLEEP(new Rider(Set.of(Condition.UNCONSCIOUS), Rider.Until.MINUTE, null, Limits.NONE.endingOn(Limits.EndedBy.WAKING), null, false),
                Condition.UNCONSCIOUS),
        CHARMED(Rider.of(Condition.CHARMED, Rider.Until.MINUTE), Condition.CHARMED),
        WOUNDED(new Rider(Set.of(), Rider.Until.OPEN, null, Limits.NONE
                .withOngoing(new Limits.Ongoing(Dice.of(0, 1, COST), null, "infernal wound")).endingOn(Limits.EndedBy.HEALING), null, false)),
        POISONED(new Rider(Set.of(Condition.POISONED), Rider.Until.MINUTE, null, Limits.NONE.withoutHealing()
                .withOngoing(new Limits.Ongoing(Dice.of(0, 1, COST), DamageType.POISON, null)), null, false), Condition.POISONED);

        private final Rider rider;
        private final List<Condition> conditions;

        Lasting(Rider rider, Condition... conditions) {
            this.rider = rider;
            this.conditions = List.of(conditions);
        }

        /** What it costs the hero in a fight in which it has one turn after the bite and before the end. */
        private int cost() {
            return rider.limits().ongoing() == null ? 0 : COST;
        }
    }

    static SqliteContentSource source;
    static MonsterCatalog monsters;

    @BeforeAll
    static void open() {
        source = SqliteContentSource.open();
        monsters = MonsterCatalog.load(source);
    }

    @AfterAll
    static void close() {
        source.close();
    }

    /** It acts after everybody else, and its bow brings down whatever it is shot at. */
    private static CombatantSpec.Builder aHero(int hp, int saves) {
        AttackProfile bow = AttackProfile.builder("Bow", AttackKind.RANGED, SURE, Dice.of(0, 1, 500), DamageType.PIERCING).rangeFt(100).build();
        return CombatantSpec.builder(HERO, "Hero", Side.PARTY, 11, AbilityScores.of(10, 1, 10, 10, 10, 10), 1, hp)
                .saveBonuses(Map.of(Ability.CON, saves, Ability.DEX, saves)).position(HERE).attacks(List.of(bow))
                .resources(List.of(new ResourceSpec(FOCUS, 2, Recharge.FULL, Recharge.FULL)));
    }

    // ---- what a won fight leaves -------------------------------------------------------------------

    /** The monster bites the hero and then waits; in the second round a friend of the hero ends the fight, before the hero's turn. */
    private static EventLog fightThatAFriendWins(Combatant hero, AttackProfile bite) {
        AttackProfile bow = hero.attacks().getFirst();
        Combatant monster = new Combatant(CombatantSpec.builder("enemy-0", "Monster", Side.ENEMY, 5, AbilityScores.of(10, 30, 10, 10, 10, 10), 1, 50)
                .position(new Cell(6, 5)).diesAtZero(true).build());
        Combatant friend = new Combatant(CombatantSpec.builder("friend", "Friend", Side.PARTY, 5, AbilityScores.of(10, 20, 10, 10, 10, 10), 1, 50)
                .position(new Cell(1, 1)).build());
        int[] friendsTurn = {0};
        TurnPolicy policy = api -> {
            if (api.self() == monster && bite != null) {
                api.attack(hero, bite);
            } else if (api.self() == friend && ++friendsTurn[0] == 2) {
                api.attack(monster, bow);
            }
        };
        EventLog log = new EventLog();
        Encounter.RunResult result = Encounter.builder(Grid.open(12, 12), List.of(hero, friend, monster), new LabeledRandom(2))
                .policyFor(c -> policy).sink(log).build().run(5);
        assertThat(result.winner()).isEqualTo(Side.PARTY);
        return log;
    }

    private static int costs(EventLog log) {
        return log.of(CombatEvent.AbilityUse.class).stream().mapToInt(CombatEvent.AbilityUse::taken).sum();
    }

    /**
     * The hero has it on it when the fight is won, and nothing of it after the rest, where it regains Hit Points as ever: a fight in
     * which nobody bites it leaves it as it was. The next one that does do it to the hero again, as if it were the first: every
     * fight has an {@code enemy-0}, and a wound of the last one would close this one out.
     */
    @ParameterizedTest
    @EnumSource(Lasting.class)
    void nothingOfItGoesIntoTheNextFight(Lasting lasting) {
        AttackProfile bite = AttackProfile.builder("Bite", AttackKind.MELEE, SURE, Dice.of(0, 1, 1), DamageType.PIERCING).onHit(lasting.rider).build();
        Combatant hero = new Combatant(aHero(300, NEVER).build());
        EventLog first = fightThatAFriendWins(hero, bite);
        assertThat(hero.conditionList()).isEqualTo(lasting.conditions);
        assertThat(costs(first)).isEqualTo(lasting.cost());
        int hurt = hero.hp();
        assertThat(hurt).isLessThan(300);

        hero.takeDamage(20);
        Campaign.rest(hero, new HitDice(1, 8, () -> 0), false);
        assertThat(hero.conditionList()).isEmpty();
        assertThat(hero.isInTheFight()).isTrue();
        assertThat(hero.hp()).as("a 1 and no modifier").isEqualTo(hurt - 20 + 1);

        EventLog quiet = fightThatAFriendWins(hero, null);
        assertThat(quiet.of(CombatEvent.ConditionChange.class)).isEmpty();
        assertThat(hero.hp()).isEqualTo(hurt - 20 + 1);

        EventLog again = fightThatAFriendWins(hero, bite);
        assertThat(hero.conditionList()).isEqualTo(lasting.conditions);
        assertThat(costs(again)).isEqualTo(lasting.cost());
        assertThat(again.of(CombatEvent.ConditionChange.class)).isEqualTo(first.of(CombatEvent.ConditionChange.class));
    }

    // ---- who has no further fight ------------------------------------------------------------------

    private static Scenario against(String slug, int distance) {
        return new Scenario("solo-" + slug, 11, Difficulty.EASY, Shape.SINGLE, "open-field", 0, 0, Grid.open(20, 12), HERE,
                List.of(monsters.require(slug)), List.of(new Cell(HERE.x() + distance, HERE.y())));
    }

    /** A day of this fight and two of one goblin each, on a hero that has spent its Focus and starts it with five Hit Dice. */
    private static void assertDay(Combatant hero, Scenario first, int cleared, int diceLeft, int focus) {
        assertThat(hero.spendResource(FOCUS, 2)).isTrue();
        HitDice dice = new HitDice(5, 8, () -> 0);
        List<Scenario> day = List.of(first, against(GOBLIN, 4), against(GOBLIN, 4));

        assertThat(Campaign.clearedInOrder(hero, dice, day, fight -> 4)).isEqualTo(cleared);

        assertThat(dice.left()).isEqualTo(diceLeft);
        assertThat(hero.resourceCount(FOCUS)).isEqualTo(focus);
    }

    /**
     * The medusa gazes, the hero shoots it dead on its own turn, and at the end of that turn it makes its second save. If it fails, its
     * day is over: no enemy is left and the hero has Hit Points, but it is of stone, and nobody rests that way.
     */
    @Test
    void aHeroThatTurnsToStoneAsItWinsHasNoRestAndNoFurtherFight() {
        Combatant stone = new Combatant(aHero(300, NEVER).build());
        stone.takeDamage(100);
        assertDay(stone, against("medusa", 3), 0, 5, 0);
        assertThat(stone.hasCondition(Condition.PETRIFIED)).isTrue();
        assertThat(stone.hp()).isPositive();

        Combatant flesh = new Combatant(aHero(300, SURE).build());
        flesh.takeDamage(100);
        assertDay(flesh, against("medusa", 3), 3, 0, 2);
        assertThat(flesh.conditionList()).isEmpty();
    }

    /** The mephit that the hero shoots bursts beside it: nobody is left standing, and the hero's Hit Dice do not bring it back. */
    @Test
    void aHeroThatDropsAsItWinsHasNoRestAndNoFurtherFight() {
        Combatant fallen = new Combatant(aHero(300, NEVER).build());
        fallen.takeDamage(299);
        assertDay(fallen, against(MEPHIT, 1), 0, 5, 0);
        assertThat(fallen.isDying()).isTrue();

        Combatant hurt = new Combatant(aHero(300, NEVER).build());
        hurt.takeDamage(200);
        assertDay(hurt, against(MEPHIT, 1), 3, 0, 2);
    }
}
