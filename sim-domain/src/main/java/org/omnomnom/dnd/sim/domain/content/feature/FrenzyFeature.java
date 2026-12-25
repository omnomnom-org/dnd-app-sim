package org.omnomnom.dnd.sim.domain.content.feature;

import java.util.List;
import org.omnomnom.dnd.sim.domain.combat.AddedDamage;
import org.omnomnom.dnd.sim.domain.combat.AttackProfile;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.ExtraDamage;
import org.omnomnom.dnd.sim.domain.combat.Feature;
import org.omnomnom.dnd.sim.domain.combat.OnHitContext;
import org.omnomnom.dnd.sim.domain.dice.Dice;

/**
 * Frenzy (Path of the Berserker). The seed: "If you use Reckless Attack while your Rage is active, you deal extra damage to the
 * first target you hit on your turn with a Strength-based attack. To determine the extra damage, roll a number of d6s equal to your
 * Rage Damage bonus, and add them together. The damage has the same type as the weapon or Unarmed Strike used for the attack."
 *
 * <p>So it comes once on each of the barbarian's own turns and never with an opportunity attack. The barbarian attacks recklessly
 * whenever it attacks with Strength ({@link RecklessAttackFeature}).
 */
public final class FrenzyFeature implements Feature {

    private final int dice;
    private boolean usedThisTurn;

    /** @param rageDamageBonus the Rage Damage bonus at the barbarian's level, which is how many dice are rolled */
    public FrenzyFeature(int rageDamageBonus) {
        this.dice = rageDamageBonus;
    }

    @Override
    public String id() {
        return "frenzy";
    }

    @Override
    public void onTurnStart(Combatant self) {
        usedThisTurn = false;
    }

    @Override
    public List<ExtraDamage> onHit(OnHitContext ctx) {
        boolean onItsTurn = ctx.turn() != null && !ctx.reaction();
        if (usedThisTurn || !onItsTurn || !ctx.weapon().usesStrength() || !isRecklessInARage(ctx.self())) {
            return List.of();
        }
        usedThisTurn = true;
        return List.of(dealtWith(ctx.weapon()));
    }

    @Override
    public List<AddedDamage> addsOnItsTurn(Combatant self, AttackProfile weapon, Combatant target) {
        boolean willRage = self.features().stream().anyMatch(f -> f instanceof RageFeature rage && rage.ragesOnItsTurn(self));
        return willRage && weapon.usesStrength() ? List.of(AddedDamage.onceATurn(dealtWith(weapon))) : List.of();
    }

    private static boolean isRecklessInARage(Combatant self) {
        return self.features().stream().anyMatch(f -> f instanceof RageFeature rage && rage.isRaging())
                && self.features().stream().anyMatch(f -> f.grantsAttackersAdvantage(self));
    }

    private ExtraDamage dealtWith(AttackProfile weapon) {
        return new ExtraDamage(Dice.of(dice, 6), weapon.damageType());
    }
}
