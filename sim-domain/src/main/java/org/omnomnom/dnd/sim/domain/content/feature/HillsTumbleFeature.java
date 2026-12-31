package org.omnomnom.dnd.sim.domain.content.feature;

import java.util.Optional;
import org.omnomnom.dnd.sim.domain.combat.AttackKind;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.Ending;
import org.omnomnom.dnd.sim.domain.combat.Feature;
import org.omnomnom.dnd.sim.domain.combat.HitEffect;
import org.omnomnom.dnd.sim.domain.combat.Limits;
import org.omnomnom.dnd.sim.domain.combat.OnHitContext;
import org.omnomnom.dnd.sim.domain.combat.ResourceIds;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.core.Size;

/**
 * Hill's Tumble (goliath). The SRD 5.2.1: "When you hit a Large or smaller creature with an attack roll and deal damage to it,
 * you can give that target the Prone condition." A number of times equal to the Proficiency Bonus, back with a Long Rest, and no
 * saving throw. The goliath uses it on a hit of a melee weapon or an Unarmed Strike that somebody can follow up: the goliath has
 * another attack this turn, or a friend stands within 5 feet of the target. A creature that lies Prone already, or cannot, is
 * let be. Not on a spell attack and not in the form of a Beast.
 */
public record HillsTumbleFeature() implements Feature {

    @Override
    public String id() {
        return ResourceIds.GIANT_ANCESTRY;
    }

    @Override
    public Optional<HitEffect> onHitThatHurt(OnHitContext ctx) {
        boolean down = worthIt(ctx) && ctx.self().spendResource(ResourceIds.GIANT_ANCESTRY, 1);
        return down ? Optional.of(HitEffect.sure(Condition.PRONE, Ending.OPEN, Limits.NONE)) : Optional.empty();
    }

    private static boolean worthIt(OnHitContext ctx) {
        Combatant self = ctx.self();
        Combatant target = ctx.target();
        if (self.activeForm() != null || ctx.weapon().kind() != AttackKind.MELEE) {
            return false;
        }
        if (target.size().compareTo(Size.LARGE) > 0 || target.hasCondition(Condition.PRONE) || target.isImmuneTo(Condition.PRONE)) {
            return false;
        }
        return ctx.allyAdjacentToTarget()
                || !ctx.reaction() && ctx.turn() != null && ctx.turn().hasAnotherAttack(self.extraAttacks());
    }
}
