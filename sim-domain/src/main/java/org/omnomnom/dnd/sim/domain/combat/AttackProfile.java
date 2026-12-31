package org.omnomnom.dnd.sim.domain.combat;

import java.util.List;
import java.util.Objects;
import java.util.Set;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.rng.Rng;

/**
 * A weapon or natural attack a creature can make. Optional fields are {@code null} when absent, matching the
 * TypeScript optional properties; use the {@code *OrDefault} accessors where the engine applies a default.
 *
 * @param reachFt reach in feet for a melee attack (default 5)
 * @param rangeFt normal range in feet for a ranged attack
 * @param rangeLongFt long range in feet (beyond {@code rangeFt}, attacks have disadvantage)
 * @param extraDamage damage riders of other types applied on a hit
 * @param critRange lowest die face that crits (default 20)
 * @param finesse a Finesse weapon (matters for Sneak Attack eligibility)
 * @param onHit what a hit does beyond damage, in the stat block's order; empty for a hero's weapons
 * @param advantageWhen when the attack rolls with Advantage by its own text; null for one that never does
 * @param conditionalDamage damage that a hit deals only at certain times, in the stat block's order. The averages of
 *     the attack do not count it; what a turn is worth does, as far as it is known beforehand ({@link DamageOnTop})
 * @param wielding how the creature has the weapon, where the text of its features asks for that; null for an attack that is
 *     part of the creature, as a stat block's are taken to be
 * @param casting the attack is a spell of that name that the creature casts; null for a weapon or a natural attack
 */
