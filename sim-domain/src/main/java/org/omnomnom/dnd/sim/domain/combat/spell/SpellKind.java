package org.omnomnom.dnd.sim.domain.combat.spell;

import java.util.Set;
import java.util.function.IntUnaryOperator;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.core.Size;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Area;

/**
 * The mechanical kinds of spell the engine can resolve. Spell numbers are authored data (never parsed), as in the
 * upstream effect-format spec. Nullable components mean "absent".
 */
public sealed interface SpellKind {

    /** The area that a spell of this kind covers, each creature in it whoever's side it is on; null for one that is cast at a creature. */
    default Area area() {
        return null;
    }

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
     * Damage of a second kind that comes with that of a spell with a save (Flame Strike's Radiant beside its Fire). It is rolled once for
     * all as the first is, saved against with it, and halved, resisted or shrugged off by its own kind.
     */
    record Also(DamageScaling damage, DamageType type) {}

    /**
     * What a spell with a save still does to a creature that failed it, at the end of that creature's next turn ("and another 5d4 Acid
     * damage at the end of its next turn").
     */
    record Later(Dice damage, DamageType type) {}

    /**
     * The further creatures that a spell cast at one creature goes to ("three bolts then leap from that target"), opponents of the caster
     * that it names. Each saves for itself against the one damage roll.
     *
     * @param fromSlot the slot level at which it goes to {@code count} further ones, one more for each level above it
     * @param withinFt how near the first target each of them has to be; {@link #ANYWHERE_IN_RANGE} for one that has only to be within
     *     the spell's range of the caster ("You can target one additional creature for each spell slot level above 5")
     */
    record FurtherTargets(int fromSlot, int count, int withinFt) {

        /** See {@code withinFt}. */
        public static final int ANYWHERE_IN_RANGE = 0;

        /** How many further creatures a cast from this slot goes to. */
        public int at(int slotLevel) {
            return count + Math.max(0, slotLevel - fromSlot);
        }
    }

    /**
     * What a spell with a save leaves on a creature that failed it and is still up, beside its damage. It is held by the caster's
     * concentration if the spell asks for that.
     *
     * @param condition the condition it has; null for none
     * @param rounds duration in rounds (a minute is 10 rounds)
     * @param repeatSave the creature repeats the save at the end of each of its turns, and a success ends it
     * @param onFailedRepeat what each failure of that repeated save costs, damage of the spell's own kind; null for nothing
     * @param barsSpells the creature cannot cast spells meanwhile (Befuddlement)
     */
    record Lingering(Condition condition, int rounds, boolean repeatSave, Dice onFailedRepeat, boolean barsSpells) {

        /** A condition that the creature shakes off by a repeated save. */
        public static Lingering shakenOff(Condition condition, int rounds) {
            return new Lingering(condition, rounds, true, null, false);
        }

        /** No spells for so many rounds, and no save to shake it off. */
        public static Lingering noSpells(int rounds) {
            return new Lingering(null, rounds, false, null, true);
        }

        /** The same, which costs this each time the repeated save fails. */
        public Lingering hurtingOnAFailedRepeat(Dice dice) {
            return new Lingering(condition, rounds, repeatSave, dice, barsSpells);
        }

        /**
         * Whether the creature is kept from what it would do: it casts no spells, or it has a condition other than Blinded, with
         * which it fights on.
         */
        public boolean holdsBack() {
            return barsSpells || (condition != null && condition != Condition.BLINDED);
        }
    }

    /**
     * What a spell with a save has beyond one kind of damage. Each of them may be absent (null).
     *
     * @param failsIt the creature type that fails the save without a roll (Blight: "A Plant creature automatically fails the save")
     * @param onFail what stays with a creature that failed its save
     * @param choosesWhom the caster chooses who in the area is in the spell ("Each creature of your choice"), so no friend is
     */
    record Extras(Also also, Later later, FurtherTargets targets, String failsIt, Lingering onFail, boolean choosesWhom) {

        static final Extras NONE = new Extras(null, null, null, null, null, false);
    }

    /**
     * Save-or-take-damage (Fireball, Burning Hands, Moonbeam, Vicious Mockery).
     *
     * @param area what it covers, from the caster (a cone) or about a point it chooses (a sphere); null for a spell at one creature
     * @param hindersNextAttack a creature that fails the save has Disadvantage on the next attack roll it makes before
     *     the end of its next turn (Vicious Mockery)
     * @param extras what else it has; further targets only for a spell without an area
     */
    record SaveDamage(
            Ability save,
            DamageScaling damage,
            DamageType damageType,
            OnSuccess onSuccess,
            Area area,
            boolean hindersNextAttack,
            Extras extras)
            implements SpellKind {

        public SaveDamage {
            if (area != null && extras.targets() != null) {
                throw new IllegalArgumentException("a spell with an area goes to no further targets");
            }
        }

        /** A spell with nothing beyond its damage. */
        public SaveDamage(
                Ability save, DamageScaling damage, DamageType damageType, OnSuccess onSuccess, Area area, boolean hindersNextAttack) {
            this(save, damage, damageType, onSuccess, area, hindersNextAttack, Extras.NONE);
        }

        public static SaveDamage of(Ability save, DamageScaling damage, DamageType damageType, OnSuccess onSuccess) {
            return new SaveDamage(save, damage, damageType, onSuccess, null, false);
        }

        public SaveDamage over(Area v) {
            return new SaveDamage(save, damage, damageType, onSuccess, v, hindersNextAttack, extras);
        }

        /** The same spell, which also hinders the next attack roll of a creature that fails its save. */
        public SaveDamage hinderingTheNextAttack() {
            return new SaveDamage(save, damage, damageType, onSuccess, area, true, extras);
        }

        /** The second kind of damage that comes with the first; null for none. */
        public Also also() {
            return extras.also();
        }

        /** What it still does to a creature that failed its save; null for a spell that is over at once. */
        public Later later() {
            return extras.later();
        }

        /** The further creatures it goes to; null for a spell that goes to one creature or covers an area. */
        public FurtherTargets targets() {
            return extras.targets();
        }

        /** Whether a creature of this type fails the save without a roll; the type may be null, for one that has none. */
        public boolean isFailedByEvery(String creatureType) {
            return extras.failsIt() != null && extras.failsIt().equals(creatureType);
        }

        /** The same spell with a second kind of damage. */
        public SaveDamage alsoDealing(DamageScaling dice, DamageType type) {
            return with(new Extras(new Also(dice, type), later(), targets(), extras.failsIt(), onFail(), choosesWhom()));
        }

        /** The same spell, which hurts a creature that failed its save once more at the end of its next turn. */
        public SaveDamage dealingLater(Dice dice, DamageType type) {
            return with(new Extras(also(), new Later(dice, type), targets(), extras.failsIt(), onFail(), choosesWhom()));
        }

        /** The same spell, which goes on from its target to further ones ({@link FurtherTargets}). */
        public SaveDamage leapingTo(int fromSlot, int count, int withinFt) {
            return with(new Extras(also(), later(), new FurtherTargets(fromSlot, count, withinFt), extras.failsIt(), onFail(), choosesWhom()));
        }

        /** The same spell, whose save every creature of this type fails. */
        public SaveDamage failedByEvery(String creatureType) {
            return with(new Extras(also(), later(), targets(), creatureType, onFail(), choosesWhom()));
        }

        /** What stays with a creature that failed its save; null for a spell that leaves nothing. */
        public Lingering onFail() {
            return extras.onFail();
        }

        /** Whether the caster chooses who in the area is in the spell. */
        public boolean choosesWhom() {
            return extras.choosesWhom();
        }

        /** The same spell, which leaves this on a creature that failed its save. */
        public SaveDamage leaving(Lingering what) {
            return with(new Extras(also(), later(), targets(), extras.failsIt(), what, choosesWhom()));
        }

        /** The same spell, whose caster chooses who in the area is in it. */
        public SaveDamage choosingWhom() {
            return with(new Extras(also(), later(), targets(), extras.failsIt(), onFail(), true));
        }

        private SaveDamage with(Extras more) {
            return new SaveDamage(save, damage, damageType, onSuccess, area, hindersNextAttack, more);
        }
    }

    /**
     * Healing (Cure Wounds, Healing Word, Mass Healing Word, Heal, Mass Heal).
     *
     * @param dice what it restores; an amount without a roll is written as dice of no dice ({@code Dice.of(0, 1, 70)})
     * @param several how it goes to more than the creature it is cast at; null for a heal of that one
     * @param ends the conditions that end on whom it reaches; of a heal that is divided, on whom it gives Hit Points
     * @param liftsSpellBar it also ends, on whom it reaches, what keeps a creature from casting spells (Heal, Befuddlement)
     */
    record Heal(DamageScaling dice, boolean addSpellMod, Several several, Set<Condition> ends, boolean liftsSpellBar)
            implements SpellKind {

        public Heal {
            ends = Set.copyOf(ends);
        }

        /** A heal of one creature that ends nothing. */
        public Heal(DamageScaling dice, boolean addSpellMod) {
            this(dice, addSpellMod, null, Set.of(), false);
        }

        /** The same for up to so many creatures, within this radius of a point; 0 for any creatures within range. */
        public Heal toSeveral(int creatures, int withinFt) {
            return new Heal(dice, addSpellMod, new Several(creatures, withinFt, false), ends, liftsSpellBar);
        }

        /** The same amount, divided among any number of creatures within range. */
        public Heal dividedAmongAll() {
            return new Heal(dice, addSpellMod, new Several(Integer.MAX_VALUE, 0, true), ends, liftsSpellBar);
        }

        /** The same, which also ends these conditions. */
        public Heal ending(Condition... conditions) {
            return new Heal(dice, addSpellMod, several, Set.of(conditions), liftsSpellBar);
        }

        /** The same, which also lets its target cast spells again. */
        public Heal liftingSpellBar() {
            return new Heal(dice, addSpellMod, several, ends, true);
        }

        /** Whether it may reach more than the creature it is cast at. */
        public boolean isOfSeveral() {
            return several != null;
        }

        /** Whether what it restores is divided among them. */
        public boolean divided() {
            return several != null && several.divided();
        }
    }

    /**
     * The creatures of a heal of several.
     *
     * @param targets how many it reaches at most, the neediest first
     * @param radiusFt they stand this near to a point within range that the caster picks; 0 when each only has to be within
     *     range itself
     * @param divided the amount is rolled once and divided: each gets what it misses until none is left (Mass Heal)
     */
    record Several(int targets, int radiusFt, boolean divided) {}

    /**
     * Save-or-condition (Hold Person, Hypnotic Pattern).
     *
     * @param rounds duration in rounds (a minute is 10 rounds)
     * @param repeatSaveEndsEffect the victim repeats the save at the end of its turns to end the effect
     * @param area what it covers, about a point the caster chooses; null for a spell at one creature
     * @param onlyType restrict to a creature type (Hold Person: Humanoid); may be null
     * @param carrier the condition the effect is delivered through when that is not {@code condition} itself
     *     (Hypnotic Pattern incapacitates a creature by charming it); a creature that fails its save has both, and {@code condition}
     *     hangs on this one; a creature immune to it is unaffected; may be null
     * @param endsOnDamage the effect ends for a creature that takes any damage (Hypnotic Pattern)
     * @param speedZero a creature under the effect has a Speed of 0 (Hypnotic Pattern)
     * @param holds the spell itself holds whom it takes: they get free with an action and a Strength check, not by a save or by
     *     getting away, and whoever casts it is not caught (Entangle)
     * @param roughens the ground of its area is Difficult Terrain for as long as the spell lasts (Entangle), so that its caster goes on
     *     concentrating on it when nobody is held
     * @param targets the further creatures a spell at one creature goes to (Hold Monster from a higher slot); null for none
     */
    record Control(
            Ability save,
            Condition condition,
            int rounds,
            boolean repeatSaveEndsEffect,
            Area area,
            String onlyType,
            Condition carrier,
            boolean endsOnDamage,
            boolean speedZero,
            boolean holds,
            boolean roughens,
            FurtherTargets targets)
            implements SpellKind {

        public Control {
            if (area != null && targets != null) {
                throw new IllegalArgumentException("a spell with an area goes to no further targets");
            }
            if (area == null && roughens) {
                throw new IllegalArgumentException("only a spell with an area has ground to roughen");
            }
        }

        /** A control effect that damage does not end and that leaves the creature's Speed as its condition has it. */
        public Control(
                Ability save, Condition condition, int rounds, boolean repeatSaveEndsEffect, Area area, String onlyType,
                Condition carrier) {
            this(save, condition, rounds, repeatSaveEndsEffect, area, onlyType, carrier, false, false, false, false, null);
        }

        /** A control effect delivered through its own condition. */
        public Control(
                Ability save, Condition condition, int rounds, boolean repeatSaveEndsEffect, Area area, String onlyType) {
            this(save, condition, rounds, repeatSaveEndsEffect, area, onlyType, null);
        }

        /** The same effect, ended for a creature by any damage it takes. */
        public Control endingOnDamage() {
            return new Control(save, condition, rounds, repeatSaveEndsEffect, area, onlyType, carrier, true, speedZero, holds, roughens, targets);
        }

        /** The same effect, holding the Speed of a creature under it at 0. */
        public Control withSpeedZero() {
            return new Control(save, condition, rounds, repeatSaveEndsEffect, area, onlyType, carrier, endsOnDamage, true, holds, roughens, targets);
        }

        /** The same effect as the hold of a spell ({@code holds}). */
        public Control holding() {
            return new Control(save, condition, rounds, repeatSaveEndsEffect, area, onlyType, carrier, endsOnDamage, speedZero, true, roughens, targets);
        }

        /** The same effect, over ground that is Difficult Terrain while the spell lasts ({@code roughens}). */
        public Control roughening() {
            return new Control(save, condition, rounds, repeatSaveEndsEffect, area, onlyType, carrier, endsOnDamage, speedZero, holds, true,
                    targets);
        }

        /** The same effect, which from a slot above this one goes to one more creature for each level. */
        public Control oneMoreAbove(int slot) {
            FurtherTargets more = new FurtherTargets(slot, 0, FurtherTargets.ANYWHERE_IN_RANGE);
            return new Control(save, condition, rounds, repeatSaveEndsEffect, area, onlyType, carrier, endsOnDamage, speedZero, holds, roughens, more);
        }
    }

    /**
     * A spell of one word at one creature, which asks for no save and makes no attack roll: what it does hangs on the Hit Points the
     * creature has when it is spoken (Power Word Stun, Power Word Kill). Temporary Hit Points are none of them.
     *
     * @param limitHp the Hit Points up to which it does {@code atOrBelow}
     */
    record PowerWord(int limitHp, Word atOrBelow, Word above) implements SpellKind {

        /** What it does to a creature that has these Hit Points. */
        public Word on(int hp) {
            return hp <= limitHp ? atOrBelow : above;
        }

        /** Whether it holds a creature back at any number of Hit Points. */
        public boolean holdsBack() {
            return atOrBelow.holdsBack() || above.holdsBack();
        }
    }

    /** What a word does to the creature it is spoken at. */
    sealed interface Word {

        /** Whether it leaves the creature up and holds it back; a word that only kills or wounds does not. */
        default boolean holdsBack() {
            return true;
        }

        /** The creature dies. It is no damage: nothing that keeps a creature up against damage is asked. */
        record Kills() implements Word {
            @Override
            public boolean holdsBack() {
                return false;
            }
        }

        /**
         * The creature is Stunned until it saves, at the end of one of its turns.
         *
         * @param save the ability of that save
         */
        record Stuns(Ability save) implements Word {}

        /** The creature's Speed is 0 until the start of the caster's next turn. */
        record Halts() implements Word {}

        /** The creature takes damage. */
        record Wounds(Dice damage, DamageType type) implements Word {
            @Override
            public boolean holdsBack() {
                return false;
            }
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
     * @param oneMoreAbove the slot level above which each level adds one to that number; null for the same from any slot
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
            boolean endsInLethargy,
            Integer oneMoreAbove)
            implements SpellKind {

        /** A buff that is over when it ends. */
        public Buff(
                String buffId, int maxTargets, int rounds, Dice attackBonusDice, Dice saveBonusDice, int acBonus, boolean extraAttackAction) {
            this(buffId, maxTargets, rounds, attackBonusDice, saveBonusDice, acBonus, extraAttackAction, false, null);
        }

        /** The same buff, whose end leaves its bearer Incapacitated with a Speed of 0 for a turn. */
        public Buff endingInLethargy() {
            return new Buff(buffId, maxTargets, rounds, attackBonusDice, saveBonusDice, acBonus, extraAttackAction, true, oneMoreAbove);
        }

        /** The same buff, which from a slot above this one covers one more ally for each level. */
        public Buff coveringOneMoreAbove(int slot) {
            return new Buff(buffId, maxTargets, rounds, attackBonusDice, saveBonusDice, acBonus, extraAttackAction, endsInLethargy, slot);
        }

        /** How many allies a cast from this slot covers. */
        public int targetsAt(int slotLevel) {
            return oneMoreAbove == null ? maxTargets : maxTargets + Math.max(0, slotLevel - oneMoreAbove);
        }
    }

    /**
     * A ward that its caster puts up about itself, as a Reaction, when an attack roll hits it (Shield). It counts against that attack
     * as well, and lasts to the start of the caster's next turn.
     *
     * @param acBonus bonus to Armor Class
     */
    record Ward(int acBonus) implements SpellKind {}

    /**
     * A spell cast for a Bonus Action as a weapon hit of the caster's lands, on the creature hit (Ensnaring Strike): that one saves,
     * and on a failure has the condition, held by the spell. No policy casts it as it casts other spells: the feature that comes
     * with it does.
     *
     * @param rounds duration in rounds (a minute is 10 rounds)
     * @param advantageFrom creatures of this size and larger save with Advantage
     * @param ongoing what the creature held takes at the start of each of its turns
     */
    record Strike(Ability save, Condition condition, int rounds, Size advantageFrom, DamageScaling ongoing, DamageType ongoingType)
            implements SpellKind {}

    /**
     * Ground that the spell changes over an area for as long as the caster concentrates on it (Spike Growth): it is Difficult Terrain, and
     * whoever moves into or within it takes damage for every 5 feet travelled, with no save and no attack roll. It catches nobody when it is
     * cast, and hurts whoever walks or is pushed there later, friend or foe.
     *
     * @param damagePer5Ft what each 5 feet travelled into or within the area does
     * @param rounds duration in rounds (10 minutes is 100 rounds)
     */
    record HurtfulGround(Area area, Dice damagePer5Ft, DamageType damageType, int rounds) implements SpellKind {}
}
