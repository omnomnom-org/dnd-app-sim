package org.omnomnom.dnd.sim.domain.combat.spell;

import java.util.function.IntUnaryOperator;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.dice.Dice;

/**
 * The mechanical kinds of spell the engine can resolve. Spell numbers are authored data (never parsed), as in the
 * upstream effect-format spec. Nullable components mean "absent".
 */
public sealed interface SpellKind {

    /**
     * A spell attack per ray (Fire Bolt, Scorching Ray, Eldritch Blast).
     *
     * @param rays separate spell attacks at the spell's base level (Scorching Ray fires several)
     * @param raysPerUpcast extra rays per slot level above the spell's base level
     * @param beams beam count as a function of caster level, overriding {@code rays} (Eldritch Blast); may be null
     * @param addSpellMod add the caster's spellcasting modifier to each attack's damage (Agonizing Blast)
     */
    record AttackDamage(
            DamageScaling damage,
            DamageType damageType,
            int rays,
            int raysPerUpcast,
            IntUnaryOperator beams,
            boolean addSpellMod)
            implements SpellKind {

        public static AttackDamage of(DamageScaling damage, DamageType damageType) {
            return new AttackDamage(damage, damageType, 1, 0, null, false);
        }

        public AttackDamage withRays(int v) {
            return new AttackDamage(damage, damageType, v, raysPerUpcast, beams, addSpellMod);
        }

        public AttackDamage withRaysPerUpcast(int v) {
            return new AttackDamage(damage, damageType, rays, v, beams, addSpellMod);
        }

        public AttackDamage withBeams(IntUnaryOperator v) {
            return new AttackDamage(damage, damageType, rays, raysPerUpcast, v, addSpellMod);
        }

        public AttackDamage withAddSpellMod(boolean v) {
            return new AttackDamage(damage, damageType, rays, raysPerUpcast, beams, v);
        }
    }

    enum OnSuccess {
        HALF,
        NONE
    }

    /**
     * Save-or-take-damage (Fireball, Burning Hands, Moonbeam, Vicious Mockery).
     *
     * @param aoeRadiusFt if non-null, an area effect hitting every enemy within this radius of the point
     * @param selfOrigin the area is centered on the caster rather than a chosen point
     * @param hindersNextAttack a creature that fails the save has Disadvantage on the next attack roll it makes before
     *     the end of its next turn (Vicious Mockery)
     */
    record SaveDamage(
            Ability save,
            DamageScaling damage,
            DamageType damageType,
            OnSuccess onSuccess,
            Integer aoeRadiusFt,
            boolean selfOrigin,
            boolean hindersNextAttack)
            implements SpellKind {

        public static SaveDamage of(Ability save, DamageScaling damage, DamageType damageType, OnSuccess onSuccess) {
            return new SaveDamage(save, damage, damageType, onSuccess, null, false, false);
        }

        public SaveDamage withAoe(int radiusFt, boolean selfOrigin) {
            return new SaveDamage(save, damage, damageType, onSuccess, radiusFt, selfOrigin, hindersNextAttack);
        }

        /** The same spell, which also hinders the next attack roll of a creature that fails its save. */
        public SaveDamage hinderingTheNextAttack() {
            return new SaveDamage(save, damage, damageType, onSuccess, aoeRadiusFt, selfOrigin, true);
        }
    }

    /** Healing (Cure Wounds, Healing Word). */
    record Heal(DamageScaling dice, boolean addSpellMod) implements SpellKind {}

