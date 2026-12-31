package org.omnomnom.dnd.sim.domain.combat;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.grid.GridMath;

/**
 * Read-only queries over an encounter's combatants. It wraps the encounter's live list rather than copying it, so it
 * always reflects the current state, and every result keeps the list's order (which seeded results depend on).
 *
 * <p>Whoever is asked for as "conscious" here is in the fight ({@link Combatant#isInTheFight}): a creature turned to stone for
 * good is among the fallen, and one that is away ({@link Combatant#isAway}) is among nobody, wherever its cell is.
 */
final class Roster {

    private static final int ADJACENT_FT = 5;

    private final List<Combatant> combatants;
    private final int cellFt;

    Roster(List<Combatant> combatants, int cellFt) {
        this.combatants = combatants;
        this.cellFt = cellFt;
    }

    /** Whether {@code of} holds for anybody. A loop and no stream, as {@link #those} is: every step of every walk asks. */
    boolean any(Predicate<Combatant> of) {
        for (Combatant c : combatants) {
            if (of.test(c)) {
                return true;
            }
        }
        return false;
    }

    /** Everybody that {@code of} holds for, in roster order. */
    private List<Combatant> those(Predicate<Combatant> of) {
        List<Combatant> out = new ArrayList<>(combatants.size());
        for (Combatant c : combatants) {
            if (of.test(c)) {
                out.add(c);
            }
        }
        return Collections.unmodifiableList(out);
    }

    /**
     * What {@code of} makes of the first conscious one on {@code self}'s side, itself included, that it makes something of; null when
     * it makes nothing of any. A loop that builds no list: the policy asks this of every save it weighs.
     */
    <T> T firstOfItsSide(Combatant self, Function<Combatant, T> of) {
        for (Combatant c : combatants) {
            if (c.side() == self.side() && c.isInTheFight()) {
                T found = of.apply(c);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    /** Whether that side has anybody left who stands, or will when it is back. */
    boolean anyStillStanding(Side side) {
        return any(c -> c.side() == side && c.isStillStanding());
    }

    /** Conscious combatants on the other side from {@code self}. */
    List<Combatant> consciousOpponents(Combatant self) {
        return those(c -> c.side() != self.side() && c.isInTheFight());
    }

    /** Those of the conscious opponents that {@code self} can turn on: not one that has charmed it. */
    List<Combatant> opponentsToFight(Combatant self) {
        return those(c -> c.side() != self.side() && c.isInTheFight() && !self.isCharmedBy(c));
    }

    /** Whether an opponent that has charmed {@code self} stands on the cell. */
    boolean hasCharmerOn(Cell cell, Combatant self) {
        return any(c -> c.side() != self.side() && c.position().equals(cell) && c.isInTheFight() && self.isCharmedBy(c));
    }

    /** Conscious combatants on {@code self}'s side, not counting {@code self}. */
    List<Combatant> consciousAllies(Combatant self) {
        return those(c -> c.side() == self.side() && c.isInTheFight() && c != self);
    }

    /** The conscious combatants on {@code self}'s side, {@code self} among them, in roster order. */
    List<Combatant> consciousSide(Combatant self) {
        return those(c -> c.side() == self.side() && c.isInTheFight());
    }

    /**
     * Allies of {@code self} that are not dead (a dying ally can still be healed) nor turned to stone for good (no heal brings
     * one back) nor away, not counting {@code self}.
     */
    List<Combatant> livingAllies(Combatant self) {
        return those(c -> c.side() == self.side() && c.isAlive() && !c.isStoneForGood() && !c.isAway() && c != self);
    }

    /** An ally of {@code attacker} (not itself) that can act ({@link Conditions#canAct}) is within 5 ft of {@code target}. */
    boolean hasAdjacentAlly(Combatant attacker, Combatant target) {
        return any(c -> c != attacker
                && c.side() == attacker.side()
                && GridMath.distanceFt(c.position(), target.position(), cellFt) <= ADJACENT_FT
                && Conditions.canAct(c));
    }

    /** An opponent of {@code creature} that is conscious, not Incapacitated and not Blinded is within 5 ft of it. */
    boolean hasWatchfulOpponentBeside(Combatant creature) {
        return any(c -> c.side() != creature.side()
                && GridMath.distanceFt(c.position(), creature.position(), cellFt) <= ADJACENT_FT
                && Conditions.canAct(c)
                && !c.hasCondition(Condition.BLINDED));
    }

    /**
     * The bonus a saving creature gets from allied auras (Aura of Protection): the best - non-stacking, never below
     * 0 - of what the features of every ally that can act grant at the target's distance. (The seed: "The aura is
     * inactive while you have the Incapacitated condition.") Which features answer and how far they reach is theirs to
     * decide; the engine only keeps the same-side, can-act and best-of rules. None reaches a creature that is away.
     */
    int auraSaveBonus(Combatant target) {
        if (target.isAway()) {
            return 0;
        }
        int best = 0;
        // Whether it can act is asked last, of the few that have something to give: the policy asks this of every save it weighs.
        for (Combatant p : combatants) {
            if (p.side() != target.side() || p.features().isEmpty()) {
                continue;
            }
            int distanceFt = GridMath.distanceFt(p.position(), target.position(), cellFt);
            for (Feature f : p.features()) {
                int bonus = f.allySaveBonus(p, target, distanceFt);
                if (bonus > best && Conditions.canAct(p)) {
                    best = bonus;
                }
            }
        }
        return best;
    }

    /**
     * Whether an ally keeps the condition from {@code target} where that stands (Aura of Courage), by the same rules as {@link #auraSaveBonus}:
     * one of its side, itself included, that can act and is near enough by what its feature says.
     */
    boolean wards(Combatant target, Condition condition) {
        return wards(target, target.position(), condition);
    }

    /** The same if it stood on {@code cell}. */
    boolean wards(Combatant target, Cell cell, Condition condition) {
        for (Combatant p : combatants) {
            if (p.side() == target.side() && p.mayWardAllies(condition) && wardsFrom(p, p == target ? cell : p.position(), cell, condition) && Conditions.canAct(p)) {
                return !target.isAway();
            }
        }
        return false;
    }

    /** Whether something of {@code p}, standing on {@code at}, keeps the condition from an ally on {@code cell}. */
    private boolean wardsFrom(Combatant p, Cell at, Cell cell, Condition condition) {
        for (Feature.WardsAllies f : p.featuresThatWardAllies()) {
            if (f.wardsAllies(p, GridMath.distanceFt(at, cell, cellFt)).contains(condition)) {
                return true;
            }
        }
        return false;
    }

    /** The creature of that id; empty when it is not in this fight. */
    Optional<Combatant> find(String id) {
        for (Combatant c : combatants) {
            if (c.id().equals(id)) {
                return Optional.of(c);
            }
        }
        return Optional.empty();
    }

    /** Whether the creature of that id is here and not dead. */
    boolean isThere(String id) {
        return find(id).filter(Roster::isHere).isPresent();
    }

    /** Whether the creature is on its cell: neither dead nor away. */
    static boolean isHere(Combatant c) {
        return !c.dead() && !c.isAway();
    }

    /** Whether nobody but {@code self} is on the cell, friend or foe and whatever state it is in. */
    boolean isFree(Cell cell, Combatant self) {
        return !any(c -> c != self && c.position().equals(cell) && isHere(c));
    }

    /** Visit every combatant in list order. */
    void forEach(Consumer<Combatant> action) {
        combatants.forEach(action);
    }
}
