package org.omnomnom.dnd.sim.domain.combat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.omnomnom.dnd.sim.domain.combat.Skirmish.at;

import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.omnomnom.dnd.sim.domain.combat.Rider.Until;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent.ConditionChange;
import org.omnomnom.dnd.sim.domain.combat.event.EventLog;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Area;
import org.omnomnom.dnd.sim.domain.grid.Grid;
import org.omnomnom.dnd.sim.domain.rng.LabeledRandom;
import org.omnomnom.dnd.sim.domain.rng.Rng;

/**
 * An effect in two stages: the brass dragon's Sleep Breath ("the target has the Incapacitated condition until the end of its
 * next turn, at which point it repeats the save. Second Failure: The target has the Unconscious condition ..."), the medusa's
 * gaze (Restrained, then Petrified). And what ends the sleep: damage, or an ally's action.
 */
class TwoStagesTest {

    private static final Grid OPEN = Grid.open(20, 12);
    private static final String HERO = "hero";
    private static final String DRAGON = "dragon";
    private static final String BREATH = "Sleep Breath";
    private static final String GAZE = "Petrifying Gaze";
    private static final String FIRST_TURN = "tick:hero:1";
    private static final int ALWAYS = 1000;
    private static final int NEVER = -1000;
    private static final int SPEED = 30;

    private static final Limits UNTIL_WOKEN = Limits.NONE.endingOnDamage().endingOn(Limits.EndedBy.WAKING);
    private static final Rider ASLEEP = new Rider(Set.of(Condition.UNCONSCIOUS), Until.OPEN, null, UNTIL_WOKEN, null, false);
    private static final Rider DROWSY =
            new Rider(Set.of(Condition.INCAPACITATED), Until.END_OF_TARGET_TURN, new RepeatSave(Ability.CON, 15, true), Limits.NONE, null, false)
                    .followedBy(ASLEEP);
    private static final Rider STIFFENING =
            new Rider(Set.of(Condition.RESTRAINED), Until.OPEN, new RepeatSave(Ability.CON, 15, true), Limits.NONE, null, false)
                    .followedBy(Rider.of(Condition.PETRIFIED, Until.OPEN));

    private final Combatant dragon = Skirmish.foe(DRAGON, at(6, 2), Skirmish.melee("Bite", 5, 3));

    private static Combatant heroWith(int constitutionSave) {
        return new Combatant(Skirmish.spec(HERO, Side.PARTY, 40, at(2, 2)).saveBonuses(Map.of(Ability.CON, constitutionSave)).build());
    }

    private static ConditionChange gained(Condition c, String name) {
        return ConditionChange.gained(HERO, c, DRAGON, name);
    }

    private static ConditionChange lost(Condition c, String cause) {
        return ConditionChange.lost(HERO, c, DRAGON, cause);
    }

    /** A turn of {@code c} that goes by, as an encounter has it come and go. */
    private static void turn(Skirmish skirmish, Combatant c, int round) {
        skirmish.effects().turnStarts(c);
        skirmish.effects().endOfTurnOf(c, "tick:" + c.id() + ":" + round);
        skirmish.effects().turnEnds(c);
    }

    private static EffectSpec from(Combatant dragon, Combatant bearer, Rider rider, String name) {
        return rider.effect(dragon, name, bearer);
    }

    // ---- the second save -----------------------------------------------------------------------------

    @Test
    void aSecondFailureBringsTheSecondStageInThePlaceOfTheFirst() {
        Combatant hero = heroWith(NEVER);
        Skirmish skirmish = Skirmish.on(OPEN, hero, dragon);
        skirmish.effects().turnStarts(dragon);
        skirmish.effects().apply(hero, from(dragon, hero, DROWSY, BREATH));
        assertThat(hero.conditionList()).containsExactly(Condition.INCAPACITATED);

        turn(skirmish, hero, 1);
        assertThat(hero.conditionList()).containsExactly(Condition.UNCONSCIOUS);
        turn(skirmish, dragon, 2);
        turn(skirmish, hero, 2); // nothing is repeated any more

        assertThat(hero.conditionList()).containsExactly(Condition.UNCONSCIOUS);
        assertThat(skirmish.of(ConditionChange.class)).containsExactly(
                gained(Condition.INCAPACITATED, BREATH),
                lost(Condition.INCAPACITATED, ConditionChange.ENDED),
                gained(Condition.UNCONSCIOUS, BREATH));
    }

