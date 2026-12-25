package org.omnomnom.dnd.sim.domain.combat;

import java.util.HashSet;
import java.util.Optional;
import java.util.Set;
import org.omnomnom.dnd.sim.domain.combat.AttackResolver.AttackParams;
import org.omnomnom.dnd.sim.domain.combat.AttackResolver.AttackResult;
import org.omnomnom.dnd.sim.domain.combat.Cast.Outcome;
import org.omnomnom.dnd.sim.domain.combat.spell.Spell;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellKind;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.dice.Dice;

/** The attack rolls of a spell that makes them (Fire Bolt, Scorching Ray, Eldritch Blast): whom each goes at and what it deals. */
final class SpellAttacks {

    private final FightContext ctx;
    private final Rolls rolls;
    private final DamageApplier applier;

    SpellAttacks(FightContext ctx, Rolls rolls, DamageApplier applier) {
        this.ctx = ctx;
        this.rolls = rolls;
        this.applier = applier;
    }

    /**
     * One spell attack for each ray. The seed lets them go at several creatures (Eldritch Blast: "You can direct the beams at
     * the same target or at different ones."; Scorching Ray: "You can hurl them at one target within range or at several."):
     * they go at the target until it drops, and the rest at whoever the caster named for them.
     */
    Outcome make(Cast c, SpellKind.AttackDamage ad) {
        // Beam count: level-based (Eldritch Blast) or the upcast-ray path.
        int rays = ad.beams() != null
                ? ad.beams().applyAsInt(c.self().level())
                : Spell.raysAt(ad, c.slotLevel(), Math.max(1, c.spell().level()));
        Dice damage = ad.damage().at(c.slotLevel(), c.self().level());
        // Agonizing Blast adds the caster's spell modifier to each beam's damage.
        int perBeamBonus = ad.addSpellMod() ? c.spellMod() : 0;
        int total = 0;
        Set<Combatant> hit = new HashSet<>();
        Optional<Combatant> at = Optional.of(c.target());
        for (int ray = 0; ray < rays && at.isPresent(); ray++) {
            int dealt = fireRay(c, at.get(), ad, damage, perBeamBonus, ray);
            total += dealt;
            if (dealt > 0) {
                hit.add(at.get());
            }
            at = at.filter(Combatant::isConscious).or(() -> nextTarget(c));
        }
        return new Outcome(total, 0, hit.size());
    }

    /** Whom the next ray goes at when the creature the last one went at is down: the first the caster named that it can hit. */
    private Optional<Combatant> nextTarget(Cast c) {
        return c.thenAt().stream()
                .filter(next -> next.isConscious() && next.side() != c.self().side() && ctx.distanceFt(c.self(), next) <= c.spell().rangeFt())
                .findFirst();
    }

    /**
     * One spell attack roll; damage dealt on a hit, else 0. Every spell with an attack roll is a ranged spell attack in the
     * seed, so an enemy beside the caster hinders it; a melee spell attack would have to say so of itself.
     */
    private int fireRay(Cast c, Combatant target, SpellKind.AttackDamage ad, Dice damage, int perBeamBonus, int ray) {
        Combatant self = c.self();
        int buffToHit = rolls.buffAttackBonus(self, c.spell().id() + ":" + target.id() + ":" + ray);
        var atkStream = ctx.rng().stream(self.id() + ":" + c.spell().id() + ":" + target.id() + ":atk:" + ray);
        AttackResult result = AttackResolver.resolveAttack(atkStream, AttackParams.of(
                        self.spellAttackBonus() + buffToHit, target.effectiveAc())
                .withAdvantage(rolls.attackCircumstances(self, target).and(rolls.rangedInCloseCombat(self)).net()));
        if (!result.hit()) {
            return 0;
        }
        int raw = damage.roll(c.damageStream());
        if (result.crit()) {
            raw += damage.withoutBonus().roll(c.damageStream());
        }
        int dealt = mitigated(raw + perBeamBonus, ad.damageType(), target) + markDamage(c, target, result.crit());
        return applier.applySpellDamage(self, target, dealt);
    }

    /** What the caster's mark on the target adds to a spell attack that hit it: its dice, twice on a critical hit; else 0. */
    private static int markDamage(Cast c, Combatant target, boolean crit) {
        ExtraDamage mark = Marks.extraDamage(c.self(), target).orElse(null);
        if (mark == null) {
            return 0;
        }
        int raw = mark.damage().roll(c.damageStream()) + (crit ? mark.damage().withoutBonus().roll(c.damageStream()) : 0);
        return mitigated(raw, mark.type(), target);
    }

    /** Damage of a type as the target takes it, which its features are told of. */
    private static int mitigated(int raw, DamageType type, Combatant target) {
        int dealt = DamageMitigation.applyResponse(raw, target.damageResponseFor(type));
        target.noteDamage(type, dealt);
        return dealt;
    }
}
