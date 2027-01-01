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
 * inert targets, damage (dice doubled on a crit), mitigation, application, save-or-condition riders on a hit, and what the
 * mastery property of the weapon adds ({@link WeaponMasteries}).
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

    /** An attack that was made: whether it hit, and what it did. A hit of which nothing is left (a Deflect Attacks) is one all the same. */
    record Blow(boolean hit, Dealt dealt) {
        private static final Blow MISS = new Blow(false, Dealt.NOTHING);
    }

    /** The id of the buff that gives one more attack a turn. */
    private static final String HASTE = "haste";

    private final FightContext ctx;
    private final Rolls rolls;
    private final DamageApplier damage;
    private final Riders riders;
    private final HitReactions reactions;
    private final WeaponMasteries masteries;

    WeaponAttackResolver(FightContext ctx, Rolls rolls, DamageApplier damage, Riders riders) {
        this.ctx = ctx;
        this.rolls = rolls;
        this.damage = damage;
        this.riders = riders;
        this.reactions = damage.reactions();
        this.masteries = new WeaponMasteries(ctx, rolls, damage, riders);
    }

    /**
     * An attack of the attacker's own turn: the damage dealt (0 on a miss), or empty if there was none.
     *
     * @param ofHaste whether Haste gives this attack, which is then logged as worth what it took to whoever cast the spell
     */
    OptionalInt attackOnItsTurn(Combatant self, Combatant target, AttackProfile profile, TurnResources turn, boolean ofHaste) {
        // Asked before the blow, which may end the spell that gave it: a death burst can down the caster.
        String hastedBy = ofHaste ? self.buffSourceFor(HASTE) : null;
        Optional<Dealt> dealt = blow(self, target, profile, Source.ACTION, turn).map(Blow::dealt);
        if (dealt.isEmpty()) {
            return OptionalInt.empty();
        }
        if (hastedBy != null) {
            ctx.log(new CombatEvent.BuffBoost(hastedBy, HASTE, self.id(), 1, dealt.get().taken()));
        }
        return OptionalInt.of(dealt.get().damage());
    }

    /** What an attack did that is made outside the attacker's own turn: a reaction, a legendary action. As {@link #blow}. */
    Optional<Dealt> resolve(Combatant self, Combatant target, AttackProfile profile, Source source) {
        return blow(self, target, profile, source).map(Blow::dealt);
    }

    /** An attack made outside the attacker's own turn. */
    Optional<Blow> blow(Combatant self, Combatant target, AttackProfile profile, Source source) {
        return blow(self, target, profile, source, null);
    }

    /**
     * The attack as it was made (nothing done on a miss, but by a spell that hurts all the same), or empty if the target is out of
     * range, held in a way that spares it this attack, or has charmed the attacker. A spell misses a creature proof against magic
     * without a roll.
     *
     * @param turn the attacker's own turn, of which a rider on the hit may spend something; null outside it
     */
    Optional<Blow> blow(Combatant self, Combatant target, AttackProfile profile, Source source, TurnResources turn) {
        return counted(self, target, masteries.chosen(target, profile), source, turn, "");
    }

    /** One attack: what it takes is done by its weapon, and a roll with a weapon is one use of it. */
    private Optional<Blow> counted(
            Combatant self, Combatant target, AttackProfile profile, Source source, TurnResources turn, String mark) {
        Optional<Blow> made =
                ctx.under(self.id(), profile.name(), false, () -> strike(self, target, profile, source, turn, mark));
        // The rolls of a spell are one use of it, which the event of the cast tells of.
        if (made.isPresent() && source != Source.SPELL) {
            ctx.used(self.id(), profile.name(), false);
        }
        return made;
    }

    /** @param mark what keeps the dice of a further attack that a hit brings apart from those of the attacks paid for */
    private Optional<Blow> strike(
            Combatant self, Combatant target, AttackProfile profile, Source source, TurnResources turn, String mark) {
        int dist = ctx.distanceFt(self, target);
        Optional<Circumstances> range = rangeCircumstances(self, profile, dist);
        if (range.isEmpty() || target.isSparedFrom(self, profile) || self.isCharmedBy(target)) {
            return Optional.empty();
        }
        if (source != Source.OPPORTUNITY) {
            ctx.aimed(self.id(), target.id());
        }
        if (turn != null) {
            self.draw(profile);
        }
        if (profile.isASpell() && target.isProofAgainstMagic()) {
            ctx.missed(self.id(), target.id());
            return Optional.of(missed(self, target, profile));
        }

        boolean within5 = dist <= 5;
        AttackSituation situation = situation(self, target, turn);
        OutgoingAttackMods mods = OutgoingAttackMods.of(self, target, profile, situation);
        // Every source of Advantage and Disadvantage is in before the two are netted, once.
        Advantage adv = rolls.attackCircumstances(self, target).and(range.get()).and(mods.circumstances())
                .and(rolls.hinderedStrength(self, profile)).net();

        String tag = profile.name() + mark + ":" + target.id();
        AttackBoosts boosts = rolls.attackBoosts(self, tag);
        int dice = boosts.total() - rolls.offAttack(self, tag);
        String label = self.id() + ":" + tag;
        AttackParams params = new AttackParams(profile.attackBonus() + mods.toHit() + dice, target.effectiveAc(), adv,
                profile.critRangeOrDefault(), self.rerollsOnes());
        AttackResult result = rolled(self, params, label, source, turn);
        damage.rolledAgainstBy(self);

        // A d20 in the critical range hits whatever the Armor Class.
        boolean turned = result.hit() && !result.crit() && !reactions.letsThrough(target, profile.kind(), result.total());
        if (!result.hit() || turned) {
            boosts.log(ctx, self, 0);
            if (turned) {
                turnedAside(target, self, profile.kind(), result.total());
            }
            ctx.missed(self.id(), target.id());
            return Optional.of(rolledAMiss(self, target, profile, source, result.d20()));
        }

        // Judged before the damage lands: a target that drops, or uses its Reaction on the damage, can parry nothing.
        AttackBoosts judged = boosts.judgedBy(result, total -> reactions.letsThrough(target, profile.kind(), total));
        target.learnsMagicOf(self, profile);
        boolean crit = result.crit() || Conditions.isAutoCritTarget(target, within5);
        WeaponHit hit = new WeaponHit(self, target, profile, crit, adv, situation, source, turn);
        DamageApplier.Landed landed =
                damage.landHit(self, target, hit.rollDamage(ctx, label).less(rolls.offDamage(self, tag)));
        Dealt dealt = landed.toDealt();
        judged.log(ctx, self, dealt.taken());
        if (source == Source.ACTION) {
            ctx.log(new CombatEvent.Attack(
                    self.id(), target.id(), profile.name(), result.d20(), true, crit, dealt.damage(), dealt.taken()));
        }
        damage.settle(self, target, landed);

        hit.takeEffect(ctx, rolls, riders, damage.concentration(), dealt.damage());
        masteries.afterAHit(hit, dealt);
        masteries.cleavedInto(self, target, profile).ifPresent(second -> cleave(self, second, profile, source, turn));
        return Optional.of(new Blow(true, dealt));
    }

    /** An attack that its roll, or what the target did against the roll, has made miss. Graze hurts all the same. */
    private Blow rolledAMiss(Combatant self, Combatant target, AttackProfile profile, Source source, int d20) {
        Optional<DamageApplier.Landed> grazed = masteries.graze(self, target, profile);
        Dealt dealt = grazed.map(DamageApplier.Landed::toDealt).orElse(Dealt.NOTHING);
        if (source == Source.ACTION) {
            ctx.log(new CombatEvent.Attack(
                    self.id(), target.id(), profile.name(), d20, false, false, dealt.damage(), dealt.taken()));
        }
        grazed.ifPresent(landed -> damage.followUp(self, target, landed));
        Blow made = missed(self, target, profile);
        return grazed.isPresent() ? new Blow(false, dealt) : made;
    }

    /**
     * The further attack of a Cleave. It costs nothing. One made outside the attacker's turn is logged here: whoever asked for
     * the first logs that one alone.
     */
    private void cleave(Combatant self, Combatant second, AttackProfile profile, Source source, TurnResources turn) {
        AttackProfile further = masteries.chosen(second, masteries.ofCleave(self, profile));
        Optional<Blow> made = counted(self, second, further, source, turn, ":cleave");
        if (source == Source.OPPORTUNITY) {
            made.ifPresent(blow -> ctx.log(new CombatEvent.Opportunity(
                    self.id(), second.id(), blow.hit(), blow.dealt().damage(), blow.dealt().taken())));
        }
    }

    /**
     * The attack roll. One that misses with the last attack of a turn of its own may be rolled again
     * ({@link Rolls#againAfterAMiss}).
     */
    private AttackResult rolled(Combatant self, AttackParams params, String label, Source source, TurnResources turn) {
        AttackResult first = AttackResolver.resolveAttack(ctx.rng().stream(label), params);
        if (first.hit() || source != Source.ACTION || turn == null || turn.hasAnotherAttack(self)) {
            return first;
        }
        return rolls.againAfterAMiss(self, params, label).orElse(first);
    }

    /**
     * What an attack that missed does all the same. The attacker may learn from it (Studied Attacks); and only a spell still hurts: "On a
     * miss, the arrow splashes the target with acid for half as much of the initial damage only." One that the target has turned
     * into a miss is one.
     */
    private Blow missed(Combatant self, Combatant target, AttackProfile profile) {
        for (Feature f : self.features()) {
            f.onMiss(self).ifPresent(effect -> riders.impose(target, effect));
        }
        if (!profile.hurtsOnAMiss()) {
            return Blow.MISS;
        }
        Damage rolled = profile.rollDamage(ctx.rng().stream(self.id() + ":" + profile.name() + ":" + target.id() + ":dmg"));
        return new Blow(false, damage.deal(self, target, rolled.less(offDamage(self, target, profile)).halved()));
    }

    private int offDamage(Combatant self, Combatant target, AttackProfile profile) {
        return rolls.offDamage(self, profile.name() + ":" + target.id());
    }

    /** The target turns the hit into a miss, by the first way it has: it parries, or casts a spell. */
    private void turnedAside(Combatant target, Combatant attacker, AttackKind kind, int total) {
        reactions.parryAgainst(target, kind, total).ifPresentOrElse(
                parry -> parried(target, attacker, parry),
                () -> reactions.wardAgainst(target, total).ifPresent(ward -> reactions.putUp(target, ward)));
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
}
