package org.omnomnom.dnd.sim.domain.combat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.omnomnom.dnd.sim.domain.combat.Skirmish.at;

import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent.ConditionChange;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellcastingSpec;
import org.omnomnom.dnd.sim.domain.content.spell.SpellCatalog;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.core.DamageResponse;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Grid;

/**
 * Shaking a creature out of a Hypnotic Pattern ("The spell ends for an affected creature if it takes any damage or if someone
 * else uses an action to shake the creature out of its stupor"), and whether waking a creature gives it a turn at all.
 */
class WakingTest {

    private static final Grid OPEN = Grid.open(30, 12);
    private static final int SPEED = 30;
    private static final String WIZARD = "wizard";
    private static final String EARLY = "early";
    private static final String BETWEEN = "between";
    private static final String LATER = "later";
    private static final Limits UNTIL_WOKEN = Limits.NONE.endingOnDamage().endingOn(Limits.EndedBy.WAKING);

    private final Combatant helper = Skirmish.foe("helper", at(11, 5), Skirmish.melee("Bite", 5, 3));
    private final Combatant sleeper = new Combatant(Skirmish.spec("sleeper", Side.ENEMY, 100, at(12, 5)).saveBonuses(Map.of(Ability.WIS, -1000))
            .damageResponses(Map.of(DamageType.COLD, DamageResponse.IMMUNE)).creatureType("humanoid").build());
    private final Combatant early = Skirmish.foe(EARLY, at(20, 1));
    private final Combatant between = Skirmish.foe(BETWEEN, at(20, 3));
    private final Combatant later = Skirmish.foe(LATER, at(20, 5));
    private final Combatant wizard = new Combatant(Skirmish.spec(WIZARD, Side.PARTY, 60, at(2, 5)).spellcasting(new SpellcastingSpec(
            Ability.INT, List.of(new SpellcastingSpec.Slot(3, 4)), List.of(),
            List.of(SpellCatalog.HYPNOTIC_PATTERN, SpellCatalog.HOLD_PERSON), false)).build());
    private final Skirmish skirmish = Skirmish.on(OPEN, helper, sleeper, early, between, later, wizard);

    /** It is the helper's turn, one before the sleeper's but for that of the creature between them. */
    @BeforeEach
    void itIsTheHelpersTurn() {
        skirmish.ctx().turns().is(List.of(early, helper, between, sleeper, later));
        skirmish.effects().turnStarts(helper);
    }

    private boolean wakingHelps() {
        return skirmish.turnOf(helper, SPEED).wakingGivesATurn(sleeper);
    }

    /** Put on the sleeper before the turn in progress. */
    private void before(EffectSpec effect) {
        skirmish.effects().turnStarts(early);
        skirmish.effects().apply(sleeper, effect);
        skirmish.effects().turnStarts(helper);
    }

    private static EffectSpec sleep(Ending until) {
        return EffectSpec.of(WIZARD, "Sleep", until, Condition.UNCONSCIOUS).limiting(UNTIL_WOKEN);
    }

    // ---- the spell ---------------------------------------------------------------------------------------

    @Test
    void anAllysActionShakesACreatureOutOfAHypnoticPattern() {
        Combatant second = helper;
        skirmish.turnOf(wizard, SPEED).castSpell(SpellCatalog.HYPNOTIC_PATTERN, sleeper);
        // The helper has no such penalty to its save; whether it was caught is not what this asks.
        skirmish.effects().end(second, effect -> true, ConditionChange.ENDED);
        assertThat(sleeper.canBeWoken()).isTrue();
        assertThat(Conditions.effectiveSpeedFt(sleeper)).isZero();
        assertThat(wizard.concentratingOn()).isEqualTo("hypnotic-pattern");
        assertThat(wakingHelps()).isTrue();
        int before = skirmish.events().size();

        TurnApi turn = skirmish.turnOf(helper, SPEED);
        assertThat(turn.wake(sleeper)).isTrue();

        assertThat(turn.resources().action()).isFalse();
        assertThat(Conditions.canAct(sleeper)).isTrue();
        assertThat(Conditions.effectiveSpeedFt(sleeper)).isEqualTo(SPEED);
        assertThat(wizard.concentratingOn()).as("nobody is left under the spell").isNull();
        assertThat(skirmish.events().subList(before, skirmish.events().size())).containsExactly(
                new CombatEvent.AbilityUse("helper", "Wake", "action", 0, 0, 0),
                ConditionChange.lost("sleeper", Condition.INCAPACITATED, WIZARD, ConditionChange.WOKEN));
        assertThat(turn.wake(sleeper)).isFalse();
    }

