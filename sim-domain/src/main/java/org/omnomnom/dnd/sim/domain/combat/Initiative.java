package org.omnomnom.dnd.sim.domain.combat;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.spell.Spell;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellKind;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.dice.Advantage;
import org.omnomnom.dnd.sim.domain.dice.Circumstances;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.rng.LabeledRandom;

/**
 * Rolling initiative: d20 + Dex modifier and what a feature adds (Alert), advantage if Invisible or by a feature, disadvantage
 * if Incapacitated when rolling (the surprise rule), by whatever condition. Ordered high to low; ties break by Dex modifier,
 * then party before enemy, then id. After that whoever may swap (Alert) exchanges its Initiative with an ally's where that
 * helps, by the rule of {@link #openingRank}.
 */
final class Initiative {

    /** The turn order and the event that records it. */
    record Result(List<Combatant> order, CombatEvent.Initiative event) {}

    private record Scored(Combatant combatant, int total) {}

    private static final Comparator<Scored> TURN_ORDER = Comparator.<Scored>comparingInt(s -> -s.total())
            .thenComparingInt(s -> -s.combatant().abilityMod(Ability.DEX))
            .thenComparingInt(s -> s.combatant().side() == Side.PARTY ? 0 : 1)
            .thenComparing(s -> s.combatant().id());

    private Initiative() {}

    static Result roll(List<Combatant> combatants, LabeledRandom rng) {
        List<Scored> scored = new ArrayList<>(combatants.stream()
                .map(c -> new Scored(c, Dice.rollD20(rng.stream("initiative:" + c.id()), advantageFor(c)) + bonusOf(c)))
                .sorted(TURN_ORDER)
                .toList());
        swap(scored);
        List<CombatEvent.Initiative.Entry> entries =
                scored.stream().map(s -> new CombatEvent.Initiative.Entry(s.combatant().id(), s.total())).toList();
        return new Result(scored.stream().map(Scored::combatant).toList(), new CombatEvent.Initiative(entries));
    }

    private static int bonusOf(Combatant c) {
        return c.abilityMod(Ability.DEX) + c.features().stream().mapToInt(f -> f.initiativeBonus(c)).sum() + c.worn().checks();
    }

    /**
     * Those who may swap do so one after another, in the order in which they rolled. The order is not sorted again: two
     * creatures exchange their places and their totals, and everybody else stays where they were.
     */
    private static void swap(List<Scored> order) {
        List<Combatant> swappers = order.stream()
                .map(Scored::combatant)
                .filter(c -> c.features().stream().anyMatch(Feature::swapsInitiative))
                .toList();
        swappers.forEach(owner -> swapWithBestAlly(order, owner));
    }

    /**
     * The owner exchanges its Initiative with the ally that gains most by it: the one with the largest product of the
     * difference in rank and the difference in place, if that is above 0, and of equal ones the one who stands first. "You
     * can't make this swap if you or the ally has the Incapacitated condition."
     */
    private static void swapWithBestAlly(List<Scored> order, Combatant owner) {
        if (!canSwap(owner)) {
            return;
        }
        int mine = placeOf(order, owner);
        int best = mine;
        int bestGain = 0;
        for (int place = 0; place < order.size(); place++) {
            Combatant ally = order.get(place).combatant();
            if (ally == owner || ally.side() != owner.side() || !canSwap(ally)) {
                continue;
            }
            int gain = (openingRank(ally) - openingRank(owner)) * (place - mine);
            if (gain > bestGain) {
                best = place;
                bestGain = gain;
            }
        }
        if (best != mine) {
            Scored own = order.get(mine);
            Scored other = order.get(best);
            order.set(mine, new Scored(other.combatant(), own.total()));
            order.set(best, new Scored(own.combatant(), other.total()));
        }
    }

    private static boolean canSwap(Combatant c) {
        return !c.dead() && !Conditions.isIncapacitated(c);
    }

    private static int placeOf(List<Scored> order, Combatant c) {
        for (int place = 0; place < order.size(); place++) {
            if (order.get(place).combatant() == c) {
                return place;
            }
        }
        throw new IllegalStateException(c.id() + " did not roll Initiative");
    }

    /**
     * How much it is worth that this creature acts early: most for a spell that stops enemies, then for a spell that damages
     * an area, then for one without spells, and least for everybody else (healers, and paladins and rangers among them).
     */
    private static int openingRank(Combatant c) {
        if (c.spells().stream().anyMatch(s -> s.kind() instanceof SpellKind.Control)) {
            return 3;
        }
        if (c.spells().stream().anyMatch(Initiative::damagesAnArea)) {
            return 2;
        }
        return c.spells().isEmpty() ? 1 : 0;
    }

    private static boolean damagesAnArea(Spell spell) {
        return spell.area() != null
                && (spell.kind() instanceof SpellKind.SaveDamage || spell.kind() instanceof SpellKind.AttackDamage);
    }

    /** Incapacitated outranks Invisible: a creature that is both rolls with disadvantage. A feature's advantage cancels it, as everywhere. */
    private static Advantage advantageFor(Combatant c) {
        boolean incapacitated = Conditions.isIncapacitated(c);
        Circumstances byCondition = incapacitated ? Circumstances.disadvantageIf(true) : Circumstances.advantageIf(c.hasCondition(Condition.INVISIBLE));
        return byCondition.and(Circumstances.advantageIf(c.features().stream().anyMatch(Feature::advantageOnInitiative))).net();
    }
}
