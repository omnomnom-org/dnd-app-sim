package org.omnomnom.dnd.sim.domain.combat;

import java.util.Collections;
import java.util.EnumSet;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.Condition;

/**
 * What a monster's hit, or a failed save against one of its actions, does beyond damage, as its stat block has it: an
 * {@link EffectSpec} still without the two creatures it comes to stand between.
 *
 * @param conditions the conditions it gives; may be empty
 * @param until when it ends if nothing else ends it before
 * @param repeatSave the save its bearer repeats at the end of each of its turns; null for none
 * @param limits what else it does to its bearer
 * @param save the saving throw a hit asks for before it does this; null when the hit alone does it, and always for a
 *     save action, whose own saving throw has decided
 * @param onAttacker it comes to the attacker itself, not to the creature it hit
 * @param then the second stage of an effect that has two: what takes the place of this when its bearer, at the end of its next
 *     turn, fails {@code repeatSave}, which it then repeats that once; null for none
 * @param charge the walk that a hit has to follow on to do this; null when it does it every time, and always for a save action
 * @param move how it moves the creature, before anything else that it does; null when it leaves it where it is
 */
public record Rider(
        Set<Condition> conditions, Until until, RepeatSave repeatSave, Limits limits, Save save, boolean onAttacker, Rider then,
        AfterCharge charge, ForcedMove move) {

    /** The rounds of the minute that a stat block says an effect lasts. */
    private static final int ROUNDS_OF_A_MINUTE = 10;

    /** When a stat block says an effect ends, told of the monster (the source) and its victim (the target). */
    public enum Until {
        START_OF_SOURCE_TURN,
        END_OF_SOURCE_TURN,
        START_OF_TARGET_TURN,
        END_OF_TARGET_TURN,
        END_OF_THIS_TURN,
        MINUTE,
        /** Until something ends it: an escape, a repeated save, standing up; or ten minutes and more. */
        OPEN
    }

    /** The saving throw a hit asks for. */
    public record Save(Ability ability, int dc) {}

    public Rider {
        Objects.requireNonNull(until, "a rider needs to say when it ends");
        Objects.requireNonNull(limits, "a rider without limits has Limits.NONE");
        Set<Condition> inOrder = EnumSet.noneOf(Condition.class);
        inOrder.addAll(conditions);
        conditions = Collections.unmodifiableSet(inOrder);
        if (move == null && conditions.isEmpty() && !limits.doSomething()) {
            throw new IllegalArgumentException("a rider that gives no condition, limits nothing and moves nobody does nothing");
        }
        if (then != null && (repeatSave == null || then.then != null)) {
            throw new IllegalArgumentException("a second stage follows on a save that the first one has, and is the last");
        }
    }

    /** What does all it does at once. */
    public Rider(Set<Condition> conditions, Until until, RepeatSave repeatSave, Limits limits, Save save, boolean onAttacker) {
        this(conditions, until, repeatSave, limits, save, onAttacker, null, null, null);
    }

    /** A push or a pull and nothing else. */
    public static Rider of(ForcedMove move) {
        return new Rider(Set.of(), Until.OPEN, null, Limits.NONE, null, false, null, null, move);
    }

    /** One condition and nothing else. */
    public static Rider of(Condition condition, Until until) {
        return new Rider(Set.of(condition), until, null, Limits.NONE, null, false);
    }

    /** The same, when the creature hit fails this save. */
    public Rider after(Save v) {
        return new Rider(conditions, until, repeatSave, limits, v, onAttacker, then, charge, move);
    }

    /** The same, as the first of two stages: the save it has is made once, and a failure brings {@code second}. */
    public Rider followedBy(Rider second) {
        return new Rider(conditions, until, repeatSave, limits, save, onAttacker, second, charge, move);
    }

    /** The same, when the hit follows on this charge. */
    public Rider when(AfterCharge v) {
        return new Rider(conditions, until, repeatSave, limits, save, onAttacker, then, v, move);
    }

    /** The same, once it has moved the creature. */
    public Rider moving(ForcedMove v) {
        return new Rider(conditions, until, repeatSave, limits, save, onAttacker, then, charge, v);
    }

    /** Whether anything of it stays with the creature: a condition or a limit. A push or a pull alone is over at once. */
    boolean leavesAnEffect() {
        return !conditions.isEmpty() || limits.doSomething();
    }

    /**
     * The effect it is on one creature.
     *
     * @param source the monster
     * @param name the attack or action it comes with
     * @param bearer the creature it lands on
     */
    EffectSpec effect(Combatant source, String name, Combatant bearer) {
        Ending ending = switch (until) {
            case START_OF_SOURCE_TURN -> Ending.startOfTurnOf(source.id());
            case END_OF_SOURCE_TURN -> Ending.endOfTurnOf(source.id());
            case START_OF_TARGET_TURN -> Ending.startOfTurnOf(bearer.id());
            case END_OF_TARGET_TURN -> Ending.endOfTurnOf(bearer.id());
            case END_OF_THIS_TURN -> Ending.END_OF_THIS_TURN;
            case MINUTE -> new Ending.Rounds(ROUNDS_OF_A_MINUTE);
            case OPEN -> Ending.OPEN;
        };
        RepeatSave again = then == null
                ? repeatSave
                : RepeatSave.onceOr(repeatSave.ability(), repeatSave.dc(), then.effect(source, name, bearer));
        return new EffectSpec(source.id(), name, conditions, ending, again, limits, null, 0);
    }

    /** What of it stays with its bearer. How it moves the creature is no part of that, nor is its second stage. */
    Burden burden() {
        return new Burden(conditions, limits);
    }

    /**
     * What of it is left for {@code creature} by the time it has a turn: not the conditions that it is immune to now, nor those that it
     * will be immune to then before they cost it anything ({@link Combatant#isImmuneOnItsTurnTo}). Empty when that is nothing.
     */
    public Optional<Rider> feltOnTheTurnOf(Combatant creature) {
        return burden().against(creature::isImmuneOnItsTurnTo).map(left -> left.conditions().equals(conditions)
                ? this
                : new Rider(left.conditions(), until, repeatSave, limits, save, onAttacker, then, charge, move));
    }

    /** Whether {@code creature} is rid of all of it at the end of its next turn: it takes the condition off itself (Self-Restoration). */
    public boolean isTakenOffBy(Combatant creature) {
        return creature.features().stream().flatMap(f -> f.removesOneAfterItsTurn().stream()).anyMatch(c -> burden().against(c::equals).isEmpty());
    }

    /**
     * Whether it gives conditions, or makes a creature do something on its turns, and none of it is new to {@code creature}, which
     * has it already or is immune to it.
     */
    public boolean isNothingNewTo(Combatant creature) {
        Limits.Compulsion compulsion = limits.compulsion();
        if (conditions.isEmpty() && compulsion == Limits.Compulsion.NONE) {
            return false;
        }
        boolean immune = burden().against(creature::isImmuneTo).isEmpty();
        boolean compelled = compulsion == Limits.Compulsion.NONE || !creature.effects().compelling(compulsion).isEmpty();
        return immune || compelled && conditions.stream().allMatch(c -> creature.isImmuneTo(c) || creature.hasCondition(c));
    }
}
