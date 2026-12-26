package org.omnomnom.dnd.sim.domain.content.feature;

import java.util.List;
import java.util.Optional;
import org.omnomnom.dnd.sim.domain.combat.Feature;
import org.omnomnom.dnd.sim.domain.combat.HitEffect;
import org.omnomnom.dnd.sim.domain.combat.Limits;
import org.omnomnom.dnd.sim.domain.combat.OnHitContext;
import org.omnomnom.dnd.sim.domain.combat.ResourceIds;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.Condition;

/**
 * Stunning Strike (Monk): once per turn, whoever's turn it is, on a hit "with a Monk weapon or an Unarmed Strike" (a dagger
 * is a Monk weapon in the hand and thrown), spend 1 Focus to force a Constitution save (DC 8 + proficiency + Wisdom) or the
 * target is Stunned until the start of the monk's next turn. Denying that turn feeds the control metric, attributed to the
 * monk. The seed goes on: "On a successful save, the target's Speed is halved until the start of your next turn, and the next
 * attack roll made against the target before then has Advantage", whoever makes it.
 */
public final class StunningStrikeFeature implements Feature {

    private static final List<Limits> ON_A_SUCCESSFUL_SAVE = List.of(
            Limits.NONE.withSpeed(Limits.Speed.HALVED),
            Limits.NONE.withNextAttack(Limits.NextAttack.AGAINST_IT_WITH_ADVANTAGE));

    private boolean usedThisTurn;

    @Override
    public String id() {
        return "stunning-strike";
    }

    @Override
    public void onAnyTurnStart() {
        usedThisTurn = false;
    }

    @Override
    public Optional<HitEffect> onHitEffect(OnHitContext ctx) {
        // No Focus is spent on a creature that cannot be Stunned, for what a successful save would do to it.
        if (usedThisTurn || !ctx.weapon().isMeleeWeapon() || ctx.target().isImmuneTo(Condition.STUNNED)) {
            return Optional.empty();
        }
        if (!ctx.self().spendResource(ResourceIds.FOCUS, 1)) {
            return Optional.empty();
        }
        usedThisTurn = true;
        int dc = 8 + ctx.self().proficiencyBonus() + ctx.self().abilityMod(Ability.WIS);
        return Optional.of(new HitEffect(Ability.CON, dc, Condition.STUNNED, ON_A_SUCCESSFUL_SAVE));
    }
}