    @Test
    void aHoldThatOnlyASaveEndsIsNotShakenOff() {
        skirmish.effects().apply(sleeper, EffectSpec.of(WIZARD, "Hold Person", new Ending.Rounds(10), Condition.PARALYZED));
        assertThat(wakingHelps()).isFalse();
        assertThat(skirmish.turnOf(helper, SPEED).wake(sleeper)).isFalse();
    }

    /** The spell itself, as a hero casts it: "At the end of each of its turns, the target repeats the save", and nothing else ends it. */
    @Test
    void aHoldPersonIsNotShakenOff() {
        skirmish.turnOf(wizard, SPEED).castSpell(SpellCatalog.HOLD_PERSON, sleeper, 3, false);
        assertThat(sleeper.hasCondition(Condition.PARALYZED)).isTrue();
        assertThat(wizard.concentratingOn()).isEqualTo(SpellCatalog.HOLD_PERSON.id());
        assertThat(wakingHelps()).isFalse();
        assertThat(skirmish.turnOf(helper, SPEED).wake(sleeper)).isFalse();
        assertThat(sleeper.hasCondition(Condition.PARALYZED)).isTrue();
    }

    // ---- whether it gives it a turn --------------------------------------------------------------------------

    @Test
    void nobodyAwakeIsGivenATurn() {
        assertThat(wakingHelps()).isFalse();
    }

    static Stream<Arguments> endings() {
        return Stream.of(
                Arguments.of(Ending.OPEN, true),
                Arguments.of(new Ending.Rounds(1), true),
                Arguments.of(Ending.END_OF_THIS_TURN, false),
                Arguments.of(Ending.startOfTurnOf("sleeper"), false),
                Arguments.of(Ending.endOfTurnOf("sleeper"), true),
                Arguments.of(Ending.startOfTurnOf(BETWEEN), false),
                Arguments.of(Ending.endOfTurnOf(BETWEEN), false),
                Arguments.of(Ending.startOfTurnOf(LATER), true),
                Arguments.of(Ending.endOfTurnOf(LATER), true),
                Arguments.of(Ending.startOfTurnOf(EARLY), true),
                Arguments.of(Ending.endOfTurnOf(EARLY), true),
                Arguments.of(Ending.endOfTurnOf("helper"), false),
                Arguments.of(Ending.startOfTurnOf("nobody"), true));
    }

    /** Only what is still there when the sleeper's turn comes takes it from the sleeper. A round is counted at the end of that turn. */
    @ParameterizedTest
    @MethodSource("endings")
    void whatIsOverByItsTurnIsNotWorthAnAction(Ending until, boolean helps) {
        before(sleep(until));
        assertThat(wakingHelps()).isEqualTo(helps);
    }

    /** "Until the end of the helper's next turn", said during the helper's turn, is not over with it. */
    @Test
    void whatCameDuringThisTurnDoesNotEndWithIt() {
        skirmish.effects().apply(sleeper, sleep(Ending.endOfTurnOf("helper")));
        assertThat(wakingHelps()).isTrue();
        skirmish.effects().apply(sleeper, sleep(Ending.startOfTurnOf("helper")));
        assertThat(wakingHelps()).isTrue();
    }

