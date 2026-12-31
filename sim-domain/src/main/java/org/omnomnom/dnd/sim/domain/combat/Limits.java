package org.omnomnom.dnd.sim.domain.combat;

import java.util.Collections;
import java.util.EnumSet;
import java.util.Objects;
import java.util.Set;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.dice.Dice;

/**
 * What an effect does to its bearer beside the conditions it grants, and what ties it to its bearer.
 *
 * @param speed what it does to the bearer's Speed
 * @param noReactions the bearer cannot take Reactions
 * @param noHealing the bearer cannot regain Hit Points
 * @param actionOrBonus on its turn the bearer can take its action or a Bonus Action, not both
 * @param nextAttack what it brings to one attack roll still to come, which uses it up
 * @param endedBy what ends it early
 * @param hold the grip it is; null for an effect that is no hold
 * @param ongoing what it costs the bearer at the start of each of its turns; null for nothing
 * @param compulsion what it makes the bearer do on its turns
 * @param penalties what it takes off the bearer's Armor Class and its rolls
 * @param away the bearer is somewhere else for as long as it lasts ("transported to a harmless demiplane"): nobody and nothing of
 *     the fight reaches it, nor it them ({@link Combatant#isAway})
 * @param hangsOn the condition of the effect that carries the rest of it ("While Poisoned, the target has the Paralyzed condition"):
 *     a creature that is immune to that one, or is rid of it, has none of the others either; null when each stands by itself
 * @param noSpells the bearer cannot cast spells (Befuddlement)
 */
