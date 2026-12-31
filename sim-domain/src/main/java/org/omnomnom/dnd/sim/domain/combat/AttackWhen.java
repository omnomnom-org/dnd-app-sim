package org.omnomnom.dnd.sim.domain.combat;

import java.util.Arrays;
import org.omnomnom.dnd.sim.domain.core.Coded;
import org.omnomnom.dnd.sim.domain.dice.Advantage;

/** What a monster's attack may ask of the moment to roll with Advantage, or to deal damage it does not always deal. */
public enum AttackWhen implements Coded, HitWhen {
    /** "If the target doesn't have all its Hit Points." */
    TARGET_HURT("target-hurt"),
    /** "If the target is Bloodied": {@link Combatant#isBloodied}. */
    TARGET_BLOODIED("target-bloodied"),
    /** "If the target is Grappled by" the attacker: it holds the target, with whatever attack. */
    TARGET_HELD("target-held"),
    /** "If the" attacker "is Bloodied". */
    SELF_BLOODIED("self-bloodied"),
    /** "During the first round of each combat." */
    FIRST_ROUND("first-round"),
    /** "If the attack roll had Advantage": what is left of it once Disadvantage has cancelled it, as for Sneak Attack. */
    ADVANTAGE("advantage");

    private final String code;

    AttackWhen(String code) {
        this.code = code;
    }

    @Override
    public String code() {
        return code;
    }

    public static AttackWhen fromCode(String code) {
        return Arrays.stream(values()).filter(when -> when.code.equals(code)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("unknown condition of an attack: " + code));
    }

    /** @param rolled how the attack roll was made; for a question asked before the roll, {@link Advantage#NORMAL} */
    @Override
    public boolean holds(Combatant self, Combatant target, AttackSituation situation, Advantage rolled) {
        return switch (this) {
            case TARGET_HURT -> target.hp() < target.maxHp();
            case TARGET_BLOODIED -> target.isBloodied();
            case TARGET_HELD -> situation.targetHeldBySelf();
            case SELF_BLOODIED -> self.isBloodied();
            case FIRST_ROUND -> situation.round() == 1;
            case ADVANTAGE -> rolled == Advantage.ADVANTAGE;
        };
    }
}
