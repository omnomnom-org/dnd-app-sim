package org.omnomnom.dnd.sim.domain.combat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.omnomnom.dnd.sim.domain.combat.Skirmish.at;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.omnomnom.dnd.sim.domain.ai.TacticalPolicy;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.event.EventLog;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Area;
import org.omnomnom.dnd.sim.domain.grid.Grid;
import org.omnomnom.dnd.sim.domain.rng.LabeledRandom;

/**
 * A creature may die, or be hurt, by a Reaction in the middle of what it does: its Multiattack, its breath, a walk or a
 * legendary action. The Reaction here is one that no creature of the game has, so that the engine is tried alone.
 */
class StrikeBackLoopsTest {

    private static final int KILLS = 1_000;
    private static final AttackProfile BITE = Skirmish.melee("Bite", 5, 10);

    /** Deals this much Fire damage back, to whoever has hurt the owner. */
    private record Answering(int damage) implements Feature {
        @Override
        public String id() {
            return "answering";
        }

        @Override
        public Optional<StrikeBack> strikesBack(Combatant self, Combatant source, int distanceFt) {
            return Optional.of(StrikeBack.unsaved("Answer", Dice.of(0, 1, damage), DamageType.FIRE));
        }
    }

    private static Combatant answering(String id, Side side, int x, int y, int damage) {
        return new Combatant(Skirmish.spec(id, side, 500, at(x, y)).saveBonuses(Map.of(Ability.STR, -50))
                .features(List.of(FeatureFactory.shared(new Answering(damage)))).build());
    }

    private static Combatant monster(int x, int y) {
        AttackRoutine threeBites = new AttackRoutine(List.of(new AttackRoutine.Slot(List.of(BITE)),
                new AttackRoutine.Slot(List.of(BITE)), new AttackRoutine.Slot(List.of(BITE))));
        return new Combatant(Skirmish.spec("monster", Side.ENEMY, 100, at(x, y)).attacks(List.of(BITE))
                .extraAttacks(2).routines(List.of(threeBites)).build());
    }

    /** A fight in which the monsters fight as they do and the party only stands. */
    private static Encounter monstersAct(EventLog log, Combatant... all) {
        return Encounter.builder(Grid.open(24, 12), List.of(all), new LabeledRandom(Skirmish.SEED))
                .policyFor(c -> c.side() == Side.ENEMY ? TacticalPolicy.DEFAULT : TurnPolicy.IDLE).sink(log).build();
    }

    private static EventLog round(Combatant... all) {
        EventLog log = new EventLog();
        Encounter fight = monstersAct(log, all);
        fight.rollInitiative();
        fight.runRound();
        return log;
    }

    /** What the fight says of the attacks, the falls and the uses, in their order. */
    private static List<String> story(List<CombatEvent> events) {
        return events.stream().map(StrikeBackLoopsTest::line).flatMap(Optional::stream).toList();
    }

    private static Optional<String> line(CombatEvent event) {
        return switch (event) {
            case CombatEvent.Attack a -> Optional.of("attack " + a.attacker());
            case CombatEvent.Opportunity o -> Optional.of("opportunity " + o.attacker());
            case CombatEvent.Legendary l -> Optional.of("legendary " + l.source());
            case CombatEvent.AbilityUse u -> Optional.of("use " + u.source() + " " + u.ability() + " " + u.taken());
            case CombatEvent.Down d -> Optional.of("down " + d.id());
            default -> Optional.empty();
        };
    }

    @Test
    void aMonsterStruckDownInItsMultiattackMakesNoFurtherAttackAndTheFightIsOver() {
        Combatant hero = answering("hero", Side.PARTY, 6, 5, KILLS);
        Combatant monster = monster(5, 5);
        EventLog log = new EventLog();
        Encounter fight = monstersAct(log, monster, hero);

        Encounter.RunResult result = fight.run();

        assertThat(result.winner()).isEqualTo(Side.PARTY);
        assertThat(story(log.events()))
                .containsExactly("attack monster", "down monster", "use hero Answer 100");
    }

    @Test
    void theOtherAttacksOfAMultiattackAreMadeWhenNobodyIsStruckDownAndOnlyTheFirstIsAnswered() {
        Combatant hero = answering("hero", Side.PARTY, 6, 5, 3);

        List<String> story = story(round(monster(5, 5), hero).events());

        assertThat(story).containsExactly("attack monster", "use hero Answer 3", "attack monster", "attack monster");
    }

