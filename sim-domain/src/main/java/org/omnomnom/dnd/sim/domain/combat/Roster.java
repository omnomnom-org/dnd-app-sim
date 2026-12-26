package org.omnomnom.dnd.sim.domain.combat;

import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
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

    /** Whether that side has anybody left who stands, or will when it is back. */
    boolean anyStillStanding(Side side) {
        return combatants.stream().anyMatch(c -> c.side() == side && c.isStillStanding());
    }

    /** Conscious combatants on the other side from {@code self}. */
    List<Combatant> consciousOpponents(Combatant self) {
        return combatants.stream().filter(c -> c.side() != self.side() && c.isInTheFight()).toList();
    }

    /** Those of the conscious opponents that {@code self} can turn on: not one that has charmed it. */
    List<Combatant> opponentsToFight(Combatant self) {
        return combatants.stream().filter(c -> c.side() != self.side() && c.isInTheFight() && !self.isCharmedBy(c)).toList();
    }

    /** Conscious combatants on {@code self}'s side, not counting {@code self}. */
    List<Combatant> consciousAllies(Combatant self) {
        return combatants.stream().filter(c -> c.side() == self.side() && c.isInTheFight() && c != self).toList();
    }

    /** The conscious combatants on {@code self}'s side, {@code self} among them, in roster order. */
    List<Combatant> consciousSide(Combatant self) {
        return combatants.stream().filter(c -> c.side() == self.side() && c.isInTheFight()).toList();
    }

    /** The opponents of {@code self} that lie at 0 Hit Points or are of stone, and are not dead, in roster order. */
    List<Combatant> fallenOpponents(Combatant self) {
        return combatants.stream().filter(c -> c.side() != self.side() && c.isAlive() && !c.isStillStanding() && !c.isAway()).toList();
    }

    /**
     * Allies of {@code self} that are not dead (a dying ally can still be healed) nor turned to stone for good (no heal brings
     * one back) nor away, not counting {@code self}.
     */
    List<Combatant> livingAllies(Combatant self) {
        return combatants.stream().filter(c -> c.side() == self.side() && c.isAlive() && !c.isStoneForGood() && !c.isAway() && c != self).toList();
    }

    /** An ally of {@code attacker} (not itself) that can act ({@link Conditions#canAct}) is within 5 ft of {@code target}. */
    boolean hasAdjacentAlly(Combatant attacker, Combatant target) {
        return combatants.stream()
                .anyMatch(c -> c != attacker
                        && c.side() == attacker.side()
                        && GridMath.distanceFt(c.position(), target.position(), cellFt) <= ADJACENT_FT
                        && Conditions.canAct(c));
    }

    /** An opponent of {@code creature} that is conscious, not Incapacitated and not Blinded is within 5 ft of it. */
    boolean hasWatchfulOpponentBeside(Combatant creature) {
        return combatants.stream()
                .anyMatch(c -> c.side() != creature.side()
                        && Conditions.canAct(c)
                        && !c.hasCondition(Condition.BLINDED)
                        && GridMath.distanceFt(c.position(), creature.position(), cellFt) <= ADJACENT_FT);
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
        for (Combatant p : combatants) {
            if (p.side() != target.side() || !Conditions.canAct(p)) {
                continue;
            }
            int distanceFt = GridMath.distanceFt(p.position(), target.position(), cellFt);
            for (Feature f : p.features()) {
                best = Math.max(best, f.allySaveBonus(p, target, distanceFt));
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
            if (p.side() == target.side() && wardsWithin(p, GridMath.distanceFt(p == target ? cell : p.position(), cell, cellFt), condition)
                    && Conditions.canAct(p)) {
                return !target.isAway();
            }
        }
        return false;
    }

    private static boolean wardsWithin(Combatant p, int distanceFt, Condition condition) {
        for (Feature f : p.features()) {
            if (f.wardsAllies(p, distanceFt).contains(condition)) {
                return true;
            }
        }
        return false;
    }

    /** The creature of that id; empty when it is not in this fight. */
    Optional<Combatant> find(String id) {
        return combatants.stream().filter(c -> c.id().equals(id)).findFirst();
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
        return combatants.stream().noneMatch(c -> c != self && c.position().equals(cell) && isHere(c));
    }

    /** Visit every combatant in list order. */
    void forEach(Consumer<Combatant> action) {
        combatants.forEach(action);
    }

    /** Conscious opponents of {@code self} within {@code radiusFt} of {@code origin}. */
    List<Combatant> consciousOpponentsWithin(Combatant self, Cell origin, int radiusFt) {
        return combatants.stream()
                .filter(c -> c.side() != self.side() && c.isInTheFight() && GridMath.distanceFt(origin, c.position(), cellFt) <= radiusFt)
                .toList();
    }
}
