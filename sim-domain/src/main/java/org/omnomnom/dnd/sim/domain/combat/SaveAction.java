package org.omnomnom.dnd.sim.domain.combat;

import java.util.ArrayList;
import java.util.List;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.Coded;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Area;
import org.omnomnom.dnd.sim.domain.rng.Rng;

/**
 * An action that forces saving throws, for damage, for what a failed save does to a creature, or for both: a breath
 * weapon, a burst, a gaze, a roar. The creature aims its area at its opponents, everybody the area covers saves against a fixed DC,
 * those of its own side too, and the damage is rolled once and shared.
 *
 * <p>On its creature an action is known by its name: what it has used up, who is immune to it and the random streams
 * it rolls from all go by the name, so a creature's save actions carry different names.
 *
 * @param name the action's name in the stat block; not blank
 * @param cost what the creature pays to use it
 * @param area the shape the creature places
 * @param save the ability the victims save with
 * @param dc the number a saving throw must reach; at least 1
 * @param damage the main damage; null for an action that deals none, which then has something a failed save does
 * @param damageType the type of the main damage; null when there is none
 * @param extraDamage further damage of other types, rolled and saved against together with the main damage
 * @param halfOnSuccess a successful save halves the damage (false: a success takes none)
 * @param immuneOnSuccess a creature that succeeds is immune to this creature's use of this action for the rest of the
 *     fight
 * @param usage how often it can be used
 * @param onFail what a failed save does beyond damage, in the stat block's order
 * @param targetNeeds the state a creature must be in to be a target at all; null for an action that asks for none
 * @param spell the action is a spell of that name that the creature casts; null when it is none
 */