    @Test
    void aSuccessEndsItForGood() {
        Combatant hero = heroWith(ALWAYS);
        Skirmish skirmish = Skirmish.on(OPEN, hero, dragon);
        skirmish.effects().turnStarts(dragon);
        skirmish.effects().apply(hero, from(dragon, hero, STIFFENING, GAZE));
        turn(skirmish, hero, 1);
        turn(skirmish, hero, 2);
        assertThat(hero.conditionList()).isEmpty();
        assertThat(skirmish.of(ConditionChange.class))
                .containsExactly(gained(Condition.RESTRAINED, GAZE), lost(Condition.RESTRAINED, ConditionChange.SAVED));
    }

    /** "At the end of its next turn": one that comes in the creature's own turn waits for the end of the one after. */
    @Test
    void theSaveIsNotRepeatedAtTheEndOfTheTurnTheEffectCameIn() {
        Combatant hero = heroWith(NEVER);
        Skirmish skirmish = Skirmish.on(OPEN, hero, dragon);
        skirmish.effects().turnStarts(hero);
        skirmish.effects().apply(hero, from(dragon, hero, DROWSY, BREATH));
        skirmish.effects().apply(hero, from(dragon, hero, STIFFENING, GAZE));
        skirmish.effects().endOfTurnOf(hero, FIRST_TURN);
        skirmish.effects().turnEnds(hero);
        assertThat(hero.conditionList()).containsExactly(Condition.INCAPACITATED, Condition.RESTRAINED);
        turn(skirmish, hero, 2);
        assertThat(hero.conditionList()).containsExactly(Condition.PETRIFIED, Condition.UNCONSCIOUS);
    }

    // ---- several of one name ---------------------------------------------------------------------------

    private static Rider stiffening(int dc) {
        return new Rider(Set.of(Condition.RESTRAINED), Until.OPEN, new RepeatSave(Ability.CON, dc, true), Limits.NONE, null, false)
                .followedBy(Rider.of(Condition.PETRIFIED, Until.OPEN));
    }

    /** What the hero rolls at the end of its first turn, from the stream the turn names: the first d20, the second one. */
    private static int d20(int which) {
        Rng stream = new LabeledRandom(Skirmish.SEED).stream(FIRST_TURN);
        int roll = 0;
        for (int i = 0; i < which; i++) {
            roll = Dice.rollD20(stream);
        }
        return roll;
    }

    private Skirmish underTheGazeOf(Combatant hero, Combatant weaker, int dc, Combatant stronger, int higherDc) {
        Skirmish skirmish = Skirmish.on(OPEN, hero, weaker, stronger);
        skirmish.effects().turnStarts(weaker);
        skirmish.effects().apply(hero, from(weaker, hero, stiffening(dc), GAZE));
        skirmish.effects().apply(hero, from(stronger, hero, stiffening(higherDc), GAZE));
        return skirmish;
    }

    /** Two medusas: one save, against the higher DC, and one failure turns the hero to stone once. */
    @Test
    void severalGazesAskOneSaveAndAFailureTurnsToStoneOnce() {
        int roll = d20(1);
        Combatant hero = heroWith(0);
        Combatant other = Skirmish.foe("other", at(6, 4));
        Skirmish skirmish = underTheGazeOf(hero, dragon, roll, other, roll + 1); // it would do against the first
        turn(skirmish, hero, 1);

        assertThat(hero.effects().active()).extracting(StatusEffects.ActiveEffect::spec)
                .containsExactly(EffectSpec.of("other", GAZE, Ending.OPEN, Condition.PETRIFIED));
        assertThat(skirmish.of(ConditionChange.class)).containsExactly(
                gained(Condition.RESTRAINED, GAZE),
                ConditionChange.lost(HERO, Condition.RESTRAINED, "other", ConditionChange.ENDED),
                ConditionChange.gained(HERO, Condition.PETRIFIED, "other", GAZE));
        assertThat(Dice.rollD20(skirmish.ctx().rng().stream(FIRST_TURN))).as("one roll before this one").isEqualTo(d20(2));
    }

