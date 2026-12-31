package org.omnomnom.dnd.sim.domain.combat.event;

import java.util.List;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.grid.Cell;

/**
 * One logged combat event, for replay and metrics. Of the 25 variants, 18 mirror the TypeScript {@code CombatEvent}
 * union in {@code sim/src/combat/encounter.ts}; {@link AbilityUse}, {@link CaughtFriends}, {@link Recharge}, {@link Dash},
 * {@link ConditionChange}, {@link GroundLaid} and {@link GroundLifted} are this engine's own. The web adapter adds the {@code kind} discriminator when serializing (see
 * {@code docs/api/openapi.yaml}).
 */
public sealed interface CombatEvent {

    record Initiative(List<Entry> order) implements CombatEvent {
        public Initiative {
            order = List.copyOf(order);
        }

        public record Entry(String id, int total) {}
    }

    record Round(int round) implements CombatEvent {}

    record Turn(String id, int round) implements CombatEvent {}

    /**
     * A creature moved without a reaction interrupting it. A walk that is struck on the way is logged as one of these
     * for each stretch, with the strike between them, so the log reads in the order things happened. A mover put back
     * off an occupied cell is one more, of no cost, and so is a creature that another one pushes or pulls.
     *
     * @param costFt the movement the stretch spent; 0 for a mover put back or a creature pushed or pulled, the distance for a teleport
     * @param path the cells of the stretch in the order they were walked, from {@code from} to {@code to} inclusive;
     *     the two cells alone for a teleport
     */
    record Move(String id, Cell from, Cell to, int costFt, List<Cell> path) implements CombatEvent {
        public Move {
            path = List.copyOf(path);
        }
    }

    /**
     * An attack with a weapon on the attacker's turn. What the target does about the hit with its Reaction is logged before it.
     *
     * @param damage the damage after the target's defenses and Reaction, whether it had that many Hit Points left or not
     * @param taken the Hit Points the target lost by it, temporary ones included: never more than {@code damage}
     */
    record Attack(String attacker, String target, String weapon, int d20, boolean hit, boolean crit, int damage, int taken)
            implements CombatEvent {}

    /** An opportunity attack; all of it as of an {@link Attack}: one that hits and does no damage is a {@code hit}. */
    record Opportunity(String attacker, String target, boolean hit, int damage, int taken) implements CombatEvent {}

    /**
     * A creature cast a spell, logged after everything it caused: a hero from a slot, a monster by its stat block. {@code damage}
     * and {@code taken} are as of an {@link Attack}, summed over the creatures it hurt.
     *
     * @param slotLevel the level it was cast at; 0 for a cantrip
     * @param targets how many opponents it did something to, or allies for a spell that is meant for them
     * @param cost {@code "legendary"} when a legendary action paid for it; null for one that is cast on the caster's own turn
     */
    record SpellCast(String caster, String spell, int slotLevel, int targets, int damage, int taken, int healing, String cost)
            implements CombatEvent {

        /** A spell cast on the caster's own turn. */
        public SpellCast(String caster, String spell, int slotLevel, int targets, int damage, int taken, int healing) {
            this(caster, spell, slotLevel, targets, damage, taken, healing, null);
        }
    }

    record Down(String id) implements CombatEvent {}

    record Death(String id) implements CombatEvent {}

    /**
     * A death save of a creature at 0 Hit Points: one rolled at the start of its turn, or one failed without a roll
     * because the creature took damage. Damage logs one of these for each failure it causes (two for a critical hit),
     * after whatever dealt it and before the {@link Death} if it kills. So the failures of a creature can be counted
     * from its events: two for a rolled 1, one for every other death save that is not a success.
     *
     * @param d20 the roll; 0 for a failure caused by damage, which rolls nothing
     * @param success whether the save succeeded; never so for a failure caused by damage
     * @param cause {@link #DAMAGE} for a failure caused by damage; null for a save that was rolled
     * @param bonus what was added to the roll; null when nothing was
     */
    record DeathSave(String id, int d20, boolean success, String cause, Integer bonus) implements CombatEvent {

        /** The {@code cause} of a death save failed because the creature took damage at 0 Hit Points. */
        public static final String DAMAGE = "damage";

        /** A death save rolled at the start of the creature's turn, a plain d20. */
        public static DeathSave rolled(String id, int d20, boolean success) {
            return rolled(id, d20, 0, success);
        }

