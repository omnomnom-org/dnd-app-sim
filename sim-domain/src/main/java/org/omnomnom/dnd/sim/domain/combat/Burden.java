package org.omnomnom.dnd.sim.domain.combat;

import java.util.Collections;
import java.util.EnumSet;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import org.omnomnom.dnd.sim.domain.core.Condition;

/**
 * What an effect is to whoever bears it: the conditions it gives and the limits it sets. A hit or a failed save brings one
 * ({@link Rider}), and an effect in force is one ({@link EffectSpec}), so both are weighed, and met by an immunity, the same way.
 */
record Burden(Set<Condition> conditions, Limits limits) {

    /** The conditions that cost a creature half its movement, or nothing. */
    private static final Set<Condition> HALF_A_WALK_OR_LESS = Collections.unmodifiableSet(EnumSet.of(Condition.PRONE, Condition.DEAFENED));

    /** The conditions of the mind, which Countercharm is about. */
    private static final Set<Condition> CHARM_AND_FEAR = Collections.unmodifiableSet(EnumSet.of(Condition.CHARMED, Condition.FRIGHTENED));

    /**
     * What is left of it for a creature that is immune to these conditions: all of it but those, or nothing when it gives no other, or
     * when the rest hangs on one of them ({@link Limits#hangsOn}). What else an effect with conditions does, it does by its text to a
     * creature that has them ("While Poisoned, the target can't regain Hit Points").
     */
    Optional<Burden> against(Predicate<Condition> immune) {
        if (limits.hangsOn() != null && immune.test(limits.hangsOn())) {
            return Optional.empty();
        }
        if (conditions.stream().noneMatch(immune)) {
            return Optional.of(this);
        }
        Set<Condition> left = EnumSet.noneOf(Condition.class);
        conditions.stream().filter(immune.negate()).forEach(left::add);
        return left.isEmpty() ? Optional.empty() : Optional.of(new Burden(left, limits));
    }

    /** Whether it does more to its bearer than spoil or favour one attack roll: it gives a condition or limits its turns. */
    boolean weighsMoreThanARoll() {
        return !conditions.isEmpty() || limits.limitTurns();
    }

    /**
     * Whether it takes more from its bearer than half a walk. Who is knocked Prone gets up for that much; a Speed that is halved for a
     * turn, or less by a few feet, is no more; and whoever is Deafened loses nothing here.
     */
    boolean takesMoreThanHalfAWalk() {
        return !HALF_A_WALK_OR_LESS.containsAll(conditions) || limits.limitMoreThanTheWalk();
    }

    /** Whether the condition is Charmed or Frightened; no condition is neither. */
    static boolean isOfTheMind(Condition condition) {
        return CHARM_AND_FEAR.contains(condition);
    }

    /** Whether it makes its bearer Charmed or Frightened. */
    boolean charmsOrFrightens() {
        return !Collections.disjoint(conditions, CHARM_AND_FEAR);
    }
}
