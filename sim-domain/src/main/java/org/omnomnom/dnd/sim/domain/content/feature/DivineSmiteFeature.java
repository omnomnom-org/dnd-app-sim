package org.omnomnom.dnd.sim.domain.content.feature;

import java.util.List;
import java.util.Locale;
import java.util.Optional;
import org.omnomnom.dnd.sim.domain.combat.AddedDamage;
import org.omnomnom.dnd.sim.domain.combat.AttackProfile;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.ExtraDamage;
import org.omnomnom.dnd.sim.domain.combat.Feature;
import org.omnomnom.dnd.sim.domain.combat.OnHitContext;
import org.omnomnom.dnd.sim.domain.combat.ResourceIds;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.dice.Dice;

/**
 * Divine Smite (Paladin), the spell of the seed: level 1, casting time "Bonus Action, which you take immediately
 * after hitting a target with a Melee weapon or an Unarmed Strike"; 2d8 Radiant damage, 1d8 more for each slot level
 * above 1, and "The damage increases by 1d8 if the target is a Fiend or an Undead."
 *
 * <p>A javelin is a Melee weapon also when it is thrown, so a hit with one is a hit to smite on, and one with a bow is not.
 *
 * <p>It is cast on a hit, so there is no decision to hand a policy and it stays a rider on the hit. But it is a spell
 * and costs what one costs. It takes the turn's Bonus Action, so it is cast once a turn at most, never on a turn
 * whose Bonus Action went elsewhere (Lay on Hands, a Healing Word), and never on an attack made outside the paladin's
 * own turn (an opportunity attack). It expends the lowest slot the paladin has, and a turn has one slot: no smite
 * after a slot spell that turn. Once a day it costs no slot (the seed, Paladin's Smite: "you can cast it without
 * expending a spell slot, but you must finish a Long Rest before you can cast it in this way again"): that cast is
 * used first, at the spell's own level, and leaves the turn's slot unspent.
 *
 * <p>Documented simplification (as upstream): it fires on the first melee hit of the turn it can be cast on (it does
 * not hold the smite for a later crit). Heal and buff steps run before attacks, so those spells get first call on the
 * slots and on the Bonus Action.
 */
public final class DivineSmiteFeature implements Feature {

    private static final List<String> SMITTEN_HARDER = List.of("fiend", "undead");

    @Override
    public String id() {
        return "divine-smite";
    }

    @Override
    public Optional<String> spellOnHit() {
        return Optional.of("Divine Smite");
    }

    @Override
    public List<ExtraDamage> onHit(OnHitContext ctx) {
        if (ctx.turn() == null || ctx.reaction() || !ctx.weapon().isMeleeWeapon()) {
            return List.of();
        }
        Combatant self = ctx.self();
        if (hasAFreeOne(self)) {
            if (!ctx.turn().castLevelledSpellAsBonusAction(false)) {
                return List.of();
            }
            self.spendResource(ResourceIds.FREE_DIVINE_SMITE, 1);
            return List.of(smite(1, ctx.target()));
        }
        List<Integer> levels = self.availableSlotLevels();
        if (levels.isEmpty() || !ctx.turn().castLevelledSpellAsBonusAction(true)) {
            return List.of();
        }
        int slotLevel = levels.get(0);
        self.spendSlot(slotLevel);
        return List.of(smite(slotLevel, ctx.target()));
    }

    /** One smite a turn, by the free cast or by the lowest slot, as long as there is one, and a Bonus Action beside the attacks. */
    @Override
    public List<AddedDamage> addsOnItsTurn(Combatant self, AttackProfile weapon, Combatant target) {
        if (!weapon.isMeleeWeapon() || self.hasOnlyOneOfActionAndBonusAction()) {
            return List.of();
        }
        if (hasAFreeOne(self)) {
            return List.of(AddedDamage.bySpell(smite(1, target), 0));
        }
        List<Integer> levels = self.availableSlotLevels();
        return levels.isEmpty() ? List.of() : List.of(AddedDamage.bySpell(smite(levels.get(0), target), levels.get(0)));
    }

    private static boolean hasAFreeOne(Combatant self) {
        return self.resourceCount(ResourceIds.FREE_DIVINE_SMITE) > 0;
    }

    private static ExtraDamage smite(int slotLevel, Combatant target) {
        String type = target.creatureType();
        int diceCount = 2 + (slotLevel - 1) + (type != null && SMITTEN_HARDER.contains(type.toLowerCase(Locale.ROOT)) ? 1 : 0);
        return new ExtraDamage(Dice.of(diceCount, 8), DamageType.RADIANT);
    }
}