        /** The same, with something added to the roll. */
        public static DeathSave rolled(String id, int d20, int bonus, boolean success) {
            return new DeathSave(id, d20, success, null, bonus == 0 ? null : bonus);
        }

        /** A death save failed without a roll, because the creature took damage at 0 Hit Points. */
        public static DeathSave failedByDamage(String id) {
            return new DeathSave(id, 0, false, DAMAGE, null);
        }
    }

    record ControlDenied(String victim, String source) implements CombatEvent {}

    record ConcentrationBroken(String id) implements CombatEvent {}

    /**
     * A creature changed the ground, logged when the ground changes and so before the {@link SpellCast} that did it. It stays
     * until the {@link GroundLifted} of the same source and name.
     *
     * @param name what it came with, as the spell that did it is logged
     * @param cells the cells of the area
     */
    record GroundLaid(String source, String name, List<Cell> cells) implements CombatEvent {
        public GroundLaid {
            cells = List.copyOf(cells);
        }
    }

    /** Ground that was laid is as it was before: the concentration that held it ended, or its time ran out. */
    record GroundLifted(String source, String name) implements CombatEvent {}

    /**
     * Hit Points by something other than a spell: Lay on Hands, a monster that regenerates or absorbs damage, and the rise of a barbarian
     * that its Relentless Rage keeps up, which comes just after the {@link AbilityUse} of that name.
     */
    record Heal(String source, String target, int amount) implements CombatEvent {}

    /** The Ranger placed Hunter's Mark on a target. */
    record Marked(String source, String target) implements CombatEvent {}

    /**
     * A legendary action: a boss attacked between other creatures' turns; {@code damage} and {@code taken} as of an {@link Attack}. A
     * miss and a hit of which nothing is left look alike.
     */
    record Legendary(String source, String target, int damage, int taken) implements CombatEvent {}

    /** A buff was placed on an ally. {@code source} is the caster, {@code target} the recipient. */
    record BuffApplied(String source, String buff, String target) implements CombatEvent {}

    /**
     * A buff added to an attack roll of the recipient, or gave it an attack.
     *
     * @param amount what it added to the attack roll; 1 for an attack it gave
     * @param taken the Hit Points the target lost by it, temporary ones included: those the attack took if it would have missed
     *     without what the buff added, or if the buff gave it; else 0. They are in {@code taken} of the attack's event too
     */
    record BuffBoost(String source, String buff, String beneficiary, int amount, int taken) implements CombatEvent {}

    /**
     * A creature used a named ability that is neither an attack nor a spell: an action that forces saving throws (a breath
     * weapon, a roar) or an aura that somebody's turn has started in; what an effect costs its bearer at the start of its turn,
     * under the name of the attack or action it came with; an attempt to break free of what holds it ({@code "Escape"}) or to
     * wake an ally ({@code "Wake"}); a rogue's {@code "Steady Aim"}; the Disengage action ({@code "Disengage"}); a move of its
     * stat block (a charge, a rampage, a teleport); or what it does on another's turn about a hit, a failed save or a drop to 0 Hit Points ({@code "Uncanny Dodge"},
     * {@code "Indomitable"}, {@code "Relentless Rage"}, {@code "Relentless Endurance"}). All of these from the escape on have no target and no damage, but for a
     * riposte. A move is logged before the walk, the attack or the teleport it leads to, and what is done about a hit before the
     * attack; those are events of their own. An action that forces saves is logged after everything the damage caused
     * and before the conditions that a failed save brings. An area also hurts the opponents that lie in it at 0 Hit Points:
     * they are in neither figure here, and what it did to them is in their {@link DeathSave} and {@link Death} events. Those of the user's
     * own side are in neither: {@link CaughtFriends} tells of them.
     *
     * @param ability the ability's name
     * @param cost what it was paid with: {@code "action"}, {@code "bonus-action"}, {@code "legendary"}, {@link #REACTION} or
     *     {@link #NO_COST}
     * @param targets how many conscious opponents had to save
     * @param damage the damage to all of them together, after the defenses of each
     * @param taken the Hit Points they lost by it together, temporary ones included
     */
    record AbilityUse(String source, String ability, String cost, int targets, int damage, int taken) implements CombatEvent {

