package org.omnomnom.dnd.sim.domain.combat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.omnomnom.dnd.sim.domain.combat.Skirmish.at;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent.ConditionChange;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.event.EventLog;
import org.omnomnom.dnd.sim.domain.combat.spell.BuffSpec;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Grid;
import org.omnomnom.dnd.sim.domain.rng.LabeledRandom;

/**
 * When an effect on a creature ends, and what the log says of it: after its rounds, on a repeated save, when the turn
 * of another creature starts or ends, whatever has become of that creature.
 */
class EffectsTest {

    private static final Grid OPEN = Grid.open(20, 12);
    private static final String HERO = "hero";
    private static final String WYVERN = "wyvern";
    private static final String STING = "Sting";
    private static final String TURN = "tick:hero:1";
    private static final int ALWAYS = 1000;
    private static final int NEVER = -1000;

    private final Combatant hero = heroWith(0);
    private final Combatant wyvern = Skirmish.foe(WYVERN, at(3, 2));

    private static Combatant heroWith(int wisdomSave) {
        return new Combatant(Skirmish.spec(HERO, Side.PARTY, 40, at(2, 2)).saveBonuses(Map.of(Ability.WIS, wisdomSave)).build());
    }

    private static EffectSpec sting(Ending ending) {
        return EffectSpec.of(WYVERN, STING, ending, Condition.POISONED);
    }

    private static ConditionChange gained(Condition c) {
        return ConditionChange.gained(HERO, c, WYVERN, STING);
    }

    private static ConditionChange lost(Condition c, String cause) {
        return ConditionChange.lost(HERO, c, WYVERN, cause);
    }

    private static List<ConditionChange> changes(Skirmish skirmish) {
        return skirmish.of(ConditionChange.class);
    }

    // ---- rounds and repeated saves -------------------------------------------------------------------

    @Test
    void roundsAreCountedAtTheEndOfTheBearersTurnsAndEffectsEndInTheOrderTheyCame() {
        Skirmish skirmish = Skirmish.on(OPEN, hero, wyvern);
        Effects effects = skirmish.effects();
        effects.apply(hero, EffectSpec.of(WYVERN, "a", new Ending.Rounds(1), Condition.PRONE));
        effects.apply(hero, EffectSpec.of(WYVERN, "b", new Ending.Rounds(2), Condition.FRIGHTENED));
        effects.apply(hero, EffectSpec.of(WYVERN, "c", new Ending.Rounds(1), Condition.POISONED));

        effects.endOfTurnOf(wyvern, "tick:wyvern:1"); // another creature's turn counts for nothing
        assertThat(hero.conditionList()).containsExactly(Condition.FRIGHTENED, Condition.POISONED, Condition.PRONE);
        effects.endOfTurnOf(hero, TURN);
        assertThat(hero.conditionList()).containsExactly(Condition.FRIGHTENED);
        effects.endOfTurnOf(hero, "tick:hero:2");
        assertThat(hero.conditionList()).isEmpty();

        assertThat(changes(skirmish)).containsExactly(
                ConditionChange.gained(HERO, Condition.PRONE, WYVERN, "a"),
                ConditionChange.gained(HERO, Condition.FRIGHTENED, WYVERN, "b"),
                ConditionChange.gained(HERO, Condition.POISONED, WYVERN, "c"),
                lost(Condition.PRONE, ConditionChange.ENDED),
                lost(Condition.POISONED, ConditionChange.ENDED),
                lost(Condition.FRIGHTENED, ConditionChange.ENDED));
    }

    private static EffectSpec held(int dc) {
        return EffectSpec.of(WYVERN, STING, new Ending.Rounds(10), Condition.PARALYZED).repeating(new RepeatSave(Ability.WIS, dc, true));
    }

