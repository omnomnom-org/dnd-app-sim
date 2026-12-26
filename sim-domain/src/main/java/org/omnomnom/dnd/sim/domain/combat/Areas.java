package org.omnomnom.dnd.sim.domain.combat;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;
import org.omnomnom.dnd.sim.domain.grid.Area;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.grid.Grid;

/**
 * Where an area may be placed and whom it then catches, for the save actions of a stat block and for the spells of a hero alike. It
 * catches whoever is there and not dead, on whichever side.
 */
final class Areas {

    private final FightContext ctx;

    Areas(FightContext ctx) {
        this.ctx = ctx;
    }

    /**
     * Whether {@code user} may aim the area at {@code aim} from where it stands: within its range, a sphere at a point of the ground
     * that is no wall, and at nobody who has charmed the user (an area aimed at somebody else may still catch that one).
     */
    boolean mayBeAimed(Combatant user, Area area, Cell aim) {
        Grid grid = ctx.grid();
        boolean isAPlace = !(area instanceof Area.Sphere) || grid.inBounds(aim) && !grid.isWall(aim);
        return isAPlace && area.canAim(user.position(), aim, grid.cellFt()) && !ctx.roster().hasCharmerOn(aim, user);
    }

    /**
     * Whom the area catches when {@code user} aims it at {@code aim} from {@code from}, of those that are open to what it does.
     */
    Caught caught(Combatant user, Area area, Cell from, Cell aim, Predicate<Combatant> isOpen) {
        int cellFt = ctx.grid().cellFt();
        return everybody(user, c -> area.covers(from, aim, c.position(), cellFt) && isOpen.test(c));
    }

    /** Everybody that is open to what an area of {@code user} does, wherever they stand. */
    Caught everybody(Combatant user, Predicate<Combatant> isOpen) {
        List<Combatant> there = new ArrayList<>();
        ctx.roster().forEach(c -> {
            if (Roster.isHere(c) && isOpen.test(c)) {
                there.add(c);
            }
        });
        return Caught.of(user, there);
    }
}
