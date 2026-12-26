package org.omnomnom.dnd.sim.domain.ai;

import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
import org.omnomnom.dnd.sim.domain.combat.Aim;
import org.omnomnom.dnd.sim.domain.combat.Caught;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.Outlook;
import org.omnomnom.dnd.sim.domain.combat.Sparing;
import org.omnomnom.dnd.sim.domain.combat.spell.Spell;
import org.omnomnom.dnd.sim.domain.core.Picks;
import org.omnomnom.dnd.sim.domain.grid.Area;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.grid.GridMath;

/**
 * Where a caster aims a spell with an area (Fireball), and what it expects of it. It aims at whom it goes for, as with any other
 * spell. When that would catch somebody of its own side, it looks for another opponent within the spell's range to aim at, and if that is no
 * better for its friends, for any other point ({@link Aim#bestPoint}); it takes the best for both sides. A cone goes from the caster, and at
 * whom it is best pointed is always looked for.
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
     * @param target whom the caster goes for with it, one of those it catches
     * @param cell where it is aimed: where the target stands, or the point
     * @param value what is expected of it, both sides counted
     * @param harms whether it catches somebody of the own side
     */
    record Aimed(Combatant target, Cell cell, double value, boolean harms) {

        /** Whether it is aimed at whom the caster goes for, as any other spell is. */
        boolean isAtItsTarget() {
            return cell.equals(target.position());
        }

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
        Aimed best = Picks.firstMax(Stream.concat(Stream.of(asUsual), others).toList(), Aimed::value).orElse(asUsual);
        return Sparing.looksFurther(best.harms())
                ? atAPoint(outlook, spell, target, enemies, measure).filter(point -> point.value() > best.value()).orElse(best)
                : best;
    }

    /** Aimed at whatever point is best from where the caster stands. It goes for {@code target} if it catches that one there. */
    private static Optional<Aimed> atAPoint(
            Outlook outlook, Spell spell, Combatant target, List<Combatant> enemies, Measure measure) {
        Caught open = outlook.openTo(spell);
        Caught thatCount = new Caught(open.victims().stream().filter(enemies::contains).toList(), List.of(), open.friends());
        return Aim.bestPoint(outlook, spell.area(), Aim.stakes(outlook.self(), thatCount, e -> measure.worth(List.of(e)), measure::harm))
                .map(point -> {
                    Caught caught = outlook.caught(spell, point);
                    Combatant goesFor = caught.victims().contains(target) ? target : caught.victims().getFirst();
                    return aimed(goesFor, point, caught, enemies, measure);
                });
    }

    /**
     * What the spell is worth, aimed at the cell of {@code target}. A target that is too far away for a cone counts alone, as if the caster
     * will walk up to it.
     */
    private static Aimed at(Outlook outlook, Spell spell, Combatant target, List<Combatant> enemies, Measure measure) {
        Caught caught = outlook.caught(spell, target.position());
        if (!isWithinRange(outlook, spell, target) && enemies.stream().noneMatch(caught.victims()::contains)) {
            return new Aimed(target, target.position(), measure.worth(List.of(target)), false);
        }
        return aimed(target, target.position(), caught, enemies, measure);
    }

    private static Aimed aimed(Combatant target, Cell cell, Caught caught, List<Combatant> enemies, Measure measure) {
        double worth = measure.worth(enemies.stream().filter(caught.victims()::contains).toList());
        return caught.friends().isEmpty()
                ? new Aimed(target, cell, worth, false)
                : new Aimed(target, cell, worth - caught.friends().stream().mapToDouble(measure::harm).sum(), true);
    }

    private static boolean isWithinRange(Outlook outlook, Spell spell, Combatant target) {
        return GridMath.distanceFt(outlook.self().position(), target.position()) <= spell.rangeFt();
    }
}
