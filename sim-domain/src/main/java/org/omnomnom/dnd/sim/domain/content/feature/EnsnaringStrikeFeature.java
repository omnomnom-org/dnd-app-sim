package org.omnomnom.dnd.sim.domain.content.feature;

import java.util.List;
import java.util.Optional;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.Ending;
import org.omnomnom.dnd.sim.domain.combat.Feature;
import org.omnomnom.dnd.sim.domain.combat.HitEffect;
import org.omnomnom.dnd.sim.domain.combat.Limits;
import org.omnomnom.dnd.sim.domain.combat.OnHitContext;
import org.omnomnom.dnd.sim.domain.combat.spell.Spell;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellKind;
import org.omnomnom.dnd.sim.domain.content.spell.SpellCatalog;

/**
 * Ensnaring Strike (Ranger), the spell of the seed: level 1, casting time "Bonus Action, which you take immediately after hitting a
 * creature with a weapon". Like Divine Smite it is cast on a hit, so there is no decision to hand a policy and it stays a rider on
 * the hit, but it costs what a spell costs: the turn's Bonus Action and a slot, the lowest the ranger has. A miss spends neither.
 *
 * <p>When to cast it is a choice of this simulator: on the ranger's own turn (not on an opportunity attack), while they concentrate
 * on nothing else, so a Hunter's Mark is kept, on a target that has {@link #WORTH_HOLDING_HP} Hit Points or more left after the
 * hit, is held by nothing, and can be Restrained.
 */
public final class EnsnaringStrikeFeature implements Feature {

    /** Below this many Hit Points a target is not worth the slot: it is down before the vines have cost it anything. */
    static final int WORTH_HOLDING_HP = 15;

    private static final Spell SPELL = SpellCatalog.ENSNARING_STRIKE;
    private static final SpellKind.Strike STRIKE = (SpellKind.Strike) SPELL.kind();

    @Override
    public String id() {
        return SPELL.id();
    }

    @Override
    public Optional<HitEffect> onHitEffect(OnHitContext ctx) {
        Combatant self = ctx.self();
        List<Integer> slots = self.availableSlotLevels();
        if (!isAtItsMoment(ctx) || slots.isEmpty() || !ctx.turn().castLevelledSpellAsBonusAction(true)) {
            return Optional.empty();
        }
        int slotLevel = slots.get(0);
        self.spendSlot(slotLevel);
        Limits limits = Limits.NONE.withHold(Limits.Hold.ofSpell(self.spellSaveDc()))
                .withOngoing(new Limits.Ongoing(STRIKE.ongoing().at(slotLevel, self.level()), STRIKE.ongoingType(), null));
        return Optional.of(new HitEffect(STRIKE.save(), self.spellSaveDc(), STRIKE.condition(), List.of(),
                new HitEffect.OnFailure(SPELL, new Ending.Rounds(STRIKE.rounds()), limits, STRIKE.advantageFrom())));
    }

    private static boolean isAtItsMoment(OnHitContext ctx) {
        Combatant self = ctx.self();
        Combatant target = ctx.target();
        return ctx.turn() != null && !ctx.reaction() && self.canCastSpells() && self.concentratingOn() == null
                && target.hp() >= WORTH_HOLDING_HP && !target.isHeld() && !target.isImmuneTo(STRIKE.condition());
    }
}
