package org.omnomnom.dnd.sim.domain.combat;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent.ConditionChange;
import org.omnomnom.dnd.sim.domain.combat.spell.Spell;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellKind;
import org.omnomnom.dnd.sim.domain.grid.Area;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.grid.GridMath;

/**
 * Whom a heal reaches and how much each of them gets. The engine casts by it and the policy weighs by it, so that neither counts on
 * more than the other does.
 */
public final class Healing {

    /** The neediest first: a dying creature, then the one that misses the most Hit Points. */
    private static final Comparator<Combatant> NEEDIEST_FIRST = Comparator.comparing((Combatant c) -> !c.isDying())
            .thenComparing(Comparator.comparingInt(Healing::missing).reversed());

    private Healing() {}

    /** The Hit Points a heal could give back: none for a creature that cannot regain any. */
    public static int missing(Combatant c) {
        return c.canRegainHitPoints() ? c.maxHp() - c.hp() : 0;
    }

    /**
     * Cast a heal: the target is an ally; restore HP (reviving if at 0). A heal of several also reaches the neediest others, with
     * one roll for all of them, and ends what it says it ends on each.
     */
    static Cast.Outcome resolve(Cast c, SpellKind.Heal heal, FightContext ctx, Effects effects) {
        int amount = heal.dice().at(c.slotLevel(), c.self().level()).roll(c.damageStream()) + (heal.addSpellMod() ? c.spellMod() : 0);
        List<Combatant> reached =
                reached(c.self(), ctx.roster().livingAllies(c.self()), c.spell(), heal, c.target(), ctx.grid().cellFt());
        List<Integer> shares = shares(heal, amount, reached);
        int healed = 0;
        for (int i = 0; i < reached.size(); i++) {
            ctx.aimed(c.self().id(), reached.get(i).id());
            int got = effects.healByMagic(c.self(), reached.get(i), shares.get(i));
            healed += got;
            // Of a heal that is divided the seed says "Creatures healed by this spell": who gets nothing keeps their conditions.
            if (got > 0 || !heal.divided()) {
                effects.endConditions(reached.get(i), heal.ends(), ConditionChange.ENDED);
            }
            if (heal.liftsSpellBar()) {
                effects.end(reached.get(i), effect -> effect.limits().noSpells(), ConditionChange.ENDED);
            }
        }
        return Cast.Outcome.healed(healed, reached.size());
    }

    /**
     * Whom {@code spell} reaches when it is cast at {@code chosen}, in the order in which they are served. The chosen one is
     * always among them; a heal of several takes the neediest of the rest beside it, each within range of the caster and, for one
     * with a radius, near enough to one point.
     *
     * @param allies the others of the caster's side that are alive and here
     */
    public static List<Combatant> reached(
            Combatant caster, List<Combatant> allies, Spell spell, SpellKind.Heal heal, Combatant chosen, int cellFt) {
        SpellKind.Several several = heal.several();
        if (several == null) {
            return List.of(chosen);
        }
        List<Combatant> others = Stream.concat(Stream.of(caster), allies.stream())
                .filter(c -> c != chosen && needs(c, heal) && GridMath.withinRange(caster.position(), c.position(), spell.rangeFt(), cellFt))
                .sorted(NEEDIEST_FIRST)
                .toList();
        if (several.radiusFt() == 0) {
            return served(chosen, others, several.targets());
        }
        Area sphere = new Area.Sphere(several.radiusFt(), spell.rangeFt());
        int steps = several.radiusFt() / cellFt;
        List<Combatant> best = List.of(chosen);
        // A point that covers the chosen one is no farther from them than the radius.
        for (int dy = -steps; dy <= steps; dy++) {
            for (int dx = -steps; dx <= steps; dx++) {
                Cell centre = new Cell(chosen.position().x() + dx, chosen.position().y() + dy);
                if (sphere.covers(caster.position(), centre, chosen.position(), cellFt)) {
                    List<Combatant> under = served(chosen, others.stream()
                            .filter(c -> sphere.covers(caster.position(), centre, c.position(), cellFt))
                            .toList(), several.targets());
                    best = helpsMore(under, best) ? under : best;
                }
            }
        }
        return best;
    }

    /**
     * What each of {@code reached} gets of an amount that was rolled once: all of it or, of one that is divided, what they miss
     * until none of it is left.
     */
    public static List<Integer> shares(SpellKind.Heal heal, int amount, List<Combatant> reached) {
        List<Integer> shares = new ArrayList<>(reached.size());
        int left = amount;
        for (Combatant one : reached) {
            int share = heal.divided() ? Math.min(left, missing(one)) : amount;
            left -= share;
            shares.add(share);
        }
        return shares;
    }

    /** A heal that is divided ends its conditions only on whom it gives Hit Points, so only those count for it. */
    private static boolean needs(Combatant c, SpellKind.Heal heal) {
        return missing(c) > 0 || !heal.divided() && heal.ends().stream().anyMatch(c::hasCondition);
    }

    private static List<Combatant> served(Combatant chosen, List<Combatant> others, int targets) {
        return Stream.concat(Stream.of(chosen), others.stream().limit(targets - 1L))
                .sorted(NEEDIEST_FIRST)
                .toList();
    }

    /** More of the dying, then more Hit Points missing, then more creatures. */
    private static boolean helpsMore(List<Combatant> these, List<Combatant> those) {
        return Comparator.<List<Combatant>>comparingLong(list -> list.stream().filter(Combatant::isDying).count())
                .thenComparingLong(list -> list.stream().mapToLong(Healing::missing).sum())
                .thenComparingInt(List::size)
                .compare(these, those) > 0;
    }
}
