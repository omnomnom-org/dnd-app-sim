package org.omnomnom.dnd.sim.domain.combat;

import java.util.List;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.Coded;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Area;

/**
 * An action that forces saving throws for damage: a breath weapon, a burst, a gaze. The creature aims its area, every
 * opponent the area covers saves against a fixed DC, and the damage is rolled once and shared.
 *
 * <p>On its creature an action is known by its name: what it has used up, who is immune to it and the random streams
 * it rolls from all go by the name, so a creature's save actions carry different names.
 *
 * @param name the action's name in the stat block; not blank
 * @param cost what the creature pays to use it
 * @param area the shape the creature places
 * @param save the ability the victims save with
 * @param dc the number a saving throw must reach; at least 1
 * @param damage the main damage
 * @param damageType the type of the main damage
 * @param extraDamage further damage of other types, rolled and saved against together with the main damage
 * @param halfOnSuccess a successful save halves the damage (false: a success takes none)
 * @param immuneOnSuccess a creature that succeeds is immune to this creature's use of this action for the rest of the
 *     fight
 * @param usage how often it can be used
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
        Usage usage) {

    /** What a creature pays to use a save action. */
    public enum Cost implements Coded {
        /** Its action; no Extra Attacks follow. */
        ACTION("action"),
        BONUS_ACTION("bonus-action"),
        /** One legendary action, between other creatures' turns. */
        LEGENDARY("legendary");

        private final String code;

        Cost(String code) {
            this.code = code;
        }

        @Override
        public String code() {
            return code;
        }
    }

    /** How often a save action can be used. Every limited action starts a fight ready. */
    public sealed interface Usage permits Usage.AtWill, Usage.Recharge, Usage.PerDay {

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
    }

    public SaveAction {
        require(name != null && !name.isBlank(), "a save action needs a name");
        require(cost != null, "a save action needs a cost");
        require(area != null, "a save action needs an area");
        require(save != null, "a save action needs the ability to save with");
        require(dc >= 1, "a save DC is at least 1, got " + dc);
        require(damage != null && damageType != null, "a save action needs damage and its type");
        require(usage != null, "a save action needs a usage");
        extraDamage = List.copyOf(extraDamage);
    }

    private static void require(boolean ok, String otherwise) {
        if (!ok) {
            throw new IllegalArgumentException(otherwise);
        }
    }

    /** Average damage to one creature that fails its save: the mean of every component. */
    public double averageDamage() {
        double avg = damage.mean();
        for (ExtraDamage e : extraDamage) {
            avg += e.damage().mean();
        }
        return avg;
    }
}