public record AttackProfile(
        String name,
        AttackKind kind,
        Integer reachFt,
        Integer rangeFt,
        Integer rangeLongFt,
        int attackBonus,
        Dice damage,
        DamageType damageType,
        List<ExtraDamage> extraDamage,
        Integer critRange,
        boolean finesse,
        List<Rider> onHit,
        AttackWhen advantageWhen,
        List<Conditional> conditionalDamage,
        Wielding wielding,
        Casting casting) {

    public static final int DEFAULT_REACH_FT = 5;
    public static final int DEFAULT_CRIT_RANGE = 20;

    public AttackProfile {
        extraDamage = extraDamage == null ? List.of() : List.copyOf(extraDamage);
        onHit = List.copyOf(onHit);
        conditionalDamage = List.copyOf(conditionalDamage);
        if (advantageWhen == AttackWhen.ADVANTAGE) {
            throw new IllegalArgumentException("an attack cannot have Advantage when it has Advantage: " + name);
        }
        if (casting != null && (kind != AttackKind.RANGED || rangeFt == null)) {
            throw new IllegalArgumentException("a spell attack is a ranged attack with a range: " + name);
        }
    }

    /**
     * Damage that a hit deals only at certain times.
     *
     * @param instead it takes the place of the attack's own damage ("or 13 (2d12) if"); false when it comes on top ("plus")
     */
    public record Conditional(ExtraDamage damage, HitWhen when, boolean instead) {}

    /**
     * How a creature has the weapon that it attacks with.
     *
     * @param ability the ability the attack and damage rolls use
     * @param orElse the type that the creature may give the attack's own damage in place of the attack's ("it can deal your choice of
     *     Force damage or its normal damage type"); null for a weapon that has no choice
     * @param magicBonus what the magic of the weapon adds to the attack roll and to the damage, which both of them already
     *     count; 0 for a weapon that is not magic
     * @param mastery the mastery property of the weapon that the creature can use; null for none
     * @param anyOf the properties that the creature may use in the place of that one, for one attack; empty for no choice
     */
    public record Wielding(Ability ability, Hold hold, DamageType orElse, Integer magicBonus, Mastery mastery, Set<Mastery> anyOf) {

        public Wielding {
            // Kept as nothing where it is nothing, so that the golden sheets of plain weapons do not change.
            magicBonus = magicBonus == null || magicBonus == 0 ? null : magicBonus;
            anyOf = anyOf == null ? Set.of() : Set.copyOf(anyOf);
        }

        /** A weapon whose mastery property the creature cannot use. */
        public Wielding(Ability ability, Hold hold, DamageType orElse, Integer magicBonus) {
            this(ability, hold, orElse, magicBonus, null, Set.of());
        }

        public Wielding(Ability ability, Hold hold) {
            this(ability, hold, null, null);
        }

        public Wielding(Ability ability, Hold hold, DamageType orElse) {
            this(ability, hold, orElse, null);
        }

        @Override
        public Integer magicBonus() {
            return magicBonus == null ? 0 : magicBonus;
        }
    }

    /** Where a weapon is between the attacks made with it. */
    public enum Hold {
        /** In hand: the creature's main weapon, which it is taken to hold on everybody else's turn. */
        IN_HAND,
        /** Carried: drawn for an attack on the creature's own turn, and not in hand on anybody else's. */
        STOWED,
        /** A Melee weapon that is thrown. The attack is a ranged attack, and the weapon stays a Melee weapon. */
        THROWN
    }

    /**
     * What an attack is when it is a spell: every one of them in the seed is a ranged spell attack.
     *
     * @param rolls how many attack rolls one cast makes ("You hurl three fiery rays"). Each hits, crits and hurts on its own
     * @param halfOnMiss a roll that misses deals half of the attack's own damage, and does nothing else
     * @param burst what the target and those near it save against after the attack, hit or miss ("the shard then explodes"), aimed
     *     at the target's cell; null for none
     */
    public record Casting(SpellMark mark, int rolls, boolean halfOnMiss, SaveAction burst) {

        public Casting {
            Objects.requireNonNull(mark, "a spell attack is marked as a spell");
            if (mark.concentration()) {
                throw new IllegalArgumentException("no spell attack of a stat block needs concentration");
            }
            if (rolls < 1) {
                throw new IllegalArgumentException("a spell attack makes at least one attack roll, got " + rolls);
            }
            if (burst != null && burst.spell() == null) {
                throw new IllegalArgumentException("what a spell attack bursts into is a part of the spell");
            }
        }

        /** A spell that makes so many attack rolls and does nothing on a miss. */
        public Casting(SpellMark mark, int rolls) {
            this(mark, rolls, false, null);
        }
    }

    /** The mastery property that the creature can use with this attack; null for none. */
    Mastery mastery() {
        return wielding == null ? null : wielding.mastery();
    }

    /** This attack with {@code property} in the place of the weapon's own mastery property. */
    AttackProfile withMastery(Mastery property) {
        Wielding other = new Wielding(wielding.ability(), wielding.hold(), wielding.orElse(), wielding.magicBonus(), property,
                wielding.anyOf());
        return with(damage, other);
    }

    /** This attack with so much less added to its damage. */
    AttackProfile lessDamage(int less) {
        return with(Dice.of(damage.count(), damage.sides(), damage.bonus() - less), wielding);
    }

    private AttackProfile with(Dice otherDamage, Wielding otherWielding) {
        return new AttackProfile(name, kind, reachFt, rangeFt, rangeLongFt, attackBonus, otherDamage, damageType, extraDamage,
                critRange, finesse, onHit, advantageWhen, conditionalDamage, otherWielding, casting);
    }

    /** Whether the attack is a spell that the creature casts. */
    public boolean isASpell() {
        return casting != null;
    }

    /** Whether it is a spell that does half of its damage to a target that it misses. */
    boolean hurtsOnAMiss() {
        return isASpell() && casting.halfOnMiss();
    }

    /** The type of the attack's own damage to {@code target}: the attack's, or the other that the creature may choose if that does more to it. */
    DamageType typeAgainst(Combatant target) {
        DamageType other = wielding == null ? null : wielding.orElse();
        return other != null && goesThrough(other, target) > goesThrough(damageType, target) ? other : damageType;
    }

    /** What is left of a few points of that type; of what the target absorbs less than nothing. */
    private static int goesThrough(DamageType type, Combatant target) {
        return target.absorbs(type) ? -1 : DamageMitigation.applyResponse(2, target.damageResponseFor(type));
    }

    /** One roll of its damage, as it comes at a target that it does not hit. */
    Damage rollDamage(Rng stream) {
        return Damage.of(damageType, damage.roll(stream));
    }

    /** How many attack rolls the attack makes: one, unless it is a spell that makes more. */
    int rolls() {
        return casting == null ? 1 : casting.rolls();
    }

    /** Whether the attack uses Strength. One that does not say what it uses does when it is a melee attack. */
    public boolean usesStrength() {
        return wielding == null ? kind == AttackKind.MELEE : wielding.ability() == Ability.STR;
    }

    /** Whether the weapon is a Melee weapon, in hand or thrown: a bow is not, and a javelin that is thrown is. */
    public boolean isMeleeWeapon() {
        return kind == AttackKind.MELEE || wielding != null && wielding.hold() == Hold.THROWN;
    }

    /** Whether the creature has the weapon in hand when it is not its turn, and so can strike with it as a Reaction. */
    public boolean isInHand() {
        return wielding == null || wielding.hold() == Hold.IN_HAND;
    }

    public int reachFtOrDefault() {
        return reachFt != null ? reachFt : DEFAULT_REACH_FT;
    }

    public int critRangeOrDefault() {
        return critRange != null ? critRange : DEFAULT_CRIT_RANGE;
    }

    /** What the magic of the weapon adds to the attack roll and to the damage; 0 for one that is not magic. */
    public int magicBonus() {
        return wielding == null ? 0 : wielding.magicBonus();
    }

    /**
     * Average damage of one hit, counting the extra-damage riders and what a spell that hit still does later; of a hit with every
     * roll of a spell that makes several.
     */
    public double averageDamage() {
        double avg = damage.mean();
        for (ExtraDamage e : extraDamage) {
            avg += e.damage().mean();
        }
        if (later() != null) {
            avg += later().damage().mean();
        }
        return avg * rolls();
    }

    /** The same against {@code target}: a component of a type that cannot hurt it counts nothing. */
    public double averageDamageTo(Combatant target) {
        double avg = target.isUnhurtBy(typeAgainst(target)) ? 0 : damage.mean();
        for (ExtraDamage e : extraDamage) {
            avg += averageTo(target, e);
        }
        if (later() != null) {
            avg += averageTo(target, later());
        }
        return avg * rolls();
    }

    /** What the attack does to {@code target} on average when it misses: nothing, unless it is a spell that says so. */
    public double averageOnAMissTo(Combatant target) {
        return hurtsOnAMiss() && !target.isUnhurtBy(damageType) ? damage.mean() / 2 * rolls() : 0;
    }

    private static double averageTo(Combatant target, ExtraDamage component) {
        return target.isUnhurtBy(component.type()) ? 0 : component.damage().mean();
    }

    /** What a spell that hit does at the end of the target's next turn; null for an attack that is over at once. */
    private ExtraDamage later() {
        return casting == null ? null : casting.mark().later();
    }

    public static Builder builder(String name, AttackKind kind, int attackBonus, Dice damage, DamageType damageType) {
        return new Builder(name, kind, attackBonus, damage, damageType);
    }

    public static final class Builder {
        private final String name;
        private final AttackKind kind;
        private final int attackBonus;
        private final Dice damage;
        private final DamageType damageType;
        private Integer reachFt;
        private Integer rangeFt;
        private Integer rangeLongFt;
        private List<ExtraDamage> extraDamage = List.of();
        private Integer critRange;
        private boolean finesse;
        private List<Rider> onHit = List.of();
        private AttackWhen advantageWhen;
        private List<Conditional> conditionalDamage = List.of();
        private Wielding wielding;
        private Casting casting;

        private Builder(String name, AttackKind kind, int attackBonus, Dice damage, DamageType damageType) {
            this.name = name;
            this.kind = kind;
            this.attackBonus = attackBonus;
            this.damage = damage;
            this.damageType = damageType;
        }

        public Builder reachFt(int v) {
            this.reachFt = v;
            return this;
        }

        public Builder rangeFt(int v) {
            this.rangeFt = v;
            return this;
        }

        public Builder rangeLongFt(int v) {
            this.rangeLongFt = v;
            return this;
        }

        public Builder extraDamage(List<ExtraDamage> v) {
            this.extraDamage = v;
            return this;
        }

        public Builder critRange(int v) {
            this.critRange = v;
            return this;
        }

        public Builder finesse(boolean v) {
            this.finesse = v;
            return this;
        }

        public Builder onHit(Rider... v) {
            this.onHit = List.of(v);
            return this;
        }

        public Builder advantageWhen(AttackWhen v) {
            this.advantageWhen = v;
            return this;
        }

        public Builder conditionalDamage(List<Conditional> v) {
            this.conditionalDamage = v;
            return this;
        }

        public Builder wielding(Ability ability, Hold hold) {
            this.wielding = new Wielding(ability, hold);
            return this;
        }

        public Builder wielding(Wielding v) {
            this.wielding = v;
            return this;
        }

        public Builder casting(Casting v) {
            this.casting = v;
            return this;
        }

        public AttackProfile build() {
            return new AttackProfile(
                    name, kind, reachFt, rangeFt, rangeLongFt, attackBonus, damage, damageType, extraDamage,
                    critRange, finesse, onHit, advantageWhen, conditionalDamage, wielding, casting);
        }
    }
}