    /**
     * Save-or-condition (Hold Person, Hypnotic Pattern).
     *
     * @param rounds duration in rounds (a minute is 10 rounds)
     * @param repeatSaveEndsEffect the victim repeats the save at the end of its turns to end the effect
     * @param aoeRadiusFt area control hitting every enemy within this radius of the aim point; may be null
     * @param onlyType restrict to a creature type (Hold Person: Humanoid); may be null
     * @param carrier the condition the effect is delivered through when that is not {@code condition} itself
     *     (Hypnotic Pattern incapacitates a creature by charming it); a creature immune to it is unaffected; may be null
     * @param endsOnDamage the effect ends for a creature that takes any damage (Hypnotic Pattern)
     * @param endsOnWaking somebody else can end the effect for a creature with an action (Hypnotic Pattern)
     * @param speedZero a creature under the effect has a Speed of 0 (Hypnotic Pattern)
     */
    record Control(
            Ability save,
            Condition condition,
            int rounds,
            boolean repeatSaveEndsEffect,
            Integer aoeRadiusFt,
            String onlyType,
            Condition carrier,
            boolean endsOnDamage,
            boolean endsOnWaking,
            boolean speedZero)
            implements SpellKind {

        /** A control effect that damage does not end and that leaves the creature's Speed as its condition has it. */
        public Control(
                Ability save, Condition condition, int rounds, boolean repeatSaveEndsEffect, Integer aoeRadiusFt, String onlyType,
                Condition carrier) {
            this(save, condition, rounds, repeatSaveEndsEffect, aoeRadiusFt, onlyType, carrier, false, false, false);
        }

        /** A control effect delivered through its own condition. */
        public Control(
                Ability save, Condition condition, int rounds, boolean repeatSaveEndsEffect, Integer aoeRadiusFt, String onlyType) {
            this(save, condition, rounds, repeatSaveEndsEffect, aoeRadiusFt, onlyType, null);
        }

        /** The same effect, ended for a creature by any damage it takes. */
        public Control endingOnDamage() {
            return new Control(save, condition, rounds, repeatSaveEndsEffect, aoeRadiusFt, onlyType, carrier, true, endsOnWaking, speedZero);
        }

        /** The same effect, which somebody else can end for a creature with an action. */
        public Control endingOnWaking() {
            return new Control(save, condition, rounds, repeatSaveEndsEffect, aoeRadiusFt, onlyType, carrier, endsOnDamage, true, speedZero);
        }

        /** The same effect, holding the Speed of a creature under it at 0. */
        public Control withSpeedZero() {
            return new Control(save, condition, rounds, repeatSaveEndsEffect, aoeRadiusFt, onlyType, carrier, endsOnDamage, endsOnWaking, true);
        }
    }

    /**
     * A mark on one enemy (Hunter's Mark, Hex). While the caster concentrates on it, every hit it lands on that creature
     * with an attack roll deals extra damage; when the creature drops to 0 Hit Points the caster can move the mark to
     * another for a Bonus Action.
     *
     * @param extraDamage the dice each hit adds; a critical hit doubles them
     * @param movedOnALaterTurnOnly the mark cannot be moved on the turn on which its creature dropped (Hex)
     */
    record Mark(Dice extraDamage, DamageType damageType, boolean movedOnALaterTurnOnly) implements SpellKind {}

    /**
     * A beneficial effect placed on allies for a duration (Bless, Haste). Each modifier is optional so one kind
     * covers roll-rider buffs (Bless) and action/defence buffs (Haste).
     *
     * @param buffId stable id so applying the same buff twice refreshes instead of stacking
     * @param maxTargets how many allies the cast can cover (Bless 3, Haste 1), nearest first
     * @param attackBonusDice dice added to the recipient's attack rolls, rolled per attack; may be null
     * @param saveBonusDice dice added to the recipient's saving throws; may be null
     * @param acBonus flat bonus to Armor Class (Haste: +2)
     * @param extraAttackAction grants one extra action usable only for a single weapon attack (Haste)
     * @param endsInLethargy when the buff ends, whatever ends it, its bearer is Incapacitated with a Speed of 0 until the end
     *     of its next turn (Haste)
     */
    record Buff(
            String buffId,
            int maxTargets,
            int rounds,
            Dice attackBonusDice,
            Dice saveBonusDice,
            int acBonus,
            boolean extraAttackAction,
            boolean endsInLethargy)
            implements SpellKind {

        /** A buff that is over when it ends. */
        public Buff(
                String buffId, int maxTargets, int rounds, Dice attackBonusDice, Dice saveBonusDice, int acBonus, boolean extraAttackAction) {
            this(buffId, maxTargets, rounds, attackBonusDice, saveBonusDice, acBonus, extraAttackAction, false);
        }

        /** The same buff, whose end leaves its bearer Incapacitated with a Speed of 0 for a turn. */
        public Buff endingInLethargy() {
            return new Buff(buffId, maxTargets, rounds, attackBonusDice, saveBonusDice, acBonus, extraAttackAction, true);
        }
    }

    /**
     * A ward that its caster puts up about itself, as a Reaction, when an attack roll hits it (Shield). It counts against that attack
     * as well, and lasts to the start of the caster's next turn.
     *
     * @param acBonus bonus to Armor Class
     */
    record Ward(int acBonus) implements SpellKind {}
}