    /** The order goes round: seen from the last of them, the first is next, and the sleeper comes after it. */
    @Test
    void theNextRoundIsSeenToo() {
        skirmish.effects().apply(sleeper, sleep(Ending.startOfTurnOf(EARLY)));
        skirmish.effects().turnStarts(later);
        assertThat(skirmish.turnOf(later, SPEED).wakingGivesATurn(sleeper)).isFalse();
        skirmish.effects().apply(sleeper, sleep(Ending.startOfTurnOf(LATER)));
        assertThat(skirmish.turnOf(later, SPEED).wakingGivesATurn(sleeper)).isTrue();
        // One who has no turn in this fight ends nothing.
        skirmish.effects().apply(sleeper, sleep(Ending.startOfTurnOf("nobody")));
        assertThat(skirmish.turnOf(later, SPEED).wakingGivesATurn(sleeper)).isTrue();
    }

    /** It is the helper's turn: the one between them comes before the sleeper, the others do not, and the helper's next is the last. */
    @ParameterizedTest
    @CsvSource({"between, true", "later, false", "early, false", "helper, false", "sleeper, false"})
    void whoseNextTurnComesFirst(String other, boolean before) {
        Combatant c = Stream.of(helper, sleeper, early, between, later).filter(one -> one.id().equals(other)).findFirst().orElseThrow();
        assertThat(skirmish.turnOf(helper, SPEED).actsBefore(c, sleeper)).isEqualTo(before);
        assertThat(skirmish.turnOf(helper, SPEED).actsBefore(sleeper, c)).isEqualTo(!before && c != sleeper);
    }

    /** Whatever else holds it takes the turn all the same, unless that is over by then. */
    @Test
    void whatWakingDoesNotEndMustBeOverToo() {
        before(sleep(Ending.OPEN));
        before(EffectSpec.of(WIZARD, "Stun", Ending.startOfTurnOf(LATER), Condition.STUNNED));
        assertThat(wakingHelps()).isFalse();
        before(EffectSpec.of(WIZARD, "Stun", Ending.startOfTurnOf(BETWEEN), Condition.STUNNED));
        assertThat(wakingHelps()).isTrue();
        // Nor does something that leaves it its turn matter.
        before(EffectSpec.of(WIZARD, "Venom", Ending.OPEN, Condition.POISONED));
        assertThat(wakingHelps()).isTrue();
    }

    /** Damage at the start of its turn wakes it in time; not damage it is immune to, nor Hit Points it only loses. */
    @ParameterizedTest
    @CsvSource({"poison, false", "cold, true", ", true"})
    void damageAtTheStartOfItsTurnWakesItAnyway(String type, boolean helps) {
        before(sleep(Ending.OPEN));
        DamageType hurts = type == null ? null : DamageType.fromCode(type);
        before(EffectSpec.of(WIZARD, "Spores", Ending.OPEN).limiting(Limits.NONE.withOngoing(new Limits.Ongoing(Dice.of(1, 6), hurts, null))));
        assertThat(wakingHelps()).isEqualTo(helps);
    }

    /** That damage does not free it of what only waking ends, and is no damage when the poison is over by then. */
    @Test
    void damageHelpsOnlyAgainstWhatItEndsAndOnlyWhenItComes() {
        EffectSpec spores = EffectSpec.of(WIZARD, "Spores", Ending.OPEN)
                .limiting(Limits.NONE.withOngoing(new Limits.Ongoing(Dice.of(1, 6), DamageType.POISON, null)));
        before(EffectSpec.of(WIZARD, "Trance", Ending.OPEN, Condition.INCAPACITATED).limiting(Limits.NONE.endingOn(Limits.EndedBy.WAKING)));
        before(spores);
        assertThat(wakingHelps()).isTrue();
        skirmish.effects().end(sleeper, effect -> true, ConditionChange.ENDED);

        before(sleep(Ending.OPEN));
        before(EffectSpec.of(WIZARD, "Spores", Ending.startOfTurnOf(BETWEEN)).limiting(spores.limits()));
        assertThat(wakingHelps()).isTrue();
    }
}
