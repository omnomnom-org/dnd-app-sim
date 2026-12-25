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

    /** The id of the buff that gives one more attack a turn. */
    private static final String HASTE = "haste";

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

    /**
     * An attack of the attacker's own turn: the damage dealt (0 on a miss), or empty if there was none.
     *
     * @param ofHaste whether Haste gives this attack, which is then logged as worth what it took to whoever cast the spell
     */
    OptionalInt attackOnItsTurn(Combatant self, Combatant target, AttackProfile profile, TurnResources turn, boolean ofHaste) {
        // Asked before the blow, which may end the spell that gave it: a death burst can down the caster.
        String hastedBy = ofHaste ? self.buffSourceFor(HASTE) : null;
        Optional<Dealt> dealt = resolve(self, target, profile, Source.ACTION, turn);
        if (dealt.isEmpty()) {
            return OptionalInt.empty();
        }
        if (hastedBy != null) {
            ctx.log(new CombatEvent.BuffBoost(hastedBy, HASTE, self.id(), 1, dealt.get().taken()));
        }
        return OptionalInt.of(dealt.get().damage());
    }

    /** An attack made outside the attacker's own turn: a reaction, a legendary action. */
    Optional<Dealt> resolve(Combatant self, Combatant target, AttackProfile profile, Source source) {
        return resolve(self, target, profile, source, null);
    }

    /**
     * What it did (nothing on a miss, but for a spell that hurts all the same), or empty if the target is out of range, held in a
     * way that spares it this attack, or has charmed the attacker. A spell misses a creature proof against magic without a roll.
     *
     * @param turn the attacker's own turn, of which a rider on the hit may spend something; null outside it
     */
    Optional<Dealt> resolve(Combatant self, Combatant target, AttackProfile profile, Source source, TurnResources turn) {
        int dist = ctx.distanceFt(self, target);
        Optional<Circumstances> range = rangeCircumstances(self, profile, dist);
        if (range.isEmpty() || target.isSparedFrom(self, profile) || self.isCharmedBy(target)) {
            return Optional.empty();
        }
        if (profile.isASpell() && target.isProofAgainstMagic()) {
            return Optional.of(missed(self, target, profile));
        }

        boolean within5 = dist <= 5;
        AttackSituation situation = situation(self, target, turn);
        FeatureMods mods = featureMods(self, target, profile, situation);
        // Every source of Advantage and Disadvantage is in before the two are netted, once.
        Advantage adv = rolls.attackCircumstances(self, target).and(range.get()).and(mods.circumstances())
                .and(rolls.hinderedStrength(self, profile)).net();

        String tag = profile.name() + ":" + target.id();
        AttackBoosts boosts = rolls.attackBoosts(self, tag);
        int dice = boosts.total() - rolls.offAttack(self, tag);
        var stream = ctx.rng().stream(self.id() + ":" + profile.name() + ":" + target.id());
        AttackResult result = AttackResolver.resolveAttack(stream,
                new AttackParams(profile.attackBonus() + mods.toHit() + dice, target.effectiveAc(), adv,
                        profile.critRangeOrDefault()));
        damage.rolledAgainstBy(self);

        Optional<Parry> parry = parryOf(target, profile, result);
        if (!result.hit() || parry.isPresent()) {
            boosts.log(ctx, self, 0);
            parry.ifPresent(p -> parried(target, self, p));
            if (source == Source.ACTION) {
                ctx.log(new CombatEvent.Attack(self.id(), target.id(), profile.name(), result.d20(), false, false, 0, 0));
            }
            return Optional.of(missed(self, target, profile));
        }

        // Judged before the damage lands: a target that drops can parry nothing.
        AttackBoosts judged = boosts.judgedBy(result, total -> hitsWith(total, target, profile));
        boolean crit = result.crit() || Conditions.isAutoCritTarget(target, within5);
        WeaponHit hit = new WeaponHit(self, target, profile, crit, adv, situation, source, turn);
        DamageApplier.Landed landed = damage.land(target, hit.rollDamage(ctx).less(offDamage(self, target, profile)));
        Dealt dealt = landed.toDealt();
        judged.log(ctx, self, dealt.taken());
        if (source == Source.ACTION) {
            ctx.log(new CombatEvent.Attack(
                    self.id(), target.id(), profile.name(), result.d20(), true, crit, dealt.damage(), dealt.taken()));
        }
        damage.settle(self, target, landed);

        applyOnHitEffects(hit);
        return Optional.of(dealt);
    }

    /**
     * What an attack that missed does all the same, which only a spell does: "On a miss, the arrow splashes the target with acid
     * for half as much of the initial damage only."
     */
    private Dealt missed(Combatant self, Combatant target, AttackProfile profile) {
        if (!profile.hurtsOnAMiss()) {
            return Dealt.NOTHING;
        }
        Damage rolled = profile.rollDamage(ctx.rng().stream(self.id() + ":" + profile.name() + ":" + target.id() + ":dmg"));
        return damage.deal(self, target, rolled.less(offDamage(self, target, profile)).halved());
    }

    private int offDamage(Combatant self, Combatant target, AttackProfile profile) {
        return rolls.offDamage(self, profile.name() + ":" + target.id());
    }

    /**
     * What the target turns the hit into a miss with, if it can: it parries the first hit that the bonus can turn, and so has
     * no opportunity attack until its next turn; for one that the bonus would not turn it keeps the Reaction. A d20 in the
     * attacker's critical range hits whatever the Armor Class.
     */
    private Optional<Parry> parryOf(Combatant target, AttackProfile profile, AttackResult result) {
        return result.hit() && !result.crit() ? parryAgainst(result.total(), target, profile) : Optional.empty();
    }

    /** The parry that would turn an attack that hits with this total, if the target has one and its Reaction to spend on it. */
    private Optional<Parry> parryAgainst(int total, Combatant target, AttackProfile profile) {
        if (profile.kind() != AttackKind.MELEE || !Conditions.canReact(target) || !ctx.reactions().available(target)) {
            return Optional.empty();
        }
        return target.features().stream().map(Feature::parry).flatMap(Optional::stream)
                .filter(p -> total < target.effectiveAc() + p.acBonus())
                .findFirst();
    }

    /** Whether an attack that is no Critical Hit would hit with this total: it reaches the Armor Class, and no parry turns it. */
    private boolean hitsWith(int total, Combatant target, AttackProfile profile) {
        return total >= target.effectiveAc() && parryAgainst(total, target, profile).isEmpty();
    }

    /**
     * The target parries. The use is logged before the attack is, with what the counterattack dealt. That is made as an
     * opportunity attack is, outside the creature's turn.
     */
    private void parried(Combatant target, Combatant attacker, Parry parry) {
        ctx.reactions().spend(target);
        Optional<Dealt> countered = parry.counter() == null
                ? Optional.empty()
                : resolve(target, attacker, parry.counter(), Source.OPPORTUNITY);
        Dealt back = countered.orElse(Dealt.NOTHING);
        ctx.log(new CombatEvent.AbilityUse(
                target.id(), parry.name(), CombatEvent.AbilityUse.REACTION, countered.isPresent() ? 1 : 0, back.damage(), back.taken()));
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