public record Limits(
        Speed speed,
        boolean noReactions,
        boolean noHealing,
        boolean actionOrBonus,
        NextAttack nextAttack,
        Set<EndedBy> endedBy,
        Hold hold,
        Ongoing ongoing,
        Compulsion compulsion,
        Penalties penalties,
        boolean away,
        Condition hangsOn,
        boolean noSpells) {

    public Limits {
        endedBy = Collections.unmodifiableSet(endedBy.isEmpty() ? EnumSet.noneOf(EndedBy.class) : EnumSet.copyOf(endedBy));
        boolean more = !speed.equals(Speed.UNCHANGED) || noReactions || noHealing || actionOrBonus || hold != null || ongoing != null
                || compulsion != Compulsion.NONE || !penalties.equals(Penalties.NONE) || away || noSpells;
        if (more && nextAttack != NextAttack.NOTHING) {
            throw new IllegalArgumentException("what waits for the next attack roll is an effect of its own: the roll uses it up");
        }
    }

    /** No limit at all. */
    public static final Limits NONE = new Limits(Speed.UNCHANGED, false, false, false, NextAttack.NOTHING, Set.of(), null, null, Compulsion.NONE,
            Penalties.NONE, false, null, false);

    /** What ends an effect before its time, beside the save its bearer repeats. */
    public enum EndedBy {
        /** Any damage to its bearer. */
        DAMAGE,
        /** An ally within 5 feet of its bearer who takes an action to wake it. */
        WAKING,
        /** A spell that restores Hit Points to its bearer. */
        HEALING,
        /**
         * What its bearer does itself. The seed, Invisibility: "The spell ends early immediately after the target makes an attack roll,
         * deals damage, or casts a spell." The spells of a hero do not ask for it: nothing gives a hero such an effect.
         */
        OWN_DEED
    }

    /** What an effect makes its bearer do on its turns, in the place of what it would. */
    public enum Compulsion {
        NONE,
        /**
         * On its next turn it falls Prone and the turn is over: it takes no action and no Bonus Action and does not move. It keeps its
         * Reaction. (The seed, Command: "Grovel. The target has the Prone condition and then ends its turn.") The effect lasts
         * to the end of that turn.
         */
        GROVEL,
        /**
         * It runs from whoever caused the effect (the seed, Fear: "A Frightened creature takes the Dash action and moves away from
         * you by the safest route on each of its turns unless there is nowhere to move").
         */
        FLIGHT
    }

    /** What an effect does to its bearer's Speed. */
    public sealed interface Speed {

        Speed UNCHANGED = new Unchanged();
        Speed ZERO = new Zero();
        Speed HALVED = new Halved();

        /** See {@link #UNCHANGED}. */
        record Unchanged() implements Speed {}

        /** The Speed is 0 and nothing raises it. */
        record Zero() implements Speed {}

        /** The Speed is halved, rounded down to a whole cell; two such effects halve it once. */
        record Halved() implements Speed {}

        /**
         * The Speed is lower by so many feet; the effects of several creatures add up.
         *
         * @param ft how much lower; more than 0
         */
        record Slower(int ft) implements Speed {}
    }

    /**
     * What an effect brings to one attack roll still to come. The roll uses the effect up, hit or miss; so an effect
     * that has this does nothing else.
     */
    public enum NextAttack {
        NOTHING,
        /** Advantage on the next attack roll the bearer makes, of any kind. */
        OWN_WITH_ADVANTAGE,
        /** Disadvantage on the next attack roll the bearer makes, of any kind. */
        OWN_WITH_DISADVANTAGE,
        /** Advantage on the next attack roll anybody makes against the bearer. */
        AGAINST_IT_WITH_ADVANTAGE,
        /** Advantage on the next attack roll that whoever caused the effect makes against the bearer (Studied Attacks). */
        FROM_ITS_SOURCE_WITH_ADVANTAGE
    }

    /**
     * The grip of an effect that holds its bearer ("the Grappled condition (escape DC 14)"). It breaks when the holder
     * is dead or Incapacitated, when the two are farther apart than its reach, when the bearer drops to 0 Hit Points or
     * escapes.
     *
     * <p>The hold of a spell (Ensnaring Strike, Entangle) is no creature's grip: the bearer is Restrained, not Grappled, and how far
     * off the caster is and whether it can act make no difference. It ends with the concentration that holds it or with an escape,
     * which is a Strength check, and immunity to being Restrained keeps it off.
     *
     * @param escapeDc what a check to escape must reach
     * @param escapeAtDisadvantage that check has Disadvantage by the effect's own words
     * @param reachFt how far apart the two can be: the reach of the attack, or the range of the action, that holds
     * @param limbs how many creatures the same attack or action of one creature can hold at a time
     * @param sparedFrom the name of an attack the holder cannot aim at the creature it holds this way; null for none
     * @param bySpell a spell holds, not the body of the source
     */
    public record Hold(int escapeDc, boolean escapeAtDisadvantage, int reachFt, int limbs, String sparedFrom, boolean bySpell) {

        /** A grip: what a creature holds with its own body. */
        public Hold(int escapeDc, boolean escapeAtDisadvantage, int reachFt, int limbs, String sparedFrom) {
            this(escapeDc, escapeAtDisadvantage, reachFt, limbs, sparedFrom, false);
        }

        /** The hold of a spell, escaped from against the caster's spell save DC. It has no reach and takes no limb. */
        public static Hold ofSpell(int escapeDc) {
            return new Hold(escapeDc, false, 0, Integer.MAX_VALUE, null, true);
        }
    }

    /**
     * What an effect costs its bearer at the start of each of its turns ("While Poisoned, the target takes 5 (1d10) Poison
     * damage at the start of each of its turns").
     *
     * @param dice how much
     * @param type the type of the damage; null when the bearer "loses" so many Hit Points, which is no damage: no
     *     resistance and no Temporary Hit Points stand before it
     * @param wound the name of a wound of which a creature has one at a time, whoever dealt it ("an infernal wound"): while it
     *     has one, no other such effect comes upon it; null for what is no such wound
     */
    public record Ongoing(Dice dice, DamageType type, String wound) {

        public Ongoing {
            Objects.requireNonNull(dice, "what an effect costs its bearer is rolled");
        }
    }

    /**
     * What an effect takes off its bearer's Armor Class and its rolls, for as long as it lasts.
     *
     * @param ac how much lower the Armor Class is; 0 for nothing
     * @param attacksAndChecks what is rolled and taken off each attack roll and each ability check, and off no saving throw
     *     ("the target rolls 1d6 whenever it makes an ability check or attack roll and subtracts the number rolled"); null for nothing
     * @param concentration its saving throws to keep its concentration have Disadvantage
     * @param strength its D20 Tests with Strength have Disadvantage: the saving throws, the checks, and the attack rolls of the
     *     attacks it makes with Strength
     * @param damage what is rolled and taken off each of its damage rolls, which comes to no less than 0; the one roll of a spell
     *     with an area pays it once. Null for nothing
     */
    public record Penalties(int ac, Dice attacksAndChecks, boolean concentration, boolean strength, Dice damage) {

        /** No penalty at all. */
        public static final Penalties NONE = new Penalties(0, null, false, false, null);

        public Penalties {
            if (ac < 0) {
                throw new IllegalArgumentException("a penalty to the Armor Class is given as how much lower it is, got " + ac);
            }
        }
    }

    public Limits withSpeed(Speed v) {
        return new Limits(v, noReactions, noHealing, actionOrBonus, nextAttack, endedBy, hold, ongoing, compulsion, penalties, away, hangsOn, noSpells);
    }

    public Limits withoutReactions() {
        return new Limits(speed, true, noHealing, actionOrBonus, nextAttack, endedBy, hold, ongoing, compulsion, penalties, away, hangsOn, noSpells);
    }

    public Limits withoutHealing() {
        return new Limits(speed, noReactions, true, actionOrBonus, nextAttack, endedBy, hold, ongoing, compulsion, penalties, away, hangsOn, noSpells);
    }

    public Limits withActionOrBonus() {
        return new Limits(speed, noReactions, noHealing, true, nextAttack, endedBy, hold, ongoing, compulsion, penalties, away, hangsOn, noSpells);
    }

    public Limits withNextAttack(NextAttack v) {
        return new Limits(speed, noReactions, noHealing, actionOrBonus, v, endedBy, hold, ongoing, compulsion, penalties, away, hangsOn, noSpells);
    }

    /** The same, ended by that as well. */
    public Limits endingOn(EndedBy v) {
        Set<EndedBy> all = EnumSet.of(v);
        all.addAll(endedBy);
        return new Limits(speed, noReactions, noHealing, actionOrBonus, nextAttack, all, hold, ongoing, compulsion, penalties, away, hangsOn, noSpells);
    }

    public Limits endingOnDamage() {
        return endingOn(EndedBy.DAMAGE);
    }

    public Limits withHold(Hold v) {
        return new Limits(speed, noReactions, noHealing, actionOrBonus, nextAttack, endedBy, v, ongoing, compulsion, penalties, away, hangsOn, noSpells);
    }

    /** The same, and this at the start of each of its bearer's turns. */
    public Limits withOngoing(Ongoing v) {
        return new Limits(speed, noReactions, noHealing, actionOrBonus, nextAttack, endedBy, hold, v, compulsion, penalties, away, hangsOn, noSpells);
    }

    /** The same, and this on its bearer's turns. */
    public Limits compelling(Compulsion v) {
        return new Limits(speed, noReactions, noHealing, actionOrBonus, nextAttack, endedBy, hold, ongoing, v, penalties, away, hangsOn, noSpells);
    }

    /** The same, and these penalties. */
    public Limits withPenalties(Penalties v) {
        return new Limits(speed, noReactions, noHealing, actionOrBonus, nextAttack, endedBy, hold, ongoing, compulsion, v, away, hangsOn, noSpells);
    }

    /** The same, and its bearer is out of the fight's reach. */
    public Limits sendingAway() {
        return new Limits(speed, noReactions, noHealing, actionOrBonus, nextAttack, endedBy, hold, ongoing, compulsion, penalties, true, hangsOn, noSpells);
    }

    /** The same, for an effect all of which goes when that one of its conditions does. */
    public Limits hangingOn(Condition v) {
        return new Limits(speed, noReactions, noHealing, actionOrBonus, nextAttack, endedBy, hold, ongoing, compulsion, penalties, away, v, noSpells);
    }

    /** The same, and its bearer casts no spell. */
    public Limits barringSpells() {
        return new Limits(speed, noReactions, noHealing, actionOrBonus, nextAttack, endedBy, hold, ongoing, compulsion, penalties, away, hangsOn, true);
    }

    /** Whether any damage to its bearer ends the effect. */
    public boolean endsOnDamage() {
        return endedBy.contains(EndedBy.DAMAGE);
    }

    /** Whether any of it does something to the bearer by itself. What ends an effect early does not. */
    public boolean doSomething() {
        return limitTurns() || ongoing != null || nextAttack != NextAttack.NOTHING || !penalties.equals(Penalties.NONE);
    }

    /**
     * Whether any of it limits what the bearer may do on its turns: its Speed, its action, its Reaction, its healing, a grip, that it
     * is elsewhere, its spells, or what it is made to do.
     * What waits for one attack roll does not, nor does what it takes at the start of its turns, nor what makes its rolls worse.
     */
    boolean limitTurns() {
        return limitMoreThanTheWalk() || !speed.equals(Speed.UNCHANGED);
    }

    /** The same but for a Speed that is only lower: whether the bearer cannot walk at all, or is limited in something else. */
    boolean limitMoreThanTheWalk() {
        return away || hold != null || noReactions || noHealing || actionOrBonus || compulsion != Compulsion.NONE || speed.equals(Speed.ZERO)
                || noSpells;
    }
}