        /** The {@code cost} of what a creature pays for with its Reaction. */
        public static final String REACTION = "reaction";
        /** The {@code cost} of what costs a creature nothing of its turn. */
        public static final String NO_COST = "none";

        /** A use that hurts nobody: an attempt to break free, Steady Aim, a Legendary Resistance, a dodge. */
        public static AbilityUse harmless(String source, String ability, String cost) {
            return new AbilityUse(source, ability, cost, 0, 0, 0);
        }
    }

    /**
     * An area has caught creatures of its user's own side, or the user itself; there is no such event for one that has not. It is
     * logged just before the event of what the area belonged to, a {@link SpellCast} or an {@link AbilityUse}, whose figures are those of
     * the opponents alone. An aura or a burst at death that has caught nobody else has only this event. What a spell or an effect still
     * does later to one that it caught is such an event too, in the place of the {@link AbilityUse} that it would be for an opponent.
     *
     * @param source whose area it was
     * @param what the name of the spell or the ability
     * @param friends how many of them had to save, those at 0 Hit Points included
     * @param damage the damage to all of them together, after the defenses of each; a creature at 0 Hit Points has none to lose
     * @param taken the Hit Points they lost by it, temporary ones included: never more than the damage
     */
    record CaughtFriends(String source, String what, int friends, int damage, int taken) implements CombatEvent {}

    /**
     * A creature rolled at the start of its turn to get a spent Recharge action back.
     *
     * @param ability the action's name
     * @param recharged whether the roll was high enough, so the action can be used again
     */
    record Recharge(String id, String ability, int d6, boolean recharged) implements CombatEvent {}

    /**
     * A creature took the Dash action: it spent its action, or a Bonus Action, for extra movement equal to its Speed this turn.
     * The {@link Move} events that follow in the same turn show where it went with it.
     *
     * @param cost {@code "bonus-action"} when that is what it was paid with; null, and not written, for the action
     */
    record Dash(String id, String cost) implements CombatEvent {

        /** A Dash that cost the action. */
        public Dash(String id) {
            this(id, null);
        }
    }

    /**
     * A creature gained a condition or lost one, by anybody's doing. A condition that is there already is not gained
     * again when a second effect grants it, and is lost when the last effect that grants it ends: whoever adds and
     * removes the conditions of these events has the ones the creature has. What is not in them: a creature at 0 Hit
     * Points is Unconscious without it ({@link Down} says so), an effect that grants no condition (a slowed Speed)
     * logs nothing, and neither does a creature that steps into the aura of a paladin, where a condition that it goes on
     * having "has no effect", or out of it.
     *
     * @param source the creature whose effect granted it; the creature itself when it brought the condition on itself
     * @param cause when it is gained, the name of the attack, action, spell or feature it comes from; when it is lost,
     *     why: {@link #ENDED}, {@link #SAVED}, {@link #STOOD_UP}, {@link #ESCAPED}, {@link #LET_GO}, {@link #WOKEN} or
     *     {@link #DAMAGE}
     * @param applied whether it was gained; false when it was lost
     */
    record ConditionChange(String target, Condition condition, String source, String cause, boolean applied)
            implements CombatEvent {

        /** Its time was over, the concentration that held it ended, or a feature of the creature's own took it off. */
        public static final String ENDED = "ended";
        /** The creature succeeded on a save it repeats at the end of its turns. */
        public static final String SAVED = "saved";
        /** The creature stood up. */
        public static final String STOOD_UP = "stood-up";
        /** The creature broke free of what held it. */
        public static final String ESCAPED = "escaped";
        /** What held it let go: the holder can no longer hold, the two are too far apart, or the creature fell. */
        public static final String LET_GO = "let-go";
        /** An ally spent its action on waking the creature. */
        public static final String WOKEN = "woken";
        /** The creature took damage. */
        public static final String DAMAGE = "damage";

        /** {@code target} now has a condition it did not have. */
        public static ConditionChange gained(String target, Condition condition, String source, String name) {
            return new ConditionChange(target, condition, source, name, true);
        }

        /** {@code target} no longer has the condition. */
        public static ConditionChange lost(String target, Condition condition, String source, String cause) {
            return new ConditionChange(target, condition, source, cause, false);
        }
    }

    /** The fight ended; {@code winner} is null for a draw or when the round cap was hit. */
    record End(int round, Side winner) implements CombatEvent {}
}
