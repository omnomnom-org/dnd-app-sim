package org.omnomnom.dnd.sim.domain.content.feature;

import java.util.List;
import org.omnomnom.dnd.sim.domain.combat.ExtraDamage;
import org.omnomnom.dnd.sim.domain.combat.Feature;
import org.omnomnom.dnd.sim.domain.combat.OnHitContext;
import org.omnomnom.dnd.sim.domain.dice.Advantage;
import org.omnomnom.dnd.sim.domain.dice.Dice;

/**
 * Sneak Attack: once per turn, whoever's turn it is, extra dice on a hit made with advantage, or with an ally next to the
 * target and no disadvantage, when "the attack uses a Finesse or a Ranged weapon": a dagger, thrown or not, and a bow, but
 * not a javelin, which is a Melee weapon also when it is thrown. A rogue that dealt it on its own turn deals it again with an
 * opportunity attack on another creature's.
 */
public final class SneakAttackFeature implements Feature {

    private final int diceCount;
    private boolean usedThisTurn;

    public SneakAttackFeature(int diceCount) {
        this.diceCount = diceCount;
    }

    @Override
    public String id() {
        return "sneak-attack";
    }

    @Override
    public void onAnyTurnStart() {
        usedThisTurn = false;
    }

    @Override
    public List<ExtraDamage> onHit(OnHitContext ctx) {
        if (usedThisTurn) {
            return List.of();
        }
        boolean qualifies = ctx.weapon().finesse() || !ctx.weapon().isMeleeWeapon();
        if (!qualifies) {
            return List.of();
        }
        boolean eligible = ctx.rollAdvantage() == Advantage.ADVANTAGE
                || (ctx.allyAdjacentToTarget() && ctx.rollAdvantage() != Advantage.DISADVANTAGE);
        if (!eligible) {
            return List.of();
        }
        usedThisTurn = true;
        return List.of(new ExtraDamage(Dice.of(diceCount, 6), ctx.weapon().damageType()));
    }
}
