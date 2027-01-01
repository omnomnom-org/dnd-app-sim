package org.omnomnom.dnd.sim.domain.combat;

import java.util.Collection;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import org.omnomnom.dnd.sim.domain.core.Condition;

/**
 * What one use of one ability of one creature puts on another: some conditions, some limits on what it can do, or
 * both, and when all of it ends. (Or on itself, and more Armor Class: Shield.) "It has the Grappled condition (escape DC 17), and it has the Restrained condition
 * until the grapple ends" is one effect with two conditions; a bite that slows is one with none.
 *
 * <p>A creature has a condition while some effect on it grants it ({@link StatusEffects}). Effects of different
 * creatures, or of different abilities, stand side by side. Not in the seed; the 2024 rules as remembered: "If multiple
 * effects impose the same condition on you, each instance of the condition has its own duration, but the condition's
 * effects don't get worse."
 *
 * @param source the id of the creature that caused it; the creature's own id for what it brought on itself
 * @param name the attack, action, spell or feature that caused it, by the name its creature knows it by
 * @param conditions the conditions it grants, in the order of {@link Condition}; may be empty
 * @param ending when it ends if nothing else ends it before
 * @param repeatSave a save its bearer repeats at the end of each of its turns; null for none
 * @param limits what else it does to its bearer
 * @param concentrationOwner the id of the caster whose concentration holds it; null for none
 * @param acBonus what it adds to its bearer's Armor Class (Shield: 5); 0 for nothing
 */
public record EffectSpec(
        String source,
        String name,
        Set<Condition> conditions,
        Ending ending,
        RepeatSave repeatSave,
        Limits limits,
        String concentrationOwner,
        int acBonus) {

    public EffectSpec {
        Objects.requireNonNull(source, "an effect needs the creature that caused it");
        Objects.requireNonNull(name, "an effect needs the name of what caused it");
        Objects.requireNonNull(ending, "an effect needs an ending");
        Objects.requireNonNull(limits, "an effect without limits has Limits.NONE");
        conditions = inOrder(conditions);
        if (limits.nextAttack() != Limits.NextAttack.NOTHING && !conditions.isEmpty()) {
            throw new IllegalArgumentException("what waits for the next attack roll is an effect of its own: the roll uses it up");
        }
    }

    /** An effect that only grants conditions and that no save, no concentration and nothing else but its ending ends. */
    public static EffectSpec of(String source, String name, Ending ending, Condition... conditions) {
        return new EffectSpec(source, name, inOrder(List.of(conditions)), ending, null, Limits.NONE, null, 0);
    }

    /** A condition that a creature simply has, by nobody's doing but its own, until it is taken away. */
    static EffectSpec own(String creature, Condition condition) {
        return of(creature, condition.code(), Ending.OPEN, condition);
    }

    /** The same effect with a save that its bearer repeats at the end of each of its turns. */
    public EffectSpec repeating(RepeatSave save) {
        return new EffectSpec(source, name, conditions, ending, save, limits, concentrationOwner, acBonus);
    }

    /** The same effect with these limits. */
    public EffectSpec limiting(Limits v) {
        return new EffectSpec(source, name, conditions, ending, repeatSave, v, concentrationOwner, acBonus);
    }

    /** The same effect, with so much more Armor Class. */
    public EffectSpec withAcBonus(int v) {
        return new EffectSpec(source, name, conditions, ending, repeatSave, limits, concentrationOwner, v);
    }

    /** The same effect, held by the concentration of that caster; null for nobody's. */
    public EffectSpec heldBy(String casterId) {
        return new EffectSpec(source, name, conditions, ending, repeatSave, limits, casterId, acBonus);
    }

    /**
     * The same effect, brought by a spell: a save it repeats is one against magic.
     *
     * @param casterId the caster whose concentration holds it, in all its stages; null for nobody's
     */
    EffectSpec ofSpell(String casterId) {
        return repeating(repeatSave == null ? null : repeatSave.ofSpell(casterId)).heldBy(casterId);
    }

    /**
     * Whether all that it does is to give whoever caused it Advantage on its own next attack roll against the bearer (Studied
     * Attacks, Vex): an edge of that creature's, and nothing that hinders the bearer.
     */
    boolean onlyFavoursItsSource() {
        return limits.nextAttack() == Limits.NextAttack.FROM_ITS_SOURCE_WITH_ADVANTAGE;
    }

    /** What its bearer has of it. */
    Burden burden() {
        return new Burden(conditions, limits);
    }

    /**
     * What a creature that is immune to these conditions takes of the effect ({@link Burden#against}); empty for nothing. A grip is
     * nothing to a creature that cannot be Grappled, and the hold of a spell nothing to one that cannot be Restrained: all either does
     * lasts only as long as the hold.
     */
    Optional<EffectSpec> against(Predicate<Condition> immune) {
        Limits.Hold hold = limits.hold();
        if (hold != null && immune.test(hold.bySpell() ? Condition.RESTRAINED : Condition.GRAPPLED)) {
            return Optional.empty();
        }
        return burden().against(immune).map(left -> left.conditions().equals(conditions)
                ? this
                : new EffectSpec(source, name, left.conditions(), ending, repeatSave, limits, concentrationOwner, acBonus));
    }

    /** Whether {@code other} is this effect come again: the same creature did the same thing with the same ability. */
    boolean isTheSameAs(EffectSpec other) {
        return source.equals(other.source) && name.equals(other.name) && conditions.equals(other.conditions)
                && limits.equals(other.limits) && acBonus == other.acBonus;
    }

    /** Whether it grants the condition. */
    boolean grants(Condition c) {
        return conditions.contains(c);
    }

    private static Set<Condition> copy(Collection<Condition> conditions) {
        return conditions.isEmpty() ? EnumSet.noneOf(Condition.class) : EnumSet.copyOf(conditions);
    }

    /** The conditions in the order of the enum: what is logged about an effect must not depend on a hash. */
    private static Set<Condition> inOrder(Collection<Condition> conditions) {
        return Collections.unmodifiableSet(copy(conditions));
    }
}
