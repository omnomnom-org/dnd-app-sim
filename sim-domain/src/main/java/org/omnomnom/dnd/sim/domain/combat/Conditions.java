package org.omnomnom.dnd.sim.domain.combat;

import java.util.Collections;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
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

    /** The conditions that make a creature Incapacitated, that one among them. */
    public static final Set<Condition> INCAPACITATING = Collections.unmodifiableSet(EnumSet.of(
            Condition.INCAPACITATED, Condition.PARALYZED, Condition.PETRIFIED, Condition.STUNNED, Condition.UNCONSCIOUS));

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

    /** Can the creature take a Reaction? (Not while Incapacitated, nor under an effect that takes its Reactions.) */
    public static boolean canReact(Combatant c) {
        return c.isConscious() && !isIncapacitated(c) && !c.effects().takesReactions();
    }

    /**
     * Whether {@code viewer} can see {@code other}: it is not Blinded, and the other is not Invisible. In this arena nothing else
     * is in the way.
     */
    public static boolean sees(Combatant viewer, Combatant other) {
        return !viewer.hasCondition(Condition.BLINDED) && !other.hasCondition(Condition.INVISIBLE);
    }

    /**
     * What the conditions of both creatures bring to an attack roll from {@code attacker} against {@code defender}.
     * {@code attackerWithin5} affects Prone (melee versus ranged). Other sources are added by the caller.
     *
     * @param stillThere whether the creature of an id is in the fight and not dead: fear of a dead creature is no fear.
     *     (The seed, Frightened: "You have Disadvantage on ability checks and attack rolls while the source of fear is
     *     within line of sight". In this arena everybody is in sight.)
     */
    static Circumstances attackAdvantage(Combatant attacker, Combatant defender, boolean attackerWithin5, Predicate<String> stillThere) {
        Set<Condition> atk = effectiveConditions(attacker);
        Set<Condition> def = effectiveConditions(defender);
        boolean adv = false;
        boolean dis = false;

        // The attacker's own condition penalizes its attacks.
        if (atk.contains(Condition.BLINDED) || atk.contains(Condition.POISONED) || atk.contains(Condition.RESTRAINED)
                || fears(attacker, stillThere) || isGrappledByAnother(attacker, defender)) {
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

    /** Whether the creature is Frightened of a creature that is not dead. */
    static boolean fears(Combatant c, Predicate<String> stillThere) {
        return c.hasCondition(Condition.FRIGHTENED) && c.effects().sourcesOf(Condition.FRIGHTENED).stream().anyMatch(stillThere);
    }

    /** The seed, Grappled: "You have Disadvantage on attack rolls against any target other than the grappler." */
    private static boolean isGrappledByAnother(Combatant attacker, Combatant defender) {
        return attacker.hasCondition(Condition.GRAPPLED)
                && !attacker.effects().sourcesOf(Condition.GRAPPLED).contains(defender.id());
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
        // Asked one by one, as no condition implies any of these: the policy asks this of every save that it weighs.
        return (ability == Ability.STR || ability == Ability.DEX)
                && (c.hasCondition(Condition.PARALYZED) || c.hasCondition(Condition.PETRIFIED)
                        || c.hasCondition(Condition.STUNNED) || c.hasCondition(Condition.UNCONSCIOUS));
    }

    /**
     * What the creature's conditions bring to its saving throw. The seed, Restrained: "You have Disadvantage on
     * Dexterity saving throws."
     */
    public static Circumstances saveAdvantage(Combatant c, Ability ability) {
        return Circumstances.disadvantageIf(ability == Ability.DEX && c.hasCondition(Condition.RESTRAINED));
    }

    /** The flat penalty Exhaustion applies to every D20 Test: -2 per level. */
    public static int exhaustionD20Penalty(Combatant c) {
        return -2 * c.exhaustionLevel();
    }

    /**
     * The creature's effective Speed in feet after its conditions and what else its effects do to it: 0 while movement
     * is locked (Grappled, Restrained, Paralyzed, Petrified, Unconscious, and an effect that says so of itself, as
     * Hypnotic Pattern does), else reduced by 5 per Exhaustion level, then halved or lowered by the effects that slow
     * it. Neither Prone nor Stunned makes the Speed 0: the seed's Stunned has no such sentence.
     */
    public static int effectiveSpeedFt(Combatant c) {
        return effectiveSpeedFt(c, c.speedFt());
    }

    /** What its effective Speed would be with this Speed in the place of its own: what holds or slows it does so all the same. */
    public static int effectiveSpeedFt(Combatant c, int speedFt) {
        Set<Condition> cond = effectiveConditions(c);
        if (cond.contains(Condition.GRAPPLED) || cond.contains(Condition.RESTRAINED)
                || cond.contains(Condition.PARALYZED) || cond.contains(Condition.PETRIFIED)
                || cond.contains(Condition.UNCONSCIOUS)) {
            return 0;
        }
        return c.effects().slowed(Math.max(0, speedFt - 5 * c.exhaustionLevel()));
    }
}
