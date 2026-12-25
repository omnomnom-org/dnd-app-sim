package org.omnomnom.dnd.sim.domain.content.feature;

import java.util.List;
import org.omnomnom.dnd.sim.domain.combat.AttackKind;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.ExtraDamage;
import org.omnomnom.dnd.sim.domain.combat.Feature;
import org.omnomnom.dnd.sim.domain.combat.OnHitContext;
import org.omnomnom.dnd.sim.domain.combat.ResourceIds;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.dice.Dice;

/**
 * Rage: resistance to bludgeoning, piercing and slashing and a damage bonus on melee attacks while raging.
 *
 * <p>The barbarian enters it as a Bonus Action, when it has a use of it and is not raging. It ends when the barbarian is
 * Incapacitated (the seed: "it ends early if you ... have the Incapacitated condition"), and does not last from one fight
 * to the next ("You can maintain a Rage for up to 10 minutes"). From level 15 it takes more to end it, Persistent Rage:
 * "Your Rage ends early if you have the Unconscious condition (not just the Incapacitated condition)".
 *
 * <p>Documented simplification (as upstream): otherwise it stays active, since the extend-each-turn rule almost always
 * keeps it up in combat. The bonus is applied to every melee attack, which assumes Strength-based melee for these builds.
 */
public final class RageFeature implements Feature {

    private final int damageBonus;
    private final boolean persistent;
    private boolean raging;

    /** @param persistent the barbarian has Persistent Rage: nothing less than being Unconscious ends its Rage */
    public RageFeature(int damageBonus, boolean persistent) {
        this.damageBonus = damageBonus;
        this.persistent = persistent;
    }

    @Override
    public String id() {
        return "rage";
    }

    @Override
    public boolean startAsBonusAction(Combatant self) {
        if (raging || !self.spendResource(ResourceIds.RAGE, 1)) {
            return false;
        }
        raging = true;
        return true;
    }

    @Override
    public void onIncapacitated(Combatant self) {
        raging &= persistent && !self.hasCondition(Condition.UNCONSCIOUS);
    }

    @Override
    public void onFightOver(Combatant self) {
        raging = false;
    }

    @Override
    public boolean resistsDamage(Combatant self, DamageType type) {
        return raging
                && (type == DamageType.BLUDGEONING || type == DamageType.PIERCING || type == DamageType.SLASHING);
    }

    @Override
    public List<ExtraDamage> onHit(OnHitContext ctx) {
        if (!raging || ctx.weapon().kind() != AttackKind.MELEE) {
            return List.of();
        }
        return List.of(new ExtraDamage(Dice.of(0, 1, damageBonus), ctx.weapon().damageType()));
    }

    public boolean isRaging() {
        return raging;
    }
}
