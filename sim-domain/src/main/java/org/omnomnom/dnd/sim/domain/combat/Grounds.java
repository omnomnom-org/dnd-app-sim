package org.omnomnom.dnd.sim.domain.combat;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.event.EventSink;
import org.omnomnom.dnd.sim.domain.combat.spell.Spell;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellKind;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Area;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.grid.Grid;

/**
 * The ground of one fight as it is now: the map with every {@link Ground} laid on it. The map is drawn anew only when one is
 * laid or lifted, so while none makes a cell Difficult Terrain it is the very map the fight began with.
 */
final class Grounds {

    private final Grid map;
    private final EventSink sink;
    /** In the order they were laid. */
    private final List<Ground> laid = new ArrayList<>();
    private Grid grid;
    private Map<Cell, Double> harm = Map.of();

    Grounds(Grid map, EventSink sink) {
        this.map = map;
        this.sink = sink;
        this.grid = map;
    }

    Grid grid() {
        return grid;
    }

    /**
     * The cells that hurt whoever travels into them or within them, each with the damage that coming onto it does on
     * average.
     */
    Map<Cell, Double> harm() {
        return harm;
    }

    void lay(Ground ground) {
        laid.add(ground);
        redraw();
        sink.accept(new CombatEvent.GroundLaid(ground.owner(), ground.name(), List.copyOf(ground.cells())));
    }

    /**
     * Lay the area of a spell about {@code aim} as ground of {@code owner} until {@code endsInRound}: Difficult Terrain, and hurtful
     * where the spell is of ground that hurts.
     */
    void sprout(String owner, Spell spell, Cell aim, int endsInRound) {
        Set<Cell> cells = Area.cells(spell.area(), aim, aim, map.cellFt()).stream()
                .filter(map::inBounds)
                .collect(Collectors.toCollection(LinkedHashSet::new));
        Ground.Harm hurts = spell.kind() instanceof SpellKind.HurtfulGround spikes
                ? new Ground.Harm(spikes.damagePer5Ft(), spikes.damageType())
                : null;
        lay(new Ground(owner, spell.name(), cells, true, hurts, endsInRound));
    }

    /** Lift whatever {@code owner} has laid. */
    void liftAllOf(String owner) {
        lift(ground -> ground.owner().equals(owner));
    }

    /**
     * Lift what {@code owner} has laid and is no longer good for in this round, as its turn starts. Returns whether anything was
     * lifted.
     */
    boolean liftSpent(String owner, int round) {
        return lift(ground -> ground.owner().equals(owner) && round >= ground.endsInRound());
    }

    private boolean lift(Predicate<Ground> which) {
        List<Ground> lifted = laid.stream().filter(which).toList();
        if (lifted.isEmpty()) {
            return false;
        }
        laid.removeAll(lifted);
        redraw();
        lifted.forEach(ground -> sink.accept(new CombatEvent.GroundLifted(ground.owner(), ground.name())));
        return true;
    }

    boolean anyOf(String owner) {
        return laid.stream().anyMatch(ground -> ground.owner().equals(owner));
    }

    /** The grounds that hurt whoever travels into {@code cell}: of each name the one that was laid first. */
    List<Ground> hurting(Cell cell) {
        return harm.containsKey(cell) ? firstOfEachName(cell) : List.of();
    }

    private List<Ground> firstOfEachName(Cell cell) {
        List<Ground> out = new ArrayList<>();
        Set<String> names = new LinkedHashSet<>();
        for (Ground ground : laid) {
            if (ground.damagePer5Ft() != null && ground.cells().contains(cell) && names.add(ground.name())) {
                out.add(ground);
            }
        }
        return out;
    }

    private void redraw() {
        Set<Cell> slow = new LinkedHashSet<>();
        Map<Cell, Double> dealt = new LinkedHashMap<>();
        for (Ground ground : laid) {
            if (ground.difficult()) {
                slow.addAll(ground.cells());
            }
            if (ground.damagePer5Ft() != null) {
                ground.cells().stream().filter(map::isPassable).forEach(cell -> dealt.computeIfAbsent(cell, this::averageOn));
            }
        }
        grid = map.withDifficult(slow);
        harm = Collections.unmodifiableMap(dealt);
    }

    /** What coming onto the cell does on average: a roll of each name for every 5 feet of it. */
    private double averageOn(Cell cell) {
        double total = 0;
        for (Ground ground : firstOfEachName(cell)) {
            Dice dice = ground.damagePer5Ft().dice();
            total += dice.count() * (dice.sides() + 1) / 2.0 + dice.bonus();
        }
        return total * (map.cellFt() / Ground.FEET_A_ROLL);
    }
}
