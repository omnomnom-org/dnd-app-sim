package org.omnomnom.dnd.sim.domain.content.feature;

import java.util.List;
import org.omnomnom.dnd.sim.domain.combat.ExtraDamage;
import org.omnomnom.dnd.sim.domain.combat.Feature;
import org.omnomnom.dnd.sim.domain.combat.OnHitContext;
import org.omnomnom.dnd.sim.domain.combat.ResourceIds;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.dice.Dice;

/**
 * Fire's Burn (goliath). The SRD 5.2.1: "When you hit a target with an attack roll and deal damage to it, you can also deal 1d10
 * Fire damage to that target." A number of times equal to the Proficiency Bonus, back with a Long Rest. The goliath uses it at
 * the first hits of the day with a weapon or an Unarmed Strike, never on a target that the fire cannot hurt and not in the form
 * of a Beast. An attack with a spell is left out.
 */
public record FiresBurnFeature() implements Feature {

    @Override
    public String id() {
        return ResourceIds.GIANT_ANCESTRY;
    }

    @Override
    public List<ExtraDamage> onHit(OnHitContext ctx) {
        boolean burns = ctx.self().activeForm() == null
                && !ctx.weapon().isASpell()
                && !ctx.target().isUnhurtBy(DamageType.FIRE)
                && ctx.self().spendResource(ResourceIds.GIANT_ANCESTRY, 1);
        return burns ? List.of(new ExtraDamage(Dice.of(1, 10), DamageType.FIRE)) : List.of();
    }
}
