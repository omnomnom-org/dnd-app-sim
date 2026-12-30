package org.omnomnom.dnd.sim.domain.ai;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.ToDoubleFunction;
import java.util.stream.DoubleStream;
import org.omnomnom.dnd.sim.domain.combat.Caught;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.Outlook;
import org.omnomnom.dnd.sim.domain.combat.spell.Spell;
import org.omnomnom.dnd.sim.domain.core.AskedOnce;
import org.omnomnom.dnd.sim.domain.grid.AtOnce;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.grid.GridMath;
import org.omnomnom.dnd.sim.domain.grid.Placings;

/**
 * Where a caster aims a spell with an area (Fireball), and what it expects of it. It takes what is best for both sides of aiming at whom it
 * goes for, at another opponent within the spell's range, or at any other point ({@link Placings}). Of equals, whom it goes for comes first
 * and the other point last. Where the opponents stand so that nothing can be worth more than aiming at the one it goes for, it looks no
 * further ({@link AtOnce}).
 *
 * <p>Whom the spell catches by where it is aimed does not hang on the slot it is cast from. So one of these stands for the spell in all the
 * slots that a caster weighs one after the other, and looks at that once. It is good for as long as nobody has moved or changed.
 */
final class AreaSpellTactics {

    private final Outlook outlook;
    private final Spell spell;
    private final List<Combatant> enemies;
    private final List<Catch> looked = new ArrayList<>();
    private Everybody everybody;

    /**
     * @param enemies the opponents that count
     */
    AreaSpellTactics(Outlook outlook, Spell spell, List<Combatant> enemies) {
        this.outlook = outlook;
        this.spell = spell;
        this.enemies = enemies;
    }

    /** What a spell with an area does to those it catches, as the policy weighs it. */
    interface Measure {

        /** What it is worth to catch this opponent. */
        double worth(Combatant opponent);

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

    /** Whom the spell catches when it is aimed at a cell: of the opponents those that count, and of the own side. */
    private record Catch(Combatant target, Cell cell, List<Combatant> opponents, List<Combatant> friends) {

        Aimed valued(Measure measure) {
            double value = 0;
            for (Combatant opponent : opponents) {
                value += measure.worth(opponent);
            }
            double harm = 0;
            for (Combatant friend : friends) {
                harm += measure.harm(friend);
            }
            return new Aimed(target, cell, value - harm, !friends.isEmpty());
        }
    }

    /** Whom it could catch at all, and all the ways to do so. */
    private record Everybody(List<Combatant> opponents, List<Combatant> friends, Placings placings) {

        Optional<Cell> bestPoint(Measure measure) {
            return placings.best(DoubleStream.concat(
                    opponents.stream().mapToDouble(measure::worth), friends.stream().mapToDouble(measure::harm)).toArray());
        }
    }

    /** A measure that is asked once of each creature. */
    private record Weighed(ToDoubleFunction<Combatant> worths, ToDoubleFunction<Combatant> harms) implements Measure {

        static Weighed once(Measure measure) {
            return new Weighed(new AskedOnce<>(measure::worth), new AskedOnce<>(measure::harm));
        }

        @Override
        public double worth(Combatant opponent) {
            return worths.applyAsDouble(opponent);
        }

        @Override
        public double harm(Combatant friend) {
            return harms.applyAsDouble(friend);
        }
    }

    /** The aim for a spell that would go to {@code target}. */
    Aimed best(Combatant target, Measure asked) {
        // Every aim below comes back to the same creatures, and nothing changes before one of them is chosen.
        Measure measure = Weighed.once(asked);
        Aimed best = at(target).valued(measure);
        // Another aim is taken only if it is worth more, and none is worth more than what it wins.
        double[] won = enemies.stream().mapToDouble(measure::worth).toArray();
        if (!mayWinMore(won, best.value())) {
            return best;
        }
        for (Combatant other : enemies) {
            if (other != target && isWithinRange(other)) {
                Aimed there = at(other).valued(measure);
                best = there.value() > best.value() ? there : best;
            }
        }
        // A point that is worth nothing is none.
        return mayWinMore(won, Math.max(best.value(), 0)) ? orAtAPoint(best, target, measure) : best;
    }

    /** Whether the spell may win more than {@code than} from here, wherever it is aimed. */
    private boolean mayWinMore(double[] won, double than) {
        return AtOnce.mayWinMore(spell.area(), outlook.self().position(), outlook.grid().cellFt(),
                enemies.stream().map(Combatant::position).toList(), won, than);
    }

    /** Aimed at whatever point is best from where the caster stands, if that is better. It goes for {@code target} if it catches that one there. */
    private Aimed orAtAPoint(Aimed best, Combatant target, Measure measure) {
        Optional<Cell> point = everybody().bestPoint(measure);
        if (point.isEmpty()) {
            return best;
        }
        Caught caught = outlook.caught(spell, point.get());
        Combatant goesFor = caught.victims().contains(target) ? target : caught.victims().getFirst();
        Aimed there = new Catch(goesFor, point.get(), thatCount(caught), caught.friends()).valued(measure);
        return there.value() > best.value() ? there : best;
    }

    private Everybody everybody() {
        if (everybody == null) {
            Caught open = outlook.openTo(spell);
            List<Combatant> opponents = thatCount(open);
            everybody = new Everybody(opponents, open.friends(), Placings.of(spell.area(), outlook.self().position(), outlook.grid(),
                    opponents.stream().map(Combatant::position).toList(), open.friends().stream().map(Combatant::position).toList()));
        }
        return everybody;
    }

    /** Whom it catches, aimed at the cell of {@code target}. */
    private Catch at(Combatant target) {
        for (Catch before : looked) {
            if (before.target() == target) {
                return before;
            }
        }
        Catch now = look(target);
        looked.add(now);
        return now;
    }

    /** A target that is too far away for a cone counts alone, as if the caster will walk up to it. */
    private Catch look(Combatant target) {
        Caught caught = outlook.caught(spell, target.position());
        List<Combatant> opponents = thatCount(caught);
        return opponents.isEmpty() && !isWithinRange(target)
                ? new Catch(target, target.position(), List.of(target), List.of())
                : new Catch(target, target.position(), opponents, caught.friends());
    }

    private List<Combatant> thatCount(Caught caught) {
        return enemies.containsAll(caught.victims()) ? caught.victims() : caught.victims().stream().filter(enemies::contains).toList();
    }

    private boolean isWithinRange(Combatant target) {
        return GridMath.distanceFt(outlook.self().position(), target.position()) <= spell.rangeFt();
    }
}
