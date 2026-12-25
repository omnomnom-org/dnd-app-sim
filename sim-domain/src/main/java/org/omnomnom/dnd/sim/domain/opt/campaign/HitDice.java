package org.omnomnom.dnd.sim.domain.opt.campaign;

import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.rng.Rng;

/**
 * The Hit Dice a hero has for one day: as many as its level, of its class's size, and none back before the next day. They are
 * all that gives it Hit Points at a Short Rest.
 *
 * <p>Neither Short Rests nor Hit Dice are in the seed, which has the size of each class's die only. The 2024 rule as
 * remembered: "you can expend one or more of your Hit Point Dice to regain Hit Points. For each Hit Point Die you expend in
 * this way, roll the die and add your Constitution modifier to it. You regain Hit Points equal to the total (minimum of 1 Hit
 * Point). You can decide to expend an additional Hit Point Die after each roll."
 */
final class HitDice {

    private final int sides;
    private final Rng rolls;
    private int left;

    /**
     * @param count how many there are: the hero's level
     * @param rolls where the dice are rolled: a stream of the day and not of a fight, so that no fight's rolls depend on how many
     *     were spent before it
     */
    HitDice(int count, int sides, Rng rolls) {
        this.left = count;
        this.sides = sides;
        this.rolls = rolls;
    }

    int left() {
        return left;
    }

    /**
     * The hero spends one die after another while it misses at least what the next one gives on average, so that little of a
     * roll is lost to the maximum. A hero at full health spends none, however low its Constitution.
     */
    void spendOn(Combatant hero) {
        int constitution = hero.abilityMod(Ability.CON);
        double average = (sides + 1) / 2.0 + constitution;
        while (left > 0 && hero.maxHp() - hero.hp() >= Math.max(1, average)) {
            left--;
            hero.heal(Math.max(1, Dice.rollDie(rolls, sides) + constitution));
        }
    }
}
