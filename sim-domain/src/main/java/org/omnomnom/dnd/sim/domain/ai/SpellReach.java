package org.omnomnom.dnd.sim.domain.ai;

import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.Conditions;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellKind;

/**
 * What a spell can do to a creature at all, whatever the dice say: the one place where the policy asks what keeps spells
 * from it. That is an immunity to the damage or the condition, damage it absorbs, and Greater Magic Resistance, with which it
 * succeeds on every save that magic forces and the attack rolls of spells miss it ({@link Combatant#isProofAgainstMagic}).
 * That everybody knows this of everybody, from the first round on, is an assumption of the simulator.
 */
final class SpellReach {

    private SpellReach() {}

    /** Whether the spell deals damage and some of it can get through to {@code target}: half of it on a successful save, say. */
    static boolean hurts(SpellKind kind, Combatant target) {
        return switch (kind) {
            case SpellKind.AttackDamage ad -> !target.isUnhurtBy(ad.damageType()) && !target.isProofAgainstMagic();
            case SpellKind.SaveDamage sd -> !target.isUnhurtBy(sd.damageType())
                    && (sd.onSuccess() == SpellKind.OnSuccess.HALF || !target.isProofAgainstMagic());
            case SpellKind.Control ctl -> false;
            case SpellKind.Heal heal -> false;
            case SpellKind.Buff buff -> false;
            case SpellKind.Mark mark -> false;
            case SpellKind.Ward ward -> false;
        };
    }

    /**
     * Whether it would be any use to lock {@code target} down with the spell: it can take hold of it, and the creature can
     * act as it is. One that cannot is held already.
     */
    static boolean holds(SpellKind.Control ctl, Combatant target) {
        return Conditions.isSusceptibleTo(target, ctl) && Conditions.canAct(target) && !target.isProofAgainstMagic();
    }

    /** How likely {@code target} is assumed to fail a save against a spell: not at all when it is proof against magic. */
    static double chanceToFailASave(Combatant target) {
        return target.isProofAgainstMagic() ? 0 : TacticalPolicy.ASSUMED_SAVE_FAIL;
    }
}
