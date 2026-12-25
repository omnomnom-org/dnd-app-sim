package org.omnomnom.dnd.sim.domain.combat;

/**
 * What an effect does to its bearer beside the conditions it grants, and what ties it to its bearer.
 *
 * @param speed what it does to the bearer's Speed
 * @param noReactions the bearer cannot take Reactions
 * @param noHealing the bearer cannot regain Hit Points
 * @param actionOrBonus on its turn the bearer can take its action or a Bonus Action, not both
 * @param nextAttack what it brings to one attack roll still to come, which uses it up
 * @param endsOnDamage it ends when the bearer takes any damage
 * @param hold the grip it is; null for an effect that is no hold
 */
public record Limits(
        Speed speed,
        boolean noReactions,
        boolean noHealing,
        boolean actionOrBonus,
        NextAttack nextAttack,
        boolean endsOnDamage,
        Hold hold) {

    public Limits {
        if (nextAttack != NextAttack.NOTHING && (!speed.equals(Speed.UNCHANGED) || noReactions || noHealing || actionOrBonus || hold != null)) {
            throw new IllegalArgumentException("what waits for the next attack roll is an effect of its own: the roll uses it up");
        }
    }

    /** No limit at all. */
    public static final Limits NONE = new Limits(Speed.UNCHANGED, false, false, false, NextAttack.NOTHING, false, null);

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
        AGAINST_IT_WITH_ADVANTAGE
    }

    /**
     * The grip of an effect that holds its bearer ("the Grappled condition (escape DC 14)"). It breaks when the holder
     * is dead or Incapacitated, when the two are farther apart than its reach, when the bearer drops to 0 Hit Points or
     * escapes.
     *
     * @param escapeDc what a check to escape must reach
     * @param escapeAtDisadvantage that check has Disadvantage by the effect's own words
     * @param reachFt how far apart the two can be: the reach of the attack, or the range of the action, that holds
     * @param limbs how many creatures the same attack or action of one creature can hold at a time
     * @param sparedFrom the name of an attack the holder cannot aim at the creature it holds this way; null for none
     */
    public record Hold(int escapeDc, boolean escapeAtDisadvantage, int reachFt, int limbs, String sparedFrom) {}

    public Limits withSpeed(Speed v) {
        return new Limits(v, noReactions, noHealing, actionOrBonus, nextAttack, endsOnDamage, hold);
    }

    public Limits withoutReactions() {
        return new Limits(speed, true, noHealing, actionOrBonus, nextAttack, endsOnDamage, hold);
    }

    public Limits withoutHealing() {
        return new Limits(speed, noReactions, true, actionOrBonus, nextAttack, endsOnDamage, hold);
    }

    public Limits withActionOrBonus() {
        return new Limits(speed, noReactions, noHealing, true, nextAttack, endsOnDamage, hold);
    }

    public Limits withNextAttack(NextAttack v) {
        return new Limits(speed, noReactions, noHealing, actionOrBonus, v, endsOnDamage, hold);
    }

    public Limits endingOnDamage() {
        return new Limits(speed, noReactions, noHealing, actionOrBonus, nextAttack, true, hold);
    }

    public Limits withHold(Hold v) {
        return new Limits(speed, noReactions, noHealing, actionOrBonus, nextAttack, endsOnDamage, v);
    }

    /** Whether any of it limits the bearer by itself. That damage ends an effect does not. */
    public boolean doSomething() {
        return !equals(NONE) && !equals(NONE.endingOnDamage());
    }

    /**
     * Whether any of it limits what the bearer may do on its turns: its Speed, its action, its Reaction, its healing, or a grip.
     * What waits for one attack roll does not.
     */
    boolean limitTurns() {
        return doSomething() && nextAttack == NextAttack.NOTHING;
    }
}