    @Test
    void aSaveRepeatedWithSuccessEndsTheEffectAndAFailedOneDoesNot() {
        for (int bonus : new int[] {ALWAYS, NEVER}) {
            Combatant saver = heroWith(bonus);
            Skirmish skirmish = Skirmish.on(OPEN, saver, wyvern);
            skirmish.effects().apply(saver, held(15));
            skirmish.effects().endOfTurnOf(saver, TURN);
            assertThat(saver.hasCondition(Condition.PARALYZED)).as("bonus %d", bonus).isEqualTo(bonus == NEVER);
            assertThat(changes(skirmish)).startsWith(gained(Condition.PARALYZED));
            assertThat(changes(skirmish).contains(lost(Condition.PARALYZED, ConditionChange.SAVED))).isEqualTo(bonus == ALWAYS);
        }
    }

    /** Two wyverns that hold with one name: one save a turn, against the higher DC, frees from both, and a failure from neither. */
    @Test
    void effectsOfOneNameFromTwoCreaturesShareTheRepeatedSave() {
        int roll = d20OfTheTurn();
        for (int higher : new int[] {roll, roll + 1}) {
            Combatant saver = heroWith(0);
            Skirmish skirmish = Skirmish.on(OPEN, saver, wyvern, Skirmish.foe("other", at(8, 8)));
            skirmish.effects().apply(saver, held(higher - 5));
            skirmish.effects().apply(saver, EffectSpec.of("other", STING, new Ending.Rounds(10), Condition.POISONED)
                    .repeating(new RepeatSave(Ability.WIS, higher, true)));
            skirmish.effects().endOfTurnOf(saver, TURN);
            assertThat(saver.conditionList()).isEqualTo(higher == roll ? List.of() : List.of(Condition.PARALYZED, Condition.POISONED));
        }
    }

    /** The rounds of each are its own: what is over at the end of the turn is over, whatever becomes of the other. */
    @Test
    void effectsOfOneNameRunOutEachInItsOwnTime() {
        Combatant saver = heroWith(NEVER);
        Skirmish skirmish = Skirmish.on(OPEN, saver, wyvern, Skirmish.foe("other", at(8, 8)));
        skirmish.effects().apply(saver, held(15));
        skirmish.effects().apply(saver, EffectSpec.of("other", STING, new Ending.Rounds(1), Condition.POISONED)
                .repeating(new RepeatSave(Ability.WIS, 15, true)));
        skirmish.effects().endOfTurnOf(saver, TURN);
        assertThat(saver.conditionList()).containsExactly(Condition.PARALYZED);
        assertThat(changes(skirmish)).last().isEqualTo(ConditionChange.lost(HERO, Condition.POISONED, "other", ConditionChange.ENDED));
    }

    /** The save at the end of the turn comes before the end of the turn: an effect that would end with it can be shaken off. */
    @Test
    void theLastRepeatedSaveIsRolledBeforeTheEffectEndsWithTheTurn() {
        Combatant saver = heroWith(ALWAYS);
        saver.applyEffect(EffectSpec.of(WYVERN, STING, Ending.endOfTurnOf(HERO), Condition.POISONED)
                .repeating(new RepeatSave(Ability.WIS, 15, true)));
        EventLog log = new EventLog();
        Encounter fight = Encounter.builder(OPEN, List.of(saver, wyvern), new LabeledRandom(1)).policyFor(c -> TurnPolicy.IDLE).sink(log).build();
        fight.rollInitiative();
        fight.runRound();
        assertThat(log.of(ConditionChange.class)).containsExactly(lost(Condition.POISONED, ConditionChange.SAVED));
    }

    /** The d20 the hero rolls at the end of the turn: the first of the stream the turn names. */
    private static int d20OfTheTurn() {
        return Dice.rollD20(new LabeledRandom(Skirmish.SEED).stream(TURN));
    }

    /** Whether the hero shakes off, at the end of one turn, an effect whose DC is one more than its d20 comes to. */
    private static boolean savesAgainstOneMoreThanItRolls(Combatant hero, Combatant... others) {
        Combatant[] all = new Combatant[others.length + 1];
        all[0] = hero;
        System.arraycopy(others, 0, all, 1, others.length);
        Skirmish skirmish = Skirmish.on(OPEN, all);
        skirmish.effects().apply(hero, held(d20OfTheTurn() + 1));
        skirmish.effects().endOfTurnOf(hero, TURN);
        return !hero.hasCondition(Condition.PARALYZED);
    }