public record SaveAction(
        String name,
        Cost cost,
        Area area,
        Ability save,
        int dc,
        Dice damage,
        DamageType damageType,
        List<ExtraDamage> extraDamage,
        boolean halfOnSuccess,
        boolean immuneOnSuccess,
        Usage usage,
        List<Rider> onFail,
        TargetState targetNeeds,
        SpellMark spell) implements Limited {

    @Override
    public boolean isASpell() {
        return spell != null;
    }

    /** What a creature pays to use a save action. */
    public enum Cost implements Coded {
        /** Its action; no Extra Attacks follow. */
        ACTION("action"),
        BONUS_ACTION("bonus-action"),
        /** One legendary action, between other creatures' turns. */
        LEGENDARY("legendary"),
        /** Nothing: it happens by itself, when the creature dies ({@link Feature#onDeath}) or another starts its turn ({@link Feature#aura}). */
        NOTHING(CombatEvent.AbilityUse.NO_COST);

        private final String code;

        Cost(String code) {
            this.code = code;
        }

        @Override
        public String code() {
            return code;
        }
    }

    /** A state that a save action may ask of its targets. The area passes over everybody who is not in it. */
    public enum TargetState implements Coded {
        /** "One creature ... that has the Prone condition." */
        PRONE("prone"),
        /** "One creature Grappled by the" creature that uses the action: it holds the target, with whatever attack or action. */
        HELD_BY_SELF("held-by-self"),
        /** "Any Beast or Humanoid that ... can see" the creature. One whose type is not known counts as such a one. */
        BEAST_OR_HUMANOID_THAT_SEES("beast-or-humanoid-that-sees"),
        /** "Each creature that isn't currently affected by this breath": by what this creature's use of the action has put on it. */
        NOT_UNDER_IT("not-under-it"),
        /** "Each enemy": nobody of the user's own side. */
        ENEMY("enemy"),
        /** "Each creature that isn't an Undead." */
        NOT_UNDEAD("not-undead"),
        /** "Demons succeed automatically", where a success spares a creature everything. */
        NOT_A_DEMON("not-a-demon");

        private final String code;

        TargetState(String code) {
            this.code = code;
        }

        @Override
        public String code() {
            return code;
        }

        /**
         * Whether it leaves out nobody a monster fights, only some or all of its own side: no hero is an Undead or a demon. What an action
         * with any other state does hangs on how things stand with its target.
         */
        public boolean sparesOnlyItsOwn() {
            return this == ENEMY || this == NOT_UNDEAD || this == NOT_A_DEMON;
        }

        private boolean holds(Combatant self, Combatant target, String action) {
            return switch (this) {
                case PRONE -> target.hasCondition(Condition.PRONE);
                case HELD_BY_SELF -> target.isHeldBy(self);
                case BEAST_OR_HUMANOID_THAT_SEES -> isBeastOrHumanoid(target.creatureType())
                        && !target.hasCondition(Condition.BLINDED) && !target.hasCondition(Condition.UNCONSCIOUS);
                case NOT_UNDER_IT -> !target.effects().isUnder(self.id(), action);
                case ENEMY -> target.side() != self.side();
                case NOT_UNDEAD -> !"undead".equals(target.creatureType());
                case NOT_A_DEMON -> !target.spec().demon();
            };
        }

        private static boolean isBeastOrHumanoid(String type) {
            return type == null || type.equals("beast") || type.equals("humanoid");
        }
    }

    /** How often a save action can be used. Every limited action starts a fight ready. */
    public sealed interface Usage permits Usage.AtWill, Usage.Recharge, Usage.PerDay, Usage.Pool {

        /** Whenever its cost can be paid. */
        record AtWill() implements Usage {}

        /**
         * Once, then again after a d6 rolled at the start of one of the creature's turns comes up high enough.
         *
         * @param min the lowest roll that brings the action back ("Recharge 5-6" is 5), from 2 to 6: on 1 it would be
         *     at will, and above 6 it would never come back
         */
        record Recharge(int min) implements Usage {

            public Recharge {
                require(min >= 2 && min <= 6, "the lowest roll that brings a Recharge action back is from 2 to 6, got " + min);
            }
        }

        /**
         * A number of times a day. A fight is one day for a monster.
         *
         * @param uses how many times; at least 1
         */
        record PerDay(int uses) implements Usage {

            public PerDay {
                require(uses >= 1, "an action usable so many times a day needs at least one use, got " + uses);
            }
        }

        /**
         * A use from a limited-use pool of the creature ({@link ResourceSpec}), which other actions of it may draw from too.
         * The pool says how many there are and which rest brings them back.
         *
         * @param resourceId the pool's id; not blank
         */
        record Pool(String resourceId) implements Usage {

            public Pool {
                require(resourceId != null && !resourceId.isBlank(), "a use from a pool needs the pool's id");
            }
        }
    }

    public SaveAction {
        require(name != null && !name.isBlank(), "a save action needs a name");
        require(cost != null, "a save action needs a cost");
        require(area != null, "a save action needs an area");
        require(save != null, "a save action needs the ability to save with");
        require(dc >= 1, "a save DC is at least 1, got " + dc);
        require((damage == null) == (damageType == null), "damage needs a type, and a type needs damage");
        require(usage != null, "a save action needs a usage");
        extraDamage = List.copyOf(extraDamage);
        onFail = List.copyOf(onFail);
        require(damage != null || extraDamage.isEmpty(), "further damage needs main damage");
        require(damage != null || !onFail.isEmpty(), "a save action needs damage, or something that a failed save does");
        require(onFail.stream().allMatch(r -> r.save() == null && !r.onAttacker()), "a failed save has decided what happens, to who failed it");
    }

    private static void require(boolean ok, String otherwise) {
        if (!ok) {
            throw new IllegalArgumentException(otherwise);
        }
    }

    /**
     * The same action at another cost: a legendary option "uses" one of the creature's actions. It keeps the name, so the two
     * share what has been used of it and who is immune to it.
     */
    public SaveAction at(Cost otherCost) {
        return new SaveAction(name, otherCost, area, save, dc, damage, damageType, extraDamage, halfOnSuccess, immuneOnSuccess,
                usage, onFail, targetNeeds, spell);
    }

    /** The same action as a spell that the creature casts. */
    public SaveAction cast(SpellMark mark) {
        return new SaveAction(name, cost, area, save, dc, damage, damageType, extraDamage, halfOnSuccess, immuneOnSuccess,
                usage, onFail, targetNeeds, mark);
    }

    /** Whether {@code target} is in the state the action asks of its targets when {@code self} uses it. */
    public boolean mayTarget(Combatant self, Combatant target) {
        return targetNeeds == null || targetNeeds.holds(self, target, name);
    }

    /**
     * Whether nothing of it could come upon the creature even if it failed the save: it does no damage, pushes nobody and only gives
     * conditions that the creature is immune to now. Such a creature is no target of it, and makes no save.
     */
    boolean passesOver(Combatant creature) {
        return !dealsDamage() && averageLaterDamage() == 0
                && onFail.stream().allMatch(rider -> rider.move() == null && rider.burden().against(creature::isImmuneTo).isEmpty());
    }

    /** Whether it is a spell that its user concentrates on. */
    public boolean needsConcentration() {
        return spell != null && spell.concentration();
    }

    /** Whether a creature that uses it on somebody hides no longer: it casts a spell, or it hurts whom it catches. */
    public boolean givesItsUserAway() {
        return spell != null || dealsDamage();
    }

    /** Whether it deals damage at all. */
    public boolean dealsDamage() {
        return damage != null;
    }

    /** Every component of the damage, rolled once and shared by all the victims (2024 rule); nothing for an action without any. */
    Damage rollDamage(Rng stream) {
        List<Damage.Component> rolled = new ArrayList<>();
        if (dealsDamage()) {
            rolled.add(new Damage.Component(damageType, damage.roll(stream)));
            for (ExtraDamage extra : extraDamage) {
                rolled.add(new Damage.Component(extra.type(), extra.damage().roll(stream)));
            }
        }
        return new Damage(rolled, false);
    }

    /**
     * Average damage to {@code victim} when it fails its save: the mean of every component whose type can hurt it; 0 when
     * the action deals none.
     */
    public double averageDamageTo(Combatant victim) {
        if (!dealsDamage()) {
            return 0;
        }
        double avg = victim.isUnhurtBy(damageType) ? 0 : damage.mean();
        for (ExtraDamage e : extraDamage) {
            avg += victim.isUnhurtBy(e.type()) ? 0 : e.damage().mean();
        }
        return avg;
    }

    /** The same to nobody in particular, whom every component hurts. */
    public double averageDamage() {
        double avg = dealsDamage() ? damage.mean() : 0;
        for (ExtraDamage e : extraDamage) {
            avg += e.damage().mean();
        }
        return avg;
    }

    /** Average damage that a spell still does later to somebody who fails its save; 0 for what is over at once. */
    public double averageLaterDamage() {
        return spell == null || spell.later() == null ? 0 : spell.later().damage().mean();
    }

    /** Average damage that a spell still does later to {@code victim} when it fails its save; 0 for what is over at once. */
    public double averageLaterDamageTo(Combatant victim) {
        ExtraDamage later = spell == null ? null : spell.later();
        return later == null || victim.isUnhurtBy(later.type()) ? 0 : later.damage().mean();
    }
}
