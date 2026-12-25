package org.omnomnom.dnd.sim.domain.content.feature;

import java.util.List;
import org.omnomnom.dnd.sim.domain.combat.AddedDamage;
import org.omnomnom.dnd.sim.domain.combat.AttackProfile;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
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
        if (usedThisTurn || !isFor(ctx.weapon())) {
            return List.of();
        }
        boolean eligible = ctx.rollAdvantage() == Advantage.ADVANTAGE
                || (ctx.allyAdjacentToTarget() && ctx.rollAdvantage() != Advantage.DISADVANTAGE);
        if (!eligible) {
            return List.of();
        }
        usedThisTurn = true;
        return List.of(dealtWith(ctx.weapon()));
    }

    /**
     * A rogue that can take Steady Aim has the Advantage for it on any turn that it does not walk on. One that cannot, too young for
     * it or without a Bonus Action to spare, needs a friend beside its target, and whether there will be one is not known here.
     */
    @Override
    public List<AddedDamage> addsOnItsTurn(Combatant self, AttackProfile weapon, Combatant target) {
        boolean canAim = !self.hasOnlyOneOfActionAndBonusAction() && self.features().stream().anyMatch(Feature::steadyAim);
        return canAim && isFor(weapon) ? List.of(AddedDamage.onceATurn(dealtWith(weapon))) : List.of();
    }

    private static boolean isFor(AttackProfile weapon) {
        return weapon.finesse() || !weapon.isMeleeWeapon();
    }

    private ExtraDamage dealtWith(AttackProfile weapon) {
        return new ExtraDamage(Dice.of(diceCount, 6), weapon.damageType());
    }
}