    @Test
    void aRepeatedSaveIsASaveLikeAnyOtherWithBlessAndAnAura() {
        assertThat(savesAgainstOneMoreThanItRolls(hero)).isFalse();

        Combatant blessed = heroWith(0);
        blessed.applyBuff(new BuffSpec("bless", "cleric", 10, null, Dice.of(1, 4), 0, false, null, false));
        assertThat(savesAgainstOneMoreThanItRolls(blessed)).isTrue();

        Feature aura = new Feature() {
            @Override
            public String id() {
                return "aura";
            }

            @Override
            public int allySaveBonus(Combatant self, Combatant saver, int distanceFt) {
                return distanceFt <= 10 ? 1 : 0;
            }
        };
        Combatant paladin = new Combatant(Skirmish.spec("paladin", Side.PARTY, 40, at(2, 3)).features(List.of(FeatureFactory.shared(aura))).build());
        assertThat(savesAgainstOneMoreThanItRolls(heroWith(0), paladin)).isTrue();
    }

    @Test
    void theSavesOfOneTurnShareTheTurnsStreamInTheOrderTheEffectsCame() {
        var stream = new LabeledRandom(Skirmish.SEED).stream(TURN);
        int first = Dice.rollD20(stream);
        int second = Dice.rollD20(stream);
        Skirmish skirmish = Skirmish.on(OPEN, hero, wyvern);
        skirmish.effects().apply(hero, EffectSpec.of(WYVERN, "a", Ending.OPEN, Condition.BLINDED).repeating(new RepeatSave(Ability.WIS, first, true)));
        skirmish.effects().apply(hero, EffectSpec.of(WYVERN, "b", Ending.OPEN, Condition.DEAFENED).repeating(new RepeatSave(Ability.WIS, second + 1, true)));
        skirmish.effects().endOfTurnOf(hero, TURN);
        assertThat(hero.conditionList()).containsExactly(Condition.DEAFENED);
    }

    // ---- turns -----------------------------------------------------------------------------------

    @Test
    void untilTheStartOfItsNextTurnIsUntilTheStingerActsAgain() {
        Skirmish skirmish = Skirmish.on(OPEN, hero, wyvern);
        Effects effects = skirmish.effects();
        effects.turnStarts(wyvern);
        effects.apply(hero, sting(Ending.startOfTurnOf(WYVERN)));
        effects.turnEnds(wyvern);

        effects.turnStarts(hero);
        effects.endOfTurnOf(hero, TURN);
        effects.turnEnds(hero);
        // Counted in rounds of the hero it would be gone by now.
        assertThat(hero.hasCondition(Condition.POISONED)).isTrue();

        assertThat(effects.turnStarts(wyvern)).isTrue();
        assertThat(hero.hasCondition(Condition.POISONED)).isFalse();
        assertThat(changes(skirmish)).containsExactly(gained(Condition.POISONED), lost(Condition.POISONED, ConditionChange.ENDED));
    }

    @Test
    void untilTheEndOfItsNextTurnOutlastsTheTurnInProgress() {
        Skirmish skirmish = Skirmish.on(OPEN, hero, wyvern);
        Effects effects = skirmish.effects();
        // Struck on its own walk: the turn in progress is not the next one.
        effects.turnStarts(hero);
        effects.apply(hero, sting(Ending.endOfTurnOf(HERO)));
        assertThat(effects.turnEnds(hero)).isFalse();
        assertThat(hero.hasCondition(Condition.POISONED)).isTrue();

        effects.turnStarts(hero);
        assertThat(hero.hasCondition(Condition.POISONED)).isTrue();
        assertThat(effects.turnEnds(hero)).isTrue();
        assertThat(hero.hasCondition(Condition.POISONED)).isFalse();
    }

