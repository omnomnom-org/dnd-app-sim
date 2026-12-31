package org.omnomnom.dnd.sim.domain.content.feature;

import java.util.List;
import org.omnomnom.dnd.sim.domain.combat.AddedDamage;
import org.omnomnom.dnd.sim.domain.combat.AttackProfile;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.ExtraDamage;
import org.omnomnom.dnd.sim.domain.combat.Feature;
import org.omnomnom.dnd.sim.domain.combat.OnHitContext;
import org.omnomnom.dnd.sim.domain.dice.Dice;

/** Colossus Slayer (Hunter Ranger): once per turn, whoever's turn it is, +1d8 to a hit on a target that is missing Hit Points. */
public final class ColossusSlayerFeature implements Feature {

    private boolean usedThisTurn;

    @Override
    public String id() {
        return "colossus-slayer";
    }

    @Override
    public void onAnyTurnStart() {
        usedThisTurn = false;
    }

    @Override
    public List<ExtraDamage> onHit(OnHitContext ctx) {
        if (usedThisTurn || !isFor(ctx.target())) {
            return List.of();
        }
        usedThisTurn = true;
        return List.of(dealtWith(ctx.weapon()));
    }

    @Override
    public List<AddedDamage> addsOnItsTurn(Combatant self, AttackProfile weapon, Combatant target) {
        return isFor(target) ? List.of(AddedDamage.onceATurn(dealtWith(weapon))) : List.of();
    }

    /** Only a target already missing Hit Points qualifies. */
    private static boolean isFor(Combatant target) {
        return target.hp() < target.maxHp();
    }

    private static ExtraDamage dealtWith(AttackProfile weapon) {
        return new ExtraDamage(Dice.of(1, 8), weapon.damageType());
    }
}
