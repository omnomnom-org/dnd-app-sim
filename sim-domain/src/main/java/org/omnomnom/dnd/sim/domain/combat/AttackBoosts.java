package org.omnomnom.dnd.sim.domain.combat;

import java.util.List;
import java.util.function.IntPredicate;
import org.omnomnom.dnd.sim.domain.combat.AttackResolver.AttackResult;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;

/**
 * The dice that buffs add to one attack roll (Bless: 1d4), none for most attacks. They are rolled before the attack and
 * logged, each against the caster of its buff, once it is known what they were worth: the Hit Points an attack took that
 * would have missed without the die, and nothing for an attack that would have hit anyway or missed all the same.
 */
record AttackBoosts(List<Die> dice) {

    static final AttackBoosts NONE = new AttackBoosts(List.of());

    /** @param decisive whether the attack hit and would have missed without this die */
    record Die(BuffBonus buff, int rolled, boolean decisive) {}

    int total() {
        return dice.stream().mapToInt(Die::rolled).sum();
    }

    /**
     * The same dice, each marked with whether it turned a miss into a hit.
     *
     * @param hit the attack roll that hit. In the critical range it hits whatever it comes to, so no die is decisive
     * @param hitsWith whether the attack would have hit had it come to this total
     */
    AttackBoosts judgedBy(AttackResult hit, IntPredicate hitsWith) {
        if (dice.isEmpty() || hit.crit()) {
            return this;
        }
        return new AttackBoosts(dice.stream()
                .map(die -> new Die(die.buff(), die.rolled(), !hitsWith.test(hit.total() - die.rolled())))
                .toList());
    }

    /** @param taken the Hit Points the attack took away */
    void log(FightContext ctx, Combatant attacker, int taken) {
        for (Die die : dice) {
            ctx.log(new CombatEvent.BuffBoost(
                    die.buff().source(), die.buff().id(), attacker.id(), die.rolled(), die.decisive() ? taken : 0));
        }
    }
}
