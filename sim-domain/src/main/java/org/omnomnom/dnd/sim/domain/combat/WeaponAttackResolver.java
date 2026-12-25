package org.omnomnom.dnd.sim.domain.combat;

import java.util.Optional;
import java.util.OptionalInt;
import org.omnomnom.dnd.sim.domain.combat.AttackResolver.AttackParams;
import org.omnomnom.dnd.sim.domain.combat.AttackResolver.AttackResult;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.dice.Advantage;
import org.omnomnom.dnd.sim.domain.dice.Circumstances;

/**
 * Resolves one weapon attack: range or reach, condition- and feature-derived advantage, the roll, auto-crit against
 * inert targets, damage (dice doubled on a crit), mitigation, application, and save-or-condition riders on a hit.
 */
final class WeaponAttackResolver {

    /**
     * Where a weapon attack came from. Only {@code ACTION} attacks are logged as {@code Attack} events: an opportunity
     * attack, a legendary attack and a spell are logged by whoever asked for them, as events of their own.
     */
    enum Source {
        ACTION,
        /** An attack made as a Reaction, at a creature walking out of reach. */
        OPPORTUNITY,
        /** An attack a boss makes with a legendary action, between other creatures' turns. */
        LEGENDARY,
        /** One roll of a spell that a monster casts, on its turn or with a legendary action. */
        SPELL
    }

    /** What the attacker's features and the attack itself bring to an attack roll, and a flat to-hit bonus. */
    private record FeatureMods(Circumstances circumstances, int toHit) {}

    private final FightContext ctx;
    private final Rolls rolls;
    private final DamageApplier damage;
    private final Riders riders;
    private final LaterDamage later;

    WeaponAttackResolver(FightContext ctx, Rolls rolls, DamageApplier damage, Riders riders, LaterDamage later) {
        this.ctx = ctx;
        this.rolls = rolls;
        this.damage = damage;
        this.riders = riders;
        this.later = later;
    }

    /** An attack made outside the attacker's own turn: a reaction, a legendary action. */
    OptionalInt resolve(Combatant self, Combatant target, AttackProfile profile, Source source) {
        return resolve(self, target, profile, source, null);
    }

    /**
     * Damage dealt (0 on a miss, but for a spell that hurts all the same), or empty if the target is out of range, held in a way
     * that spares it this attack, or has charmed the attacker. A spell misses a creature proof against magic without a roll.
     *
     * @param turn the attacker's own turn, of which a rider on the hit may spend something; null outside it
     */
    OptionalInt resolve(Combatant self, Combatant target, AttackProfile profile, Source source, TurnResources turn) {
        int dist = ctx.distanceFt(self, target);
        Optional<Circumstances> range = rangeCircumstances(self, profile, dist);
        if (range.isEmpty() || target.isSparedFrom(self, profile) || self.isCharmedBy(target)) {
            return OptionalInt.empty();
        }
        if (profile.isASpell() && target.isProofAgainstMagic()) {
            return OptionalInt.of(missed(self, target, profile));
        }

        boolean within5 = dist <= 5;
        AttackSituation situation = situation(self, target, turn);
        FeatureMods mods = featureMods(self, target, profile, situation);
        // Every source of Advantage and Disadvantage is in before the two are netted, once.
        Advantage adv = rolls.attackCircumstances(self, target).and(range.get()).and(mods.circumstances())
                .and(rolls.hinderedStrength(self, profile)).net();

        int dice = rolls.diceOnAttack(self, profile.name() + ":" + target.id());
        var stream = ctx.rng().stream(self.id() + ":" + profile.name() + ":" + target.id());
        AttackResult result = AttackResolver.resolveAttack(stream,
                new AttackParams(profile.attackBonus() + mods.toHit() + dice, target.effectiveAc(), adv,
                        profile.critRangeOrDefault()));
        damage.rolledAgainstBy(self);

        if (!result.hit() || parries(target, self, profile, result)) {
            if (source == Source.ACTION) {
                ctx.log(new CombatEvent.Attack(self.id(), target.id(), profile.name(), result.d20(), false, false, 0));
            }
            return OptionalInt.of(missed(self, target, profile));
        }

        boolean crit = result.crit() || Conditions.isAutoCritTarget(target, within5);
        WeaponHit hit = new WeaponHit(self, target, profile, crit, adv, situation, source, turn);
        DamageApplier.Landed landed = damage.land(target, hit.rollDamage(ctx).less(offDamage(self, target, profile)));
        if (source == Source.ACTION) {
            ctx.log(new CombatEvent.Attack(self.id(), target.id(), profile.name(), result.d20(), true, crit, landed.dealt()));
        }
        damage.settle(self, target, landed);

        applyOnHitEffects(hit);
        if (profile.isASpell()) {
            later.after(self, target, profile.name(), profile.casting().mark());
        }
        return OptionalInt.of(landed.dealt());
    }

    /**
     * What an attack that missed does all the same, which only a spell does: "On a miss, the arrow splashes the target with acid
     * for half as much of the initial damage only." Returns the damage dealt.
     */
    private int missed(Combatant self, Combatant target, AttackProfile profile) {
        if (!profile.isASpell() || !profile.casting().halfOnMiss()) {
            return 0;
        }
        int amount = profile.damage().roll(ctx.rng().stream(self.id() + ":" + profile.name() + ":" + target.id() + ":dmg"));
        return damage.deal(self, target, Damage.of(profile.damageType(), amount).less(offDamage(self, target, profile)).halved());
    }

    private int offDamage(Combatant self, Combatant target, AttackProfile profile) {
        return rolls.offDamage(self, profile.name() + ":" + target.id());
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

    /**
     * What the distances bring to the roll, or empty if the target is out of reach or range: for a ranged attack
     * Disadvantage beyond normal range, and with an enemy beside the attacker.
     */
    private Optional<Circumstances> rangeCircumstances(Combatant self, AttackProfile profile, int dist) {
        if (profile.kind() == AttackKind.MELEE) {
            return dist > profile.reachFtOrDefault() || dist == 0 ? Optional.empty() : Optional.of(Circumstances.NONE);
        }
        int normal = profile.rangeFt() != null ? profile.rangeFt() : 0;
        int max = profile.rangeLongFt() != null ? profile.rangeLongFt() : normal;
        if (dist > max) {
            return Optional.empty();
        }
        return Optional.of(Circumstances.disadvantageIf(dist > normal).and(rolls.rangedInCloseCombat(self)));
    }

    /** The moment of the attack roll, which ends the charge that came before it. */
    private AttackSituation situation(Combatant self, Combatant target, TurnResources turn) {
        int chargedFt = 0;
        if (turn != null) {
            chargedFt = turn.chargedFt(self.position(), target.position(), ctx.grid());
            turn.strikes();
        }
        return new AttackSituation(ctx.roster().hasAdjacentAlly(self, target), target.isHeldBy(self), ctx.round(), chargedFt);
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
     * What a hit does beyond damage, whatever the attack was made as: the attacker's features that trigger (Stunning
     * Strike), on a target that is still up, then what its stat block gives the attack.
     */
    private void applyOnHitEffects(WeaponHit hit) {
        Combatant self = hit.self();
        Combatant target = hit.target();
        if (target.isConscious()) {
            for (Feature f : self.features()) {
                f.onHitEffect(hit.context(ctx)).ifPresent(effect -> riders.onHit(self, target, f, effect));
            }
        }
        riders.onHit(self, target, hit.profile(), hit.situation());
    }
}