    @Test
    void aSuccessAgainstTheHighestDcEndsThemAll() {
        int roll = d20(1);
        for (boolean higherFirst : new boolean[] {false, true}) {
            Combatant hero = heroWith(0);
            Skirmish skirmish = underTheGazeOf(hero, dragon, higherFirst ? roll : -100, Skirmish.foe("other", at(6, 4)), higherFirst ? -100 : roll);
            turn(skirmish, hero, 1);
            assertThat(hero.effects().active()).isEmpty();
            assertThat(skirmish.of(ConditionChange.class)).containsExactly(gained(Condition.RESTRAINED, GAZE),
                    ConditionChange.lost(HERO, Condition.RESTRAINED, "other", ConditionChange.SAVED));
        }
    }

    /** A breath and a gaze are two effects: each asks its own save, and one may hold while the other lets go. */
    @Test
    void effectsOfDifferentNamesKeepTheirOwnSaves() {
        Combatant hero = heroWith(0);
        Skirmish skirmish = Skirmish.on(OPEN, hero, dragon);
        skirmish.effects().turnStarts(dragon);
        skirmish.effects().apply(hero, from(dragon, hero, stiffening(d20(1) + 1), GAZE));
        skirmish.effects().apply(hero, from(dragon, hero, stiffening(d20(2)), "Petrifying Breath"));
        turn(skirmish, hero, 1);
        assertThat(hero.effects().active()).extracting(effect -> effect.spec().name()).containsExactly(GAZE);
        assertThat(hero.conditionList()).containsExactly(Condition.PETRIFIED);
    }

    /** One gaze came before the hero's turn and one in it: only the first has its save now, and the other has its own later. */
    @Test
    void aGazeThatCameInTheTurnItselfWaitsForItsOwnSave() {
        Combatant hero = heroWith(ALWAYS);
        Combatant other = Skirmish.foe("other", at(6, 4));
        Skirmish skirmish = Skirmish.on(OPEN, hero, dragon, other);
        skirmish.effects().turnStarts(dragon);
        skirmish.effects().apply(hero, from(dragon, hero, STIFFENING, GAZE));
        skirmish.effects().turnStarts(hero);
        skirmish.effects().apply(hero, from(other, hero, STIFFENING, GAZE));
        skirmish.effects().endOfTurnOf(hero, FIRST_TURN);
        assertThat(hero.effects().active()).extracting(effect -> effect.spec().source()).containsExactly("other");
        turn(skirmish, hero, 2);
        assertThat(hero.conditionList()).isEmpty();
    }

    /**
     * Two silver dragons, one of whose breaths has paralyzed the hero already: the save it repeats for that is the save of the
     * other one's first stage as well. A success ends both, and with a failure the second stage of the later one comes too.
     */
    @Test
    void aFirstAndASecondStageOfOneNameShareTheSave() {
        EffectSpec paralyzed = EffectSpec.of("other", BREATH, new Ending.Rounds(10), Condition.PARALYZED).repeating(new RepeatSave(Ability.CON, 20, true));
        for (int bonus : new int[] {NEVER, ALWAYS}) {
            Combatant hero = heroWith(bonus);
            Skirmish skirmish = Skirmish.on(OPEN, hero, dragon, Skirmish.foe("other", at(6, 4)));
            skirmish.effects().turnStarts(dragon);
            skirmish.effects().apply(hero, paralyzed);
            skirmish.effects().apply(hero, from(dragon, hero, DROWSY, BREATH));
            turn(skirmish, hero, 1);
            assertThat(hero.conditionList()).isEqualTo(bonus == ALWAYS ? List.of() : List.of(Condition.PARALYZED, Condition.UNCONSCIOUS));
            assertThat(Dice.rollD20(skirmish.ctx().rng().stream(FIRST_TURN))).as("one roll before this one").isEqualTo(d20(2));
        }
    }