    @Test
    void anEffectThatComesBetweenTwoTurnsEndsWithTheNextOne() {
        Skirmish skirmish = Skirmish.on(OPEN, hero, wyvern);
        Effects effects = skirmish.effects();
        effects.turnStarts(hero);
        effects.turnEnds(hero);
        effects.apply(hero, sting(Ending.endOfTurnOf(HERO))); // a legendary action after the hero's turn
        effects.turnStarts(hero);
        assertThat(effects.turnEnds(hero)).isTrue();
        assertThat(hero.hasCondition(Condition.POISONED)).isFalse();
    }

    @Test
    void theEndOfThisTurnIsTheEndOfWhosesoeverTurnItIs() {
        Skirmish skirmish = Skirmish.on(OPEN, hero, wyvern);
        Effects effects = skirmish.effects();
        effects.turnStarts(hero);
        effects.apply(wyvern, EffectSpec.of(WYVERN, STING, Ending.END_OF_THIS_TURN, Condition.INVISIBLE));
        assertThat(effects.turnEnds(hero)).isTrue();
        assertThat(wyvern.hasCondition(Condition.INVISIBLE)).isFalse();
    }

    @Test
    void aSecondStingBeforeTheFirstIsOverLeavesOneEffectWithTheLaterEnding() {
        Skirmish skirmish = Skirmish.on(OPEN, hero, wyvern);
        Effects effects = skirmish.effects();
        effects.turnStarts(hero);
        effects.apply(hero, sting(Ending.endOfTurnOf(HERO)));
        effects.turnEnds(hero);
        effects.turnStarts(hero);
        effects.apply(hero, sting(Ending.endOfTurnOf(HERO)));
        assertThat(hero.effects().active()).hasSize(1);
        assertThat(effects.turnEnds(hero)).isFalse();
        assertThat(hero.hasCondition(Condition.POISONED)).isTrue();
        assertThat(changes(skirmish)).containsExactly(gained(Condition.POISONED));
    }

    // ---- in a fight ------------------------------------------------------------------------------

    private static EventLog idleRound(Combatant... all) {
        EventLog log = new EventLog();
        Encounter fight = Encounter.builder(OPEN, List.of(all), new LabeledRandom(Skirmish.SEED)).policyFor(c -> TurnPolicy.IDLE).sink(log).build();
        fight.rollInitiative();
        fight.runRound();
        return log;
    }

    /** The poison of a wyvern that has died since is over when the wyvern would have acted, at both edges of its turn. */
    @ParameterizedTest
    @ValueSource(strings = {"START", "END"})
    void theTurnOfADeadCreatureStillComesRound(String edge) {
        Combatant second = Skirmish.foe("second", at(9, 9));
        wyvern.setDead(true);
        hero.applyEffect(sting(new Ending.TurnOf(WYVERN, Ending.Edge.valueOf(edge))));
        EventLog log = idleRound(hero, wyvern, second);
        assertThat(log.of(ConditionChange.class)).containsExactly(lost(Condition.POISONED, ConditionChange.ENDED));
        assertThat(log.of(CombatEvent.Turn.class)).extracting(CombatEvent.Turn::id).containsExactlyInAnyOrder(HERO, "second");
    }

    @Test
    void theRoundsOfACreatureAtZeroHitPointsAreCounted() {
        Combatant ally = Skirmish.hero("ally", 40, at(6, 6));
        hero.takeDamage(40);
        hero.stabilize();
        hero.applyEffect(sting(new Ending.Rounds(1)));
        hero.applyBuff(new BuffSpec("bless", "ally", 1, null, Dice.of(1, 4), 0, false, null, false));
        EventLog log = idleRound(hero, ally, wyvern);
        assertThat(log.of(ConditionChange.class)).containsExactly(lost(Condition.POISONED, ConditionChange.ENDED));
        assertThat(hero.hasBuff("bless")).isFalse();
    }

    @Test
    void nothingIsCountedForADeadCreature() {
        Combatant ally = Skirmish.hero("ally", 40, at(6, 6));
        hero.setDead(true);
        hero.applyEffect(sting(new Ending.Rounds(1)));
        assertThat(idleRound(hero, ally, wyvern).of(ConditionChange.class)).isEmpty();
    }
}
