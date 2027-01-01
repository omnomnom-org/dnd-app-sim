package org.omnomnom.dnd.sim.domain.combat;

import java.util.Comparator;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Stream;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.core.Size;

/**
 * What the mastery property of a weapon does with an attack that is made with it ({@link AttackProfile#mastery}). What it puts
 * on a creature goes through {@link Riders#impose}, so what a creature is immune to stays off it, and nothing comes upon one that
 * is no longer up.
 */
final class WeaponMasteries {

    /** The names of the effects: two of one property are one effect, so that two Slows take 10 feet off and not 20. */
    private static final String SAP = "mastery-sap";
    private static final String VEX = "mastery-vex";
    private static final String SLOW = "mastery-slow";
    private static final String TOPPLE = "mastery-topple";

    private static final int SLOW_FT = 10;
    private static final int PUSH_FT = 10;
    /** How near the second creature of a Cleave stands to the first. */
    private static final int BESIDE_FT = 5;

    private final FightContext ctx;
    private final Rolls rolls;
    private final DamageApplier damage;
    private final Riders riders;
    /** The moment of the fight ({@link FightContext#moment}) in which each creature last cleaved. */
    private final Map<String, Integer> cleaved = new HashMap<>();

    WeaponMasteries(FightContext ctx, Rolls rolls, DamageApplier damage, Riders riders) {
        this.ctx = ctx;
        this.rolls = rolls;
        this.damage = damage;
        this.riders = riders;
    }

    /**
     * The attack as it is about to be rolled: with the property that the attacker chooses where it may choose. It takes Sap for
     * a target that nothing has sapped yet, and the weapon's own property otherwise.
     */
    AttackProfile chosen(Combatant target, AttackProfile profile) {
        AttackProfile.Wielding wielding = profile.wielding();
        if (wielding == null || !wielding.anyOf().contains(Mastery.SAP) || target.effects().isUnderAny(SAP)) {
            return profile;
        }
        return profile.withMastery(Mastery.SAP);
    }

    /**
     * What a miss deals all the same: by Graze the modifier of the ability that the attack used, and nothing else that adds to
     * damage. The damage has landed and is to be followed up; empty when there is none.
     */
    Optional<DamageApplier.Landed> graze(Combatant self, Combatant target, AttackProfile profile) {
        if (profile.mastery() != Mastery.GRAZE) {
            return Optional.empty();
        }
        int modifier = self.abilities().modifier(profile.wielding().ability());
        return modifier > 0
                ? Optional.of(damage.landWithoutHit(self, target, Damage.of(profile.typeAgainst(target), modifier)))
                : Optional.empty();
    }

    /** What the property does to the target of a hit, after everything else that the hit does. */
    void afterAHit(WeaponHit hit, Dealt dealt) {
        Mastery mastery = hit.profile().mastery();
        if (mastery == null || !hit.target().isConscious()) {
            return;
        }
        boolean hurt = dealt.damage() > 0;
        String wielder = hit.self().id();
        Optional<EffectSpec> laid = switch (mastery) {
            case SAP -> Optional.of(EffectSpec.of(wielder, SAP, Ending.startOfTurnOf(wielder))
                    .limiting(Limits.NONE.withNextAttack(Limits.NextAttack.OWN_WITH_DISADVANTAGE)));
            case SLOW -> Optional.of(EffectSpec.of(wielder, SLOW, Ending.startOfTurnOf(wielder))
                    .limiting(Limits.NONE.withSpeed(new Limits.Speed.Slower(SLOW_FT))))
                    .filter(slowing -> hurt);
            case VEX -> Optional.of(EffectSpec.of(wielder, VEX, Ending.endOfTurnOf(wielder))
                    .limiting(Limits.NONE.withNextAttack(Limits.NextAttack.FROM_ITS_SOURCE_WITH_ADVANTAGE)))
                    .filter(vexing -> hurt);
            case TOPPLE -> {
                topple(hit);
                yield Optional.empty();
            }
            case PUSH -> {
                push(hit);
                yield Optional.empty();
            }
            // Cleave is a second attack and Graze is what a miss does; Nick is not played.
            case CLEAVE, GRAZE, NICK -> Optional.empty();
        };
        laid.ifPresent(effect -> impose(hit, effect));
    }

    private void impose(WeaponHit hit, EffectSpec effect) {
        riders.impose(hit.target(), effect);
    }

    /** A Constitution save against 8, the ability of the attack and the Proficiency Bonus; on a failure the target is Prone. */
    private void topple(WeaponHit hit) {
        Combatant self = hit.self();
        Combatant target = hit.target();
        if (target.hasCondition(Condition.PRONE) || target.isImmuneTo(Condition.PRONE)) {
            return;
        }
        int dc = 8 + self.abilities().modifier(hit.profile().wielding().ability()) + self.proficiencyBonus();
        EffectSpec prone = EffectSpec.of(self.id(), TOPPLE, Ending.OPEN, Condition.PRONE);
        SavingThrow asked = SavingThrow.against(Ability.CON, dc).withAtStake(Stream.of(prone.burden()), target);
        String label = self.id() + ":topple:" + target.id() + Rolls.SAVE_SUFFIX;
        if (!rolls.save(label, target, asked, "topple:" + self.id()).success()) {
            impose(hit, prone);
        }
    }

    /**
     * 10 feet straight away, for a target that is Large or smaller. Only with the last attack of a turn of the attacker's own:
     * one that pushed earlier might put its target out of reach of the attacks it has left, and one that pushed on an
     * Opportunity Attack would move a creature off the path it is walking.
     */
    private void push(WeaponHit hit) {
        Combatant self = hit.self();
        boolean lastOfItsTurn = hit.source() == WeaponAttackResolver.Source.ACTION && hit.turn() != null
                && !hit.turn().hasAnotherAttack(self);
        if (lastOfItsTurn && hit.target().size().compareTo(Size.LARGE) <= 0) {
            riders.push(hit.target(), self, new ForcedMove(ForcedMove.Way.AWAY, PUSH_FT));
        }
    }

    /**
     * The creature that a hit with Cleave goes on to: of the enemies within 5 feet of the first that the attack reaches, the one
     * with the fewest Hit Points. One that damage would free from what holds it is passed over: the Cleave is the wielder's to
     * make or to leave. Once in a turn, whoever's turn it is; an empty answer uses nothing up.
     */
    Optional<Combatant> cleavedInto(Combatant self, Combatant first, AttackProfile profile) {
        if (profile.mastery() != Mastery.CLEAVE || profile.kind() != AttackKind.MELEE || !self.isConscious()
                || Objects.equals(cleaved.get(self.id()), ctx.moment())) {
            return Optional.empty();
        }
        Optional<Combatant> second = ctx.roster().opponentsToFight(self).stream()
                .filter(other -> other != first
                        && ctx.distanceFt(first, other) <= BESIDE_FT
                        && ctx.distanceFt(self, other) <= profile.reachFtOrDefault()
                        && !other.isSparedFrom(self, profile)
                        && !other.heldUntilDamaged())
                .min(Comparator.comparingInt(Combatant::hp));
        second.ifPresent(other -> cleaved.put(self.id(), ctx.moment()));
        return second;
    }

    /** The attack on that second creature: the damage is the weapon's, without the ability modifier unless that is negative. */
    AttackProfile ofCleave(Combatant self, AttackProfile profile) {
        return profile.lessDamage(Math.max(0, self.abilities().modifier(profile.wielding().ability())));
    }
}
