package org.omnomnom.dnd.sim.domain.combat;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.omnomnom.dnd.sim.domain.combat.AttackResolver.AttackParams;
import org.omnomnom.dnd.sim.domain.combat.AttackResolver.AttackResult;
import org.omnomnom.dnd.sim.domain.combat.Cast.Outcome;
import org.omnomnom.dnd.sim.domain.combat.spell.Spell;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellKind;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.rng.Rng;

/** The attack rolls of a spell that makes them (Fire Bolt, Scorching Ray, Eldritch Blast): whom each goes at and what it deals. */
final class SpellAttacks {

    private final FightContext ctx;
    private final Rolls rolls;
    private final DamageApplier applier;
    private final Riders riders;

    SpellAttacks(FightContext ctx, Rolls rolls, DamageApplier applier, Riders riders) {
        this.ctx = ctx;
        this.rolls = rolls;
        this.applier = applier;
        this.riders = riders;
    }

    /**
     * One spell attack for each ray. The seed lets them go at several creatures (Eldritch Blast: "You can direct the beams at
     * the same target or at different ones."; Scorching Ray: "You can hurl them at one target within range or at several."):
     * they go at the target until it drops, and the rest at whoever the caster named for them.
     */
    Outcome make(Cast c, SpellKind.AttackDamage ad) {
        // Beam count: level-based (Eldritch Blast) or the upcast-ray path.
        int rays = ad.beams() == null
                ? Spell.raysAt(ad, c.slotLevel(), Math.max(1, c.spell().level()))
                : ad.beams().applyAsInt(c.self().level());
        Dice damage = ad.damage().at(c.slotLevel(), c.self().level());
        // Agonizing Blast adds the caster's spell modifier to each beam's damage.
        int perBeamBonus = ad.addSpellMod() ? c.spellMod() : 0;
        Dealt total = Dealt.NOTHING;
        Set<Combatant> hit = new HashSet<>();
        Optional<Combatant> at = Optional.of(c.target());
        // A caster that what it killed has struck down in its turn casts no more rays.
        for (int ray = 0; ray < rays && at.isPresent() && Conditions.canAct(c.self()); ray++) {
            Dealt dealt = fireRay(c, at.get(), ad, damage, perBeamBonus, ray);
            total = total.plus(dealt);
            if (dealt.damage() > 0) {
                hit.add(at.get());
            }
            at = at.filter(Combatant::isInTheFight).or(() -> nextTarget(c));
        }
        return new Outcome(total, 0, hit.size());
    }

    /** Whom the next ray goes at when the creature the last one went at is down: the first the caster named that it can hit. */
    private Optional<Combatant> nextTarget(Cast c) {
        return c.at().thenAt().stream()
                .filter(next -> next.isInTheFight() && next.side() != c.self().side() && !c.self().isCharmedBy(next) && ctx.distanceFt(c.self(), next) <= c.spell().rangeFt())
                .findFirst();
    }

    /**
     * One spell attack roll; what it did on a hit, else nothing. Every spell with an attack roll is a ranged spell attack in the
     * seed, so an enemy beside the caster hinders it; a melee spell attack would have to say so of itself.
     */
    private Dealt fireRay(Cast c, Combatant target, SpellKind.AttackDamage ad, Dice damage, int perBeamBonus, int ray) {
        Combatant self = c.self();
        if (target.isProofAgainstMagic()) {
            ctx.missed(self.id(), target.id());
            return Dealt.NOTHING;
        }
        String tag = c.spell().id() + ":" + target.id() + ":" + ray;
        AttackBoosts boosts = rolls.attackBoosts(self, tag);
        var atkStream = ctx.rng().stream(self.id() + ":" + c.spell().id() + ":" + target.id() + ":atk:" + ray);
        AttackResult result = AttackResolver.resolveAttack(atkStream, AttackParams.of(
                        self.spellAttackBonus() + boosts.total() - rolls.offAttack(self, tag), target.effectiveAc())
                .withAdvantage(rolls.attackCircumstances(self, target).and(rolls.rangedInCloseCombat(self)).net())
                .withRerollsOnes(self.rerollsOnes()));
        // A spell attack is made at range: no Parry turns it. A Critical Hit hits whatever the Armor Class.
        Optional<Spell> ward = result.hit() && !result.crit() ? applier.reactions().wardAgainst(target, result.total()) : Optional.empty();
        if (!result.hit() || ward.isPresent()) {
            ctx.missed(self.id(), target.id());
            boosts.log(ctx, self, 0);
            ward.ifPresent(spell -> applier.reactions().putUp(target, spell));
            return Dealt.NOTHING;
        }
        int raw = damage.roll(c.damageStream());
        if (result.crit()) {
            raw += damage.withoutBonus().roll(c.damageStream());
        }
        List<Damage.Component> rolled = new ArrayList<>();
        rolled.add(new Damage.Component(ad.damageType(), raw + perBeamBonus));
        Marks.extraDamage(self, target).ifPresent(mark -> rolled.add(markDamage(c, mark, result.crit())));
        rolled.addAll(gifts(c, target, result.crit(), ray));
        AttackBoosts judged = boosts.judgedBy(result, total -> applier.reactions().letsThrough(target, AttackKind.RANGED, total));
        DamageApplier.Landed landed = applier.landHit(self, target, new Damage(rolled, result.crit()).less(rolls.offDamage(self, tag)));
        judged.log(ctx, self, landed.toDealt().taken());
        Dealt dealt = applier.followUp(self, target, landed);
        if (dealt.damage() > 0 && target.isConscious()) {
            bringsBesides(self, target);
        }
        return dealt;
    }

    /** What the caster's features add to a ray that hit, from a stream of their own so that the ray's dice stay what they were. */
    private List<Damage.Component> gifts(Cast c, Combatant target, boolean crit, int ray) {
        Combatant self = c.self();
        List<ExtraDamage> gifts = self.features().stream().flatMap(f -> f.onSpellHit(self, target).stream()).toList();
        if (gifts.isEmpty()) {
            return List.of();
        }
        Rng stream = ctx.rng().stream(self.id() + ":" + c.spell().id() + ":" + target.id() + ":gift:" + ray);
        return gifts.stream()
                .map(gift -> new Damage.Component(
                        gift.type(), gift.damage().roll(stream) + (crit ? gift.damage().withoutBonus().roll(stream) : 0)))
                .toList();
    }

    private void bringsBesides(Combatant self, Combatant target) {
        for (Feature f : self.features()) {
            f.onSpellHitThatHurt(self, target)
                    .ifPresent(effect -> new FeatureHits(ctx, riders, rolls, applier.concentration()).onHit(self, target, f, effect));
        }
    }

    /** What the caster's mark on the target adds to a spell attack that hit it: its dice, twice on a critical hit. */
    private static Damage.Component markDamage(Cast c, ExtraDamage mark, boolean crit) {
        int raw = mark.damage().roll(c.damageStream()) + (crit ? mark.damage().withoutBonus().roll(c.damageStream()) : 0);
        return new Damage.Component(mark.type(), raw);
    }
}
