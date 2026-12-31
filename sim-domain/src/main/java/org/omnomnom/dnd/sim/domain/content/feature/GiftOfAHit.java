package org.omnomnom.dnd.sim.domain.content.feature;

import java.util.List;
import java.util.Optional;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.Ending;
import org.omnomnom.dnd.sim.domain.combat.ExtraDamage;
import org.omnomnom.dnd.sim.domain.combat.Feature;
import org.omnomnom.dnd.sim.domain.combat.HitEffect;
import org.omnomnom.dnd.sim.domain.combat.Limits;
import org.omnomnom.dnd.sim.domain.combat.OnHitContext;
import org.omnomnom.dnd.sim.domain.combat.ResourceIds;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.dice.Dice;

/**
 * A goliath's gift that deals damage of its own with a hit: Fire's Burn, and Frost's Chill, which slows besides. The SRD 5.2.1:
 * "When you hit a target with an attack roll and deal damage to it, you can also deal 1d10 Fire damage to that target.", and for
 * Frost's Chill "1d6 Cold damage to that target and reduce its Speed by 10 feet until the start of your next turn." A number of
 * times equal to the Proficiency Bonus, back with a Long Rest. The goliath uses it at the first hits of the day with a weapon,
 * an Unarmed Strike or a spell, never on a target that the damage cannot hurt and not in the form of a Beast. It keeps what it
 * paid for from one call to the next, so each creature has one of its own.
 */
public final class GiftOfAHit implements Feature {

    private final Dice dice;
    private final DamageType type;
    private final int slowsFt;
    /** Whom the gift was last paid for, and has not yet slowed; null for nobody. */
    private String owedTo;

    private GiftOfAHit(Dice dice, DamageType type, int slowsFt) {
        this.dice = dice;
        this.type = type;
        this.slowsFt = slowsFt;
    }

    public static GiftOfAHit firesBurn() {
        return new GiftOfAHit(Dice.of(1, 10), DamageType.FIRE, 0);
    }

    public static GiftOfAHit frostsChill() {
        return new GiftOfAHit(Dice.of(1, 6), DamageType.COLD, 10);
    }

    @Override
    public String id() {
        return ResourceIds.GIANT_ANCESTRY;
    }

    @Override
    public List<ExtraDamage> onHit(OnHitContext ctx) {
        return paid(ctx.self(), ctx.target());
    }

    @Override
    public List<ExtraDamage> onSpellHit(Combatant self, Combatant target) {
        return paid(self, target);
    }

    @Override
    public Optional<HitEffect> onHitThatHurt(OnHitContext ctx) {
        return slow(ctx.self(), ctx.target());
    }

    @Override
    public Optional<HitEffect> onSpellHitThatHurt(Combatant self, Combatant target) {
        return slow(self, target);
    }

    private List<ExtraDamage> paid(Combatant self, Combatant target) {
        owedTo = null;
        boolean given = self.activeForm() == null
                && !target.isUnhurtBy(type)
                && self.spendResource(ResourceIds.GIANT_ANCESTRY, 1);
        if (!given) {
            return List.of();
        }
        owedTo = slowsFt > 0 ? target.id() : null;
        return List.of(new ExtraDamage(dice, type));
    }

    /** The slowing that goes with the damage just paid for, and only with that. */
    private Optional<HitEffect> slow(Combatant self, Combatant target) {
        if (!target.id().equals(owedTo)) {
            return Optional.empty();
        }
        owedTo = null;
        Limits slower = Limits.NONE.withSpeed(new Limits.Speed.Slower(slowsFt));
        return Optional.of(HitEffect.sure(null, Ending.startOfTurnOf(self.id()), slower));
    }
}
