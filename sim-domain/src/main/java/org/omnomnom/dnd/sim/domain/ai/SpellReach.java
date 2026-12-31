package org.omnomnom.dnd.sim.domain.ai;

import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.Conditions;
import org.omnomnom.dnd.sim.domain.combat.Feature;
import org.omnomnom.dnd.sim.domain.combat.Outlook;
import org.omnomnom.dnd.sim.domain.combat.SavingThrow;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellKind;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.dice.Dice;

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
            case SpellKind.SaveDamage sd -> canBeHurtByAKindOf(sd, target)
                    && (sd.onSuccess() == SpellKind.OnSuccess.HALF || !target.isProofAgainstMagic());
            case SpellKind.PowerWord word -> canBeHurtByTheWord(word.on(target.hp()), target);
            case SpellKind.HurtfulGround ground -> !target.isUnhurtBy(ground.damageType());
            case SpellKind.Control ctl -> false;
            case SpellKind.Heal heal -> false;
            case SpellKind.Buff buff -> false;
            case SpellKind.Mark mark -> false;
            case SpellKind.Ward ward -> false;
            case SpellKind.Strike strike -> false;
        };
    }

    /** A word of power asks no save and makes no attack roll, so Greater Magic Resistance keeps none off. */
    private static boolean canBeHurtByTheWord(SpellKind.Word word, Combatant target) {
        return switch (word) {
            case SpellKind.Word.Kills() -> true;
            case SpellKind.Word.Wounds(Dice damage, DamageType type) -> !target.isUnhurtBy(type);
            case SpellKind.Word.Stuns(Ability save) -> false;
            case SpellKind.Word.Halts() -> false;
        };
    }

    /** Whether {@code target} is hurt by the damage of the spell, or by the second kind that comes with it. */
    private static boolean canBeHurtByAKindOf(SpellKind.SaveDamage sd, Combatant target) {
        return !target.isUnhurtBy(sd.damageType()) || sd.also() != null && !target.isUnhurtBy(sd.also().type());
    }

    /**
     * Whether it would be any use to lock {@code target} down with the spell: it can take hold of it, and the creature can
     * act as it is. One that cannot is held already.
     */
    static boolean holds(SpellKind.Control ctl, Combatant target) {
        return Conditions.isSusceptibleTo(target, ctl) && Conditions.canAct(target) && !target.isProofAgainstMagic();
    }

    /** How likely {@code target} is to fail the save against this damage spell of {@code caster}, as the engine would roll it. */
    static double chanceToFailASave(Outlook outlook, Combatant caster, SpellKind.SaveDamage sd, Combatant target) {
        if (sd.isFailedByEvery(target.creatureType())) {
            return 1;
        }
        return outlook.chanceToFail(target, SavingThrow.askedBy(sd, caster.spellSaveDc()));
    }

    /** How likely the control spell of the creature that looks is to take hold of {@code target}. */
    static double chanceToTakeHold(Outlook outlook, SpellKind.Control ctl, Combatant target) {
        return chanceToFailBeyondDamage(outlook, SavingThrow.askedBy(ctl, outlook.self().spellSaveDc()), target);
    }

    /**
     * How likely {@code target} is to fail {@code save} and to get from it more than damage. With a condition at stake and a Legendary
     * Resistance left it does not: it will succeed instead. Everybody knows who has one, from the first round on, which is an assumption
     * of the simulator too.
     */
    static double chanceToFailBeyondDamage(Outlook outlook, SavingThrow save, Combatant target) {
        boolean turned = save.conditionAtStake() && target.features().stream().anyMatch(Feature::canTurnAFailedSave);
        return turned ? 0 : outlook.chanceToFail(target, save);
    }
}
