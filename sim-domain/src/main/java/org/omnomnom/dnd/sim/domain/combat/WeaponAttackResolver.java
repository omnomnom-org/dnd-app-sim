package org.omnomnom.dnd.sim.domain.combat;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import org.omnomnom.dnd.sim.domain.combat.AttackResolver.AttackParams;
import org.omnomnom.dnd.sim.domain.combat.AttackResolver.AttackResult;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.dice.Advantage;
import org.omnomnom.dnd.sim.domain.dice.Circumstances;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.rng.Rng;

/**
 * Resolves one weapon attack: range or reach, condition- and feature-derived advantage, the roll, auto-crit against
 * inert targets, damage (dice doubled on a crit), mitigation, application, and save-or-condition riders on a hit.
 */
final class WeaponAttackResolver {

    /**
     * Where a weapon attack came from. Only {@code ACTION} attacks are logged as {@code Attack} events: an opportunity
     * attack and a legendary attack are logged by whoever asked for them, as events of their own.
     */
    enum Source {
        ACTION,
        /** An attack made as a Reaction, at a creature walking out of reach. */
        OPPORTUNITY,
        /** An attack a boss makes with a legendary action, between other creatures' turns. */
        LEGENDARY
    }

    /**
     * One attack that hit, as its riders need to know it.
     *
     * @param adv the advantage state the attack roll was made with
     * @param situation the moment of the roll
     */
    private record Hit(
            Combatant self, Combatant target, AttackProfile profile, boolean crit, Advantage adv, AttackSituation situation,
            Source source, TurnResources turn) {}

    /** What the attacker's features and the attack itself bring to an attack roll, and a flat to-hit bonus. */
    private record FeatureMods(Circumstances circumstances, int toHit) {}

    private final FightContext ctx;
    private final Rolls rolls;
    private final DamageApplier damage;
    private final Riders riders;

    WeaponAttackResolver(FightContext ctx, Rolls rolls, DamageApplier damage, Riders riders) {
        this.ctx = ctx;
        this.rolls = rolls;
        this.damage = damage;
        this.riders = riders;
    }

    /** An attack made outside the attacker's own turn: a reaction, a legendary action. */
    OptionalInt resolve(Combatant self, Combatant target, AttackProfile profile, Source source) {
        return resolve(self, target, profile, source, null);
    }

    /**
     * Damage dealt (0 on a miss), or empty if the target is out of range or held in a way that spares it this attack.
     *
     * @param turn the attacker's own turn, of which a rider on the hit may spend something; null outside it
     */
    OptionalInt resolve(Combatant self, Combatant target, AttackProfile profile, Source source, TurnResources turn) {
        int dist = ctx.distanceFt(self, target);
        Optional<Circumstances> range = rangeCircumstances(profile, dist);
        if (range.isEmpty() || target.isSparedFrom(self, profile)) {
            return OptionalInt.empty();
        }

        boolean within5 = dist <= 5;
        AttackSituation situation = situation(self, target);
        FeatureMods mods = featureMods(self, target, profile, situation);
        // Every source of Advantage and Disadvantage is in before the two are netted, once.
        Advantage adv = rolls.attackCircumstances(self, target).and(range.get()).and(mods.circumstances()).net();

        int buffToHit = rolls.buffAttackBonus(self, profile.name() + ":" + target.id());
        var stream = ctx.rng().stream(self.id() + ":" + profile.name() + ":" + target.id());
        AttackResult result = AttackResolver.resolveAttack(stream,
                new AttackParams(profile.attackBonus() + mods.toHit() + buffToHit, target.effectiveAc(), adv,
                        profile.critRangeOrDefault()));

        if (!result.hit() || parries(target, self, profile, result)) {
            if (source == Source.ACTION) {
                ctx.log(new CombatEvent.Attack(self.id(), target.id(), profile.name(), result.d20(), false, false, 0));
            }
            return OptionalInt.of(0);
        }

        boolean crit = result.crit() || Conditions.isAutoCritTarget(target, within5);
        Hit hit = new Hit(self, target, profile, crit, adv, situation, source, turn);
        DamageApplier.Landed landed = damage.land(target, rollDamage(hit));
        if (source == Source.ACTION) {
            ctx.log(new CombatEvent.Attack(self.id(), target.id(), profile.name(), result.d20(), true, crit, landed.dealt()));
        }
        damage.settle(self, target, landed);

        applyOnHitEffects(hit);
        return OptionalInt.of(landed.dealt());
    }

    /**
     * Whether the target turns the hit into a miss with its Reaction. It parries the first hit that the bonus can turn, and
     * so has no opportunity attack until its next turn; for one that the bonus would not turn it keeps the Reaction. A
     * d20 in the attacker's critical range hits whatever the Armor Class. The use is logged before the attack is, with what
     * the counterattack dealt. That is made as an opportunity attack is, outside the creature's turn.
     */
    private boolean parries(Combatant target, Combatant attacker, AttackProfile profile, AttackResult result) {
        if (result.crit() || profile.kind() != AttackKind.MELEE || !Conditions.canReact(target) || !ctx.reactions().available(target)) {
            return false;
        }
        Optional<Parry> parry = target.features().stream().map(Feature::parry).flatMap(Optional::stream)
                .filter(p -> result.total() < target.effectiveAc() + p.acBonus())
                .findFirst();
        parry.ifPresent(p -> {
            ctx.reactions().spend(target);
            OptionalInt countered = p.counter() == null
                    ? OptionalInt.empty()
                    : resolve(target, attacker, p.counter(), Source.OPPORTUNITY);
            ctx.log(new CombatEvent.AbilityUse(
                    target.id(), p.name(), CombatEvent.AbilityUse.REACTION, countered.isPresent() ? 1 : 0, countered.orElse(0)));
        });
        return parry.isPresent();
    }