    @Test
    void aBreathHurtsEverybodyItCatchesAndThenEachAnswersOnce() {
        SaveAction breath = new SaveAction("Breath", SaveAction.Cost.ACTION, new Area.Cone(30), Ability.STR, 15,
                Dice.of(0, 1, 20), DamageType.COLD, List.of(), false, false, new SaveAction.Usage.AtWill(), List.of(), null, null);
        Combatant dragon = new Combatant(Skirmish.spec("dragon", Side.ENEMY, 100, at(5, 5)).saveActions(List.of(breath)).build());
        Combatant first = answering("first", Side.PARTY, 6, 5, 2);
        Combatant second = answering("second", Side.PARTY, 7, 5, 2);
        Combatant third = answering("third", Side.PARTY, 8, 5, 2);

        List<String> story = story(round(dragon, first, second, third).events());

        assertThat(story).containsExactly(
                "use dragon Breath 60", "use first Answer 2", "use second Answer 2", "use third Answer 2");
    }

    @Test
    void aMonsterThatTheFirstAnswerKillsIsNotAnsweredAgainButItsBreathStillCatchesEverybody() {
        SaveAction breath = new SaveAction("Breath", SaveAction.Cost.ACTION, new Area.Cone(30), Ability.STR, 15,
                Dice.of(0, 1, 20), DamageType.COLD, List.of(), false, false, new SaveAction.Usage.AtWill(), List.of(), null, null);
        Combatant dragon = new Combatant(Skirmish.spec("dragon", Side.ENEMY, 100, at(5, 5)).saveActions(List.of(breath)).build());
        Combatant first = answering("first", Side.PARTY, 6, 5, KILLS);
        Combatant second = answering("second", Side.PARTY, 7, 5, KILLS);

        List<String> story = story(round(dragon, first, second).events());

        assertThat(story).containsExactly("use dragon Breath 40", "down dragon", "use first Answer 100");
        assertThat(second.hp()).isEqualTo(480);
    }

    @Test
    void aBossStruckDownByWhomItsLegendaryActionHurtsTakesNoMore() {
        Combatant boss = LegendaryActionsTest.boss(3);
        Combatant first = answering("first", Side.PARTY, 4, 5, KILLS);
        Combatant second = answering("second", Side.PARTY, 6, 5, KILLS);
        EventLog log = new EventLog();
        Encounter fight = Encounter.builder(Grid.open(12, 12), List.of(first, second, boss), new LabeledRandom(Skirmish.SEED))
                .policyFor(c -> TurnPolicy.IDLE).sink(log).build();
        fight.rollInitiative();
        fight.runRound();
        fight.runRound();

        List<String> story = story(log.events());

        assertThat(story).hasSize(3).containsSubsequence("legendary boss", "down boss");
        assertThat(story.getLast()).isEqualTo("use first Answer 300");
    }

    @Test
    void aWalkerThatStrikesBackAtAnOpportunityAttackWalksOnPastTheOneItKilled() {
        Combatant hero = answering("hero", Side.PARTY, 5, 5, KILLS);
        Combatant monster = Skirmish.foe("monster", at(4, 5), BITE);
        Combatant other = Skirmish.foe("other", at(9, 5), BITE);
        Skirmish skirmish = Skirmish.on(Grid.open(24, 12), hero, monster, other);
        TurnApi turn = skirmish.turnOf(hero, 60);

        turn.move(Skirmish.route(at(5, 5), at(6, 5), at(7, 5), at(8, 5), at(8, 6), at(8, 7), at(8, 8)));

        assertThat(hero.position()).isEqualTo(at(8, 8));
        assertThat(story(skirmish.events()))
                .containsExactly("opportunity monster", "down monster", "use hero Answer 100", "opportunity other");
    }

    @Test
    void aStrikeBackIsNotStruckBackAt() {
        Combatant hero = answering("hero", Side.PARTY, 6, 5, 3);
        Combatant monster = answering("monster", Side.ENEMY, 5, 5, 3);
        Skirmish skirmish = Skirmish.on(Grid.open(24, 12), monster, hero);

        skirmish.turnOf(monster, 30).attack(hero, BITE);

        assertThat(story(skirmish.events())).containsExactly("attack monster", "use hero Answer 3");
    }
}