    // ---- what has no second stage ----------------------------------------------------------------------

    /** The medusa: "if it is still Restrained". What has ended before asks for nothing. */
    @Test
    void aFirstStageThatIsOverBringsNoSecond() {
        Combatant hero = heroWith(NEVER);
        Skirmish skirmish = Skirmish.on(OPEN, hero, dragon);
        skirmish.effects().apply(hero, from(dragon, hero, STIFFENING, GAZE));
        skirmish.effects().end(hero, effect -> true, ConditionChange.ENDED);
        turn(skirmish, hero, 1);
        assertThat(hero.conditionList()).isEmpty();
    }

    @Test
    void aCreatureImmuneToTheSecondStageIsFreeAfterIt() {
        Combatant hero = new Combatant(Skirmish.spec(HERO, Side.PARTY, 40, at(2, 2)).saveBonuses(Map.of(Ability.CON, NEVER))
                .conditionImmunities(Set.of(Condition.PETRIFIED)).build());
        Skirmish skirmish = Skirmish.on(OPEN, hero, dragon);
        skirmish.effects().apply(hero, from(dragon, hero, STIFFENING, GAZE));
        turn(skirmish, hero, 1);
        assertThat(hero.conditionList()).isEmpty();
        assertThat(skirmish.of(ConditionChange.class))
                .containsExactly(gained(Condition.RESTRAINED, GAZE), lost(Condition.RESTRAINED, ConditionChange.ENDED));
    }

    @Test
    void aSecondStageNeedsASaveAndIsTheLast() {
        Rider prone = Rider.of(Condition.PRONE, Until.OPEN);
        assertThatThrownBy(() -> prone.followedBy(ASLEEP)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> STIFFENING.followedBy(DROWSY)).isInstanceOf(IllegalArgumentException.class);
    }

    /** In a fight, from the breath to the sleep: the saves are the action's own and the one at the end of the hero's turn. */
    @Test
    void theSecondStageBreaksConcentrationWhereTheFirstLeftIt() {
        Combatant hero = heroWith(NEVER);
        hero.setConcentratingOn("bless");
        hero.applyEffect(EffectSpec.of(HERO, "Bless", Ending.OPEN, Condition.DEAFENED).heldBy(HERO));
        SaveAction gaze = new SaveAction(GAZE, SaveAction.Cost.ACTION, new Area.Cone(30), Ability.CON, 15, null, null,
                List.of(), false, false, new SaveAction.Usage.AtWill(), List.of(STIFFENING), null, null);
        Combatant medusa = new Combatant(Skirmish.spec(DRAGON, Side.ENEMY, 100, at(6, 2)).saveActions(List.of(gaze)).build());
        EventLog log = new EventLog();
        boolean[] used = {false};
        Encounter fight = Encounter.builder(OPEN, List.of(hero, medusa), new LabeledRandom(3))
                .policyFor(c -> api -> {
                    if (api.self() == medusa && !used[0]) {
                        used[0] = api.useSaveAction(gaze, hero.position()).isPresent();
                        assertThat(hero.concentratingOn()).isEqualTo("bless");
                    }
                })
                .sink(log).build();
        Encounter.RunResult result = fight.run(10);

        assertThat(hero.hasCondition(Condition.PETRIFIED)).isTrue();
        assertThat(log.of(CombatEvent.ConcentrationBroken.class)).containsExactly(new CombatEvent.ConcentrationBroken(HERO));
        // Nobody of its side is left: the fight is lost, with all its Hit Points.
        assertThat(result.winner()).isEqualTo(Side.ENEMY);
        assertThat(result.rounds()).isLessThanOrEqualTo(2);
        assertThat(hero.hp()).isEqualTo(40);
    }

    // ---- asleep ----------------------------------------------------------------------------------------