    /** What the distance brings to the roll (Disadvantage beyond normal range), or empty if out of reach or range. */
    private static Optional<Circumstances> rangeCircumstances(AttackProfile profile, int dist) {
        if (profile.kind() == AttackKind.MELEE) {
            return dist > profile.reachFtOrDefault() || dist == 0 ? Optional.empty() : Optional.of(Circumstances.NONE);
        }
        int normal = profile.rangeFt() != null ? profile.rangeFt() : 0;
        int max = profile.rangeLongFt() != null ? profile.rangeLongFt() : normal;
        if (dist > max) {
            return Optional.empty();
        }
        return Optional.of(Circumstances.disadvantageIf(dist > normal));
    }

    private AttackSituation situation(Combatant self, Combatant target) {
        boolean held = target.effects().holds().stream().anyMatch(hold -> hold.source().equals(self.id()));
        return new AttackSituation(ctx.roster().hasAdjacentAlly(self, target), held, ctx.round());
    }

    /**
     * What the attack brings of itself ("with Advantage if the target doesn't have all its Hit Points"), what the
     * attacker's features do (Reckless Attack, Pack Tactics), and any flat to-hit bonus.
     */
    private static FeatureMods featureMods(Combatant self, Combatant target, AttackProfile profile, AttackSituation situation) {
        boolean hasAdvantage = profile.advantageWhen() != null && profile.advantageWhen().holds(self, target, situation, Advantage.NORMAL);
        boolean hasDisadvantage = false;
        int toHit = 0;
        for (Feature f : self.features()) {
            OutgoingAttackMods mods = f.outgoingAttack(self, target, profile, situation);
            hasAdvantage |= mods.advantage();
            hasDisadvantage |= mods.disadvantage();
            toHit += mods.toHit();
        }
        return new FeatureMods(new Circumstances(hasAdvantage, hasDisadvantage), toHit);
    }

    /**
     * Primary damage, then each extra rider (the profile's, then those the attacker's features add on a hit), each
     * of its own type. A crit doubles the dice of every component but never the flat bonuses. A feature of
     * the attacker may set a lowest face for the weapon's own dice (Great Weapon Fighting); the riders roll as they are.
     * What the attack deals only at certain times comes last, or in place of its own damage.
     */
    private Damage rollDamage(Hit hit) {
        Combatant self = hit.self();
        Combatant target = hit.target();
        AttackProfile profile = hit.profile();
        boolean crit = hit.crit();
        var dmgStream = ctx.rng().stream(self.id() + ":" + profile.name() + ":" + target.id() + ":dmg");
        List<ExtraDamage> extras = new ArrayList<>(profile.extraDamage());
        OnHitContext onHit = onHitContext(hit);
        for (Feature f : self.features()) {
            extras.addAll(f.onHit(onHit));
        }

        int minimumFace = 1;
        for (Feature f : self.features()) {
            minimumFace = Math.max(minimumFace, f.minimumWeaponDamageDie(self, profile));
        }
        ExtraDamage own = new ExtraDamage(profile.damage(), profile.damageType());
        for (AttackProfile.Conditional now : profile.conditionalDamage()) {
            if (now.when().holds(self, target, hit.situation(), hit.adv())) {
                if (now.instead()) {
                    own = now.damage();
                } else {
                    extras.add(now.damage());
                }
            }
        }
        List<Damage.Component> rolled = new ArrayList<>();
        rolled.add(new Damage.Component(own.type(), roll(own.damage(), minimumFace, crit, dmgStream)));
        for (ExtraDamage extra : extras) {
            rolled.add(new Damage.Component(extra.type(), roll(extra.damage(), 1, crit, dmgStream)));
        }
        return new Damage(rolled, crit);
    }

    private static int roll(Dice dice, int minimumFace, boolean crit, Rng stream) {
        int rolled = dice.roll(stream, minimumFace);
        return crit ? rolled + dice.withoutBonus().roll(stream, minimumFace) : rolled;
    }

    /**
     * What a hit does beyond damage, whatever the attack was made as: the attacker's features that trigger (Stunning
     * Strike), on a target that is still up, then what its stat block gives the attack.
     */
    private void applyOnHitEffects(Hit hit) {
        Combatant self = hit.self();
        Combatant target = hit.target();
        if (target.isConscious()) {
            for (Feature f : self.features()) {
                f.onHitEffect(onHitContext(hit)).ifPresent(effect -> riders.onHit(self, target, f, effect));
            }
        }
        riders.onHit(self, target, hit.profile());
    }

    /** What a feature is told about the hit; who stands beside the target is looked up at the moment of asking. */
    private OnHitContext onHitContext(Hit hit) {
        return new OnHitContext(
                hit.self(), hit.target(), hit.profile(), hit.crit(), hit.adv(),
                ctx.roster().hasAdjacentAlly(hit.self(), hit.target()), hit.source() == Source.OPPORTUNITY, hit.turn());
    }
}
