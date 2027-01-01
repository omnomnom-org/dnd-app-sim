package org.omnomnom.dnd.sim.domain.combat;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.omnomnom.dnd.sim.domain.dice.Advantage;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.rng.Rng;

/**
 * One weapon attack that hit: what its damage is rolled from, what the features and riders of the hit are told, and what they
 * do with it.
 *
 * @param adv the advantage state the attack roll was made with
 * @param situation the moment of the roll
 * @param turn the attacker's own turn; null outside it
 */
record WeaponHit(
        Combatant self, Combatant target, AttackProfile profile, boolean crit, Advantage adv, AttackSituation situation,
        WeaponAttackResolver.Source source, TurnResources turn) {

    /**
     * Primary damage, then each extra rider (the profile's, then the attacker's mark on the target, then those its features
     * add on a hit), each of its own type. A crit doubles the dice of every component but never the flat bonuses. A feature of
     * the attacker may set a lowest face for the weapon's own dice (Great Weapon Fighting); the riders roll as they are.
     * What the attack deals only at certain times comes last, or in place of its own damage.
     *
     * @param tag what the streams of this attack's dice are named by
     */
    Damage rollDamage(FightContext ctx, String tag) {
        Rng stream = ctx.rng().stream(tag + ":dmg");
        List<ExtraDamage> extras = new ArrayList<>(profile.extraDamage());
        Marks.extraDamage(self, target).ifPresent(extras::add);
        OnHitContext onHit = context(ctx);
        Map<String, Span> spells = new LinkedHashMap<>();
        for (Feature f : self.features()) {
            List<ExtraDamage> added = f.onHit(onHit);
            if (!added.isEmpty()) {
                // The weapon's own dice are rolled first, so what an extra rolls stands one behind its place among the extras.
                Span span = new Span(extras.size() + 1, extras.size() + added.size() + 1);
                f.spellOnHit().ifPresent(spell -> spells.put(spell, span));
            }
            extras.addAll(added);
        }

        int minimumFace = 1;
        for (Feature f : self.features()) {
            minimumFace = Math.max(minimumFace, f.minimumWeaponDamageDie(self, profile));
        }
        ExtraDamage own = new ExtraDamage(profile.damage(), profile.typeAgainst(target));
        for (AttackProfile.Conditional now : profile.conditionalDamage()) {
            if (now.when().holds(self, target, situation, adv)) {
                if (now.instead()) {
                    own = now.damage();
                } else {
                    extras.add(now.damage());
                }
            }
        }
        List<Damage.Component> rolled = new ArrayList<>();
        int ownRoll = roll(own.damage(), minimumFace, stream);
        if (self.features().stream().anyMatch(f -> f.rollsWeaponDiceTwice(onHit))) {
            // The second roll has a stream of its own, so that no other die of the fight moves.
            ownRoll = Math.max(ownRoll, roll(own.damage(), minimumFace, ctx.rng().stream(tag + ":dmg-again")));
        }
        rolled.add(new Damage.Component(own.type(), ownRoll));
        for (ExtraDamage extra : extras) {
            rolled.add(new Damage.Component(extra.type(), roll(extra.damage(), 1, stream)));
        }
        Damage damage = new Damage(rolled, crit);
        spells.forEach((spell, span) -> tellOf(ctx, spell, damage, span));
        return damage;
    }

    private record Span(int from, int to) {}

    /** A spell was cast with this hit: it is a use of its own, and its share of the damage is not the weapon's. */
    private void tellOf(FightContext ctx, String spell, Damage all, Span span) {
        Damage its = new Damage(all.components().subList(span.from(), span.to()), crit);
        ctx.used(self.id(), spell, true);
        ctx.deedShares(spell, DamageApplier.wouldDeal(target, its), DamageApplier.wouldDeal(target, all));
    }

    private int roll(Dice dice, int minimumFace, Rng stream) {
        int rolled = dice.roll(stream, minimumFace);
        return crit ? rolled + dice.withoutBonus().roll(stream, minimumFace) : rolled;
    }

    /**
     * What a hit does beyond damage, whatever the attack was made as: the attacker's features that trigger (Stunning
     * Strike), on a target that is still up, then what its stat block gives the attack.
     *
     * @param dealt what of the damage came through
     */
    void takeEffect(FightContext ctx, Rolls rolls, Riders riders, Concentration concentration, int dealt) {
        if (target.isConscious()) {
            FeatureHits hits = new FeatureHits(ctx, riders, rolls, concentration);
            for (Feature f : self.features()) {
                f.onHitEffect(context(ctx)).ifPresent(effect -> hits.onHit(self, target, f, effect));
                if (dealt > 0) {
                    f.onHitThatHurt(context(ctx)).ifPresent(effect -> hits.onHit(self, target, f, effect));
                }
            }
        }
        riders.onHit(self, target, profile, situation);
    }

    /** What a feature is told about the hit; who stands beside the target is looked up at the moment of asking. */
    OnHitContext context(FightContext ctx) {
        return new OnHitContext(self, target, profile, crit, adv, ctx.roster().hasAdjacentAlly(self, target),
                source == WeaponAttackResolver.Source.OPPORTUNITY, turn);
    }
}
