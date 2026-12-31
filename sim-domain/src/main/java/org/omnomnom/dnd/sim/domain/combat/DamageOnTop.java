package org.omnomnom.dnd.sim.domain.combat;

import java.util.List;
import java.util.Optional;
import org.omnomnom.dnd.sim.domain.dice.Advantage;

/**
 * What a creature deals on a turn of its own beyond what its attacks deal by themselves, on average and as things stand when
 * somebody works out what that turn is worth: by its features, by the mark it has on its target, and by what an attack's own text
 * adds at certain times, less what an effect that weakens the creature takes off its damage rolls. It is what {@link WeaponHit}
 * would roll, as far as it is known before anybody has moved or rolled. All of it is asked for hits on somebody in particular,
 * since a mark is of use on one creature only.
 */
public final class DamageOnTop {

    private DamageOnTop() {}

    /**
     * What comes on top of every hit with {@code weapon} on {@code target}: on top of {@link AttackProfile#averageDamage()}, so for
     * a spell of a stat block with every ray that hits. Less than 0 for a swarm that deals less once it is Bloodied, and for a
     * creature that is weakened.
     */
    public static double ofEveryHit(Combatant self, AttackProfile weapon, Combatant target) {
        double onTop = ofARay(self, target) + atThisMoment(self, weapon, target);
        for (Feature feature : self.features()) {
            for (AddedDamage added : feature.addsOnItsTurn(self, weapon, target)) {
                if (!added.onceATurn()) {
                    onTop += average(added.damage(), target);
                }
            }
        }
        return onTop * weapon.rolls();
    }

    /**
     * What comes once a turn, with a hit with {@code weapon} on {@code target}, less the price of the slots that it takes.
     *
     * @param hasBonusAction the creature has its Bonus Action still to spend: without it a part that takes one is left out
     * @param slotPenalty what a level of a spell slot is worth to whoever asks; 0 for one that does not pay for it
     */
    public static double onceATurn(Combatant self, AttackProfile weapon, Combatant target, boolean hasBonusAction, double slotPenalty) {
        double once = 0;
        for (Feature feature : self.features()) {
            for (AddedDamage added : feature.addsOnItsTurn(self, weapon, target)) {
                if (added.onceATurn() && (hasBonusAction || !added.byBonusAction())) {
                    once += average(added.damage(), target) - added.slotLevel() * slotPenalty;
                }
            }
        }
        return once;
    }

    /**
     * What a hit on {@code target} deals more, with a weapon or with a ray of a spell: what the mark of the creature adds, if it has
     * one on that target, less what comes {@link #offARoll}.
     */
    public static double ofARay(Combatant self, Combatant target) {
        Optional<ExtraDamage> mark = Marks.extraDamage(self, target);
        return (mark.isPresent() ? average(mark.get(), target) : 0) - offARoll(self);
    }

    /** What the effects on the creature take off each of its damage rolls, whatever it rolls for; 0 for one that nothing weakens. */
    public static double offARoll(Combatant self) {
        double off = 0;
        for (EffectSpec weakens : self.effects().lesseningDamage()) {
            off += weakens.limits().penalties().damage().mean();
        }
        return off;
    }

    /**
     * What the attack's own text adds now ("if the target is Bloodied"), or takes away where it is in place of the attack's damage.
     * How the attack will be rolled and how far the creature will have walked is not known yet, so what hangs on that is left out.
     */
    private static double atThisMoment(Combatant self, AttackProfile weapon, Combatant target) {
        List<AttackProfile.Conditional> sometimes = weapon.conditionalDamage();
        if (sometimes.isEmpty()) {
            return 0;
        }
        AttackSituation beforeTheTurn = new AttackSituation(false, target.isHeldBy(self), 0, 0);
        ExtraDamage own = new ExtraDamage(weapon.damage(), weapon.typeAgainst(target));
        double onTop = 0;
        for (AttackProfile.Conditional now : sometimes) {
            if (now.when().holds(self, target, beforeTheTurn, Advantage.NORMAL)) {
                onTop += average(now.damage(), target) - (now.instead() ? average(own, target) : 0);
            }
        }
        return onTop;
    }

    private static double average(ExtraDamage damage, Combatant target) {
        return target.isUnhurtBy(damage.type()) ? 0 : damage.damage().mean();
    }
}
