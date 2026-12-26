package org.omnomnom.dnd.sim.domain.ai;

import java.util.List;
import java.util.stream.Stream;
import org.omnomnom.dnd.sim.domain.combat.Caught;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.Outlook;
import org.omnomnom.dnd.sim.domain.combat.spell.Spell;
import org.omnomnom.dnd.sim.domain.core.Picks;
import org.omnomnom.dnd.sim.domain.grid.Area;
import org.omnomnom.dnd.sim.domain.grid.GridMath;

/**
 * Where a caster aims a spell with an area (Fireball), and what it expects of it. It aims at whom it goes for, as with any other
 * spell. When that would catch somebody of its own side, it looks for another opponent within the spell's range to aim at, and
 * takes the best for both sides. A cone goes from the caster, and which way is best is always looked for.
 */
final class AreaSpellTactics {

    private AreaSpellTactics() {}

    /** What a spell with an area does to those it catches, as the policy weighs it. */
    interface Measure {

        /** What it is worth to catch these opponents. */
        double worth(List<Combatant> opponents);

        /** What it costs to catch one of the own side ({@link OwnSide}). */
        double harm(Combatant friend);
    }

    /**
     * An aim for the spell.
     *
     * @param target the opponent at whose cell it is aimed
     * @param value what is expected of it, both sides counted
     * @param harms whether it catches somebody of the own side
     */
    record Aimed(Combatant target, double value, boolean harms) {

        /** Whether it is better left uncast, for what it does to the own side. */
        boolean isNoGood() {
            return harms && value <= 0;
        }
    }

    /**
     * The aim for a spell that would go to {@code target}.
     *
     * @param enemies the opponents that count
     */
    static Aimed best(Outlook outlook, Spell spell, Combatant target, List<Combatant> enemies, Measure measure) {
        Aimed asUsual = at(outlook, spell, target, enemies, measure);
        if (!asUsual.harms() && !(spell.area() instanceof Area.Cone)) {
            return asUsual;
        }
        Stream<Aimed> others = enemies.stream()
                .filter(e -> e != target && isWithinRange(outlook, spell, e))
                .map(e -> at(outlook, spell, e, enemies, measure));
        return Picks.firstMax(Stream.concat(Stream.of(asUsual), others).toList(), Aimed::value).orElse(asUsual);
    }

    /**
     * What the spell is worth, aimed at the cell of {@code target}. A target that is too far away for a cone counts alone, as if the caster
     * will walk up to it.
     */
    private static Aimed at(Outlook outlook, Spell spell, Combatant target, List<Combatant> enemies, Measure measure) {
        Caught caught = outlook.caught(spell, target.position());
        List<Combatant> opponents = enemies.stream().filter(caught.victims()::contains).toList();
        if (opponents.isEmpty() && !isWithinRange(outlook, spell, target)) {
            return new Aimed(target, measure.worth(List.of(target)), false);
        }
        double worth = measure.worth(opponents);
        return caught.friends().isEmpty()
                ? new Aimed(target, worth, false)
                : new Aimed(target, worth - caught.friends().stream().mapToDouble(measure::harm).sum(), true);
    }

    private static boolean isWithinRange(Outlook outlook, Spell spell, Combatant target) {
        return GridMath.distanceFt(outlook.self().position(), target.position()) <= spell.rangeFt();
    }
}
