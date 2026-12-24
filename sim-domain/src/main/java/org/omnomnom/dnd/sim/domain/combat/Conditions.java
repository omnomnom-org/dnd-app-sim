package org.omnomnom.dnd.sim.domain.combat;

import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellKind;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.dice.Circumstances;

/**
 * Mechanical effects of the 15 conditions (SRD Rules Glossary), reduced to the queries the engine needs: how a
 * condition changes attack rolls, saves, speed, the ability to act, and critical hits.
 *
 * <p>Whatever bears on a roll is handed back as {@link Circumstances}, never netted here: the caller adds the sources
 * that are not conditions, and nets them all once.
 */
public final class Conditions {

    /** Conditions that imply other conditions (Paralyzed is Incapacitated, and so on). */
    private static final Map<Condition, List<Condition>> IMPLIES = new EnumMap<>(Map.of(
            Condition.PARALYZED, List.of(Condition.INCAPACITATED),
            Condition.PETRIFIED, List.of(Condition.INCAPACITATED),
            Condition.STUNNED, List.of(Condition.INCAPACITATED),
            Condition.UNCONSCIOUS, List.of(Condition.INCAPACITATED, Condition.PRONE)));

    private Conditions() {}

    /** A creature's conditions, expanded to include everything they imply. */
    public static Set<Condition> effectiveConditions(Combatant c) {
        Set<Condition> out = EnumSet.noneOf(Condition.class);
        out.addAll(c.conditionList());
        // One pass suffices: no implied condition itself implies another not already present.
        for (Condition cond : EnumSet.copyOf(out)) {
            List<Condition> implied = IMPLIES.get(cond);
            if (implied != null) {
                out.addAll(implied);
            }
        }
        return out;
    }

    /**
     * Whether the creature is Incapacitated: it has the condition itself or one that implies it. This asks for each
     * of those conditions in turn and builds nothing, because movement asks it of every creature on the map; the
     * answer is always that of {@link #effectiveConditions}.
     */
    public static boolean isIncapacitated(Combatant c) {
        return c.hasCondition(Condition.INCAPACITATED)
                || c.hasCondition(Condition.UNCONSCIOUS)
                || c.hasCondition(Condition.STUNNED)
                || c.hasCondition(Condition.PARALYZED)
                || c.hasCondition(Condition.PETRIFIED);
    }

    /**
     * Whether a save-or-condition effect can take hold of {@code target} at all: the target is of the creature type
     * the effect is limited to (Hold Person: Humanoid) and is immune neither to the condition nor to the condition
     * that carries it. A target whose creature type is not known is not held back by a type limit.
     */
    public static boolean isSusceptibleTo(Combatant target, SpellKind.Control effect) {
        boolean rightType = effect.onlyType() == null
                || target.creatureType() == null
                || effect.onlyType().equals(target.creatureType());
        boolean immune = target.isImmuneTo(effect.condition())
                || effect.carrier() != null && target.isImmuneTo(effect.carrier());
        return rightType && !immune;
    }

    /** Can the creature take actions and bonus actions? (Not while Incapacitated.) */
    public static boolean canAct(Combatant c) {
        return c.isConscious() && !isIncapacitated(c);
    }

    /** Can the creature take a Reaction? (Not while Incapacitated.) */
    public static boolean canReact(Combatant c) {
        return c.isConscious() && !isIncapacitated(c);
    }

    /**
     * What the conditions of both creatures bring to an attack roll from {@code attacker} against {@code defender}.
     * {@code attackerWithin5} affects Prone (melee versus ranged). Other sources are added by the caller.
     */
    public static Circumstances attackAdvantage(Combatant attacker, Combatant defender, boolean attackerWithin5) {
        Set<Condition> atk = effectiveConditions(attacker);
        Set<Condition> def = effectiveConditions(defender);
        boolean adv = false;
        boolean dis = false;

        // The attacker's own condition penalizes its attacks.
        if (atk.contains(Condition.BLINDED) || atk.contains(Condition.FRIGHTENED) || atk.contains(Condition.POISONED)
                || atk.contains(Condition.RESTRAINED)) {
            dis = true;
        }
        if (atk.contains(Condition.PRONE)) {
            dis = true; // a prone attacker has disadvantage on attacks
        }
        if (atk.contains(Condition.INVISIBLE)) {
            adv = true;
        }

        // The defender's condition exposes it to attackers.
        if (def.contains(Condition.BLINDED) || def.contains(Condition.PARALYZED) || def.contains(Condition.PETRIFIED)
                || def.contains(Condition.RESTRAINED) || def.contains(Condition.STUNNED)
                || def.contains(Condition.UNCONSCIOUS)) {
            adv = true;
        }
        if (def.contains(Condition.INVISIBLE)) {
            dis = true;
        }
        if (def.contains(Condition.PRONE)) {
            if (attackerWithin5) {
                adv = true;
            } else {
                dis = true;
            }
        }
        return new Circumstances(adv, dis);
    }

    /**
     * Any attack that hits is a Critical Hit when the defender is Paralyzed or Unconscious and the attacker is within
     * 5 feet. Petrified and Stunned grant advantage but not auto-crits.
     */
    public static boolean isAutoCritTarget(Combatant defender, boolean attackerWithin5) {
        if (!attackerWithin5) {
            return false;
        }
        Set<Condition> def = effectiveConditions(defender);
        return def.contains(Condition.PARALYZED) || def.contains(Condition.UNCONSCIOUS);
    }

    /**
     * Whether the creature fails a save of this ability without a roll. The seed, of Paralyzed, Petrified, Stunned and
     * Unconscious alike: "You automatically fail Strength and Dexterity saving throws."
     */
    public static boolean autoFailsSave(Combatant c, Ability ability) {
        if (ability != Ability.STR && ability != Ability.DEX) {
            return false;
        }
        Set<Condition> cond = effectiveConditions(c);
        return cond.contains(Condition.PARALYZED) || cond.contains(Condition.PETRIFIED)
                || cond.contains(Condition.STUNNED) || cond.contains(Condition.UNCONSCIOUS);
    }

    /**
     * What the creature's conditions bring to its saving throw. The seed, Restrained: "You have Disadvantage on
     * Dexterity saving throws."
     */
    public static Circumstances saveAdvantage(Combatant c, Ability ability) {
        return Circumstances.disadvantageIf(ability == Ability.DEX && effectiveConditions(c).contains(Condition.RESTRAINED));
    }

    /** The flat penalty Exhaustion applies to every D20 Test: -2 per level. */
    public static int exhaustionD20Penalty(Combatant c) {
        return -2 * c.exhaustionLevel();
    }

    /**
     * The creature's effective Speed in feet after conditions: 0 while movement is locked (Grappled, Restrained, the
     * inert conditions, and an effect that says so of itself, as Hypnotic Pattern does), reduced by 5 per Exhaustion
     * level otherwise. Prone does not zero Speed.
     */
    public static int effectiveSpeedFt(Combatant c) {
        Set<Condition> cond = effectiveConditions(c);
        if (c.speedHeldAtZero() || cond.contains(Condition.GRAPPLED) || cond.contains(Condition.RESTRAINED)
                || cond.contains(Condition.PARALYZED) || cond.contains(Condition.PETRIFIED)
                || cond.contains(Condition.STUNNED) || cond.contains(Condition.UNCONSCIOUS)) {
            return 0;
        }
        return Math.max(0, c.speedFt() - 5 * c.exhaustionLevel());
    }
}