    @Test
    void aSleeperIsStruckAsOneAndIsProneWhenTheDamageHasWokenIt() {
        Combatant hero = heroWith(0);
        Combatant biter = Skirmish.foe(DRAGON, at(3, 2), Skirmish.melee("Bite", 5, 3));
        Skirmish skirmish = Skirmish.on(OPEN, hero, biter);
        skirmish.effects().apply(hero, from(biter, hero, ASLEEP, BREATH));
        assertThat(hero.isInTheFight()).isTrue();
        assertThat(Conditions.canAct(hero)).isFalse();
        assertThat(hero.heldUntilDamaged()).isTrue();

        TurnApi turn = skirmish.turnOf(biter, SPEED);
        assertThat(turn.enemies()).containsExactly(hero);
        assertThat(turn.attack(hero, biter.attacks().getFirst())).hasValue(3);

        assertThat(skirmish.of(CombatEvent.Attack.class)).singleElement().matches(CombatEvent.Attack::crit);
        assertThat(hero.conditionList()).containsExactly(Condition.PRONE);
        assertThat(skirmish.of(ConditionChange.class)).containsExactly(
                gained(Condition.UNCONSCIOUS, BREATH),
                lost(Condition.UNCONSCIOUS, ConditionChange.DAMAGE),
                ConditionChange.gained(HERO, Condition.PRONE, HERO, "Unconscious"));
        assertThat(Conditions.canAct(hero)).isTrue();
    }

    @Test
    void anAllyBesideItWakesASleeperWithItsAction() {
        Combatant hero = heroWith(0);
        Combatant friend = Skirmish.hero("friend", 20, at(3, 3));
        Skirmish skirmish = Skirmish.on(OPEN, hero, friend, dragon);
        TurnApi turn = skirmish.turnOf(friend, SPEED);
        assertThat(turn.wake(hero)).as("awake").isFalse();
        skirmish.effects().apply(hero, from(dragon, hero, ASLEEP, BREATH));

        assertThat(turn.wake(friend)).as("itself").isFalse();
        assertThat(turn.wake(dragon)).as("an opponent").isFalse();
        assertThat(turn.resources().action()).isTrue();
        assertThat(turn.wake(hero)).isTrue();
        assertThat(turn.resources().action()).isFalse();
        assertThat(turn.resources().bonus()).isTrue();

        assertThat(hero.conditionList()).containsExactly(Condition.PRONE);
        assertThat(skirmish.events()).containsExactly(
                gained(Condition.UNCONSCIOUS, BREATH),
                new CombatEvent.AbilityUse("friend", "Wake", "action", 0, 0),
                lost(Condition.UNCONSCIOUS, ConditionChange.WOKEN),
                ConditionChange.gained(HERO, Condition.PRONE, HERO, "Unconscious"));
    }

    @Test
    void nobodyIsWokenFromAfarNorWithoutAnActionNorFromWhatThatDoesNotEnd() {
        Combatant hero = heroWith(0);
        Combatant friend = Skirmish.hero("friend", 20, at(3, 3));
        Combatant distant = Skirmish.hero("distant", 20, at(4, 2));
        Combatant pinned = Skirmish.hero("pinned", 20, at(2, 3));
        Combatant stunned = Skirmish.hero("stunned", 20, at(3, 2));
        stunned.addCondition(Condition.STUNNED);
        Skirmish skirmish = Skirmish.on(OPEN, hero, friend, distant, pinned, stunned, dragon);
        skirmish.effects().apply(hero, from(dragon, hero, ASLEEP, BREATH));
        skirmish.effects().apply(pinned, EffectSpec.of(DRAGON, GAZE, Ending.OPEN, Condition.PARALYZED).limiting(Limits.NONE.endingOnDamage()));

        assertThat(skirmish.turnOf(distant, SPEED).wake(hero)).isFalse();
        assertThat(skirmish.turnOf(friend, SPEED).wake(pinned)).isFalse();
        assertThat(skirmish.turnOf(stunned, SPEED).wake(hero)).as("by one that cannot act").isFalse();
        TurnApi spent = skirmish.turnOf(friend, SPEED);
        assertThat(spent.dash()).isTrue();
        assertThat(spent.wake(hero)).isFalse();
        assertThat(hero.hasCondition(Condition.UNCONSCIOUS)).isTrue();
    }
}
