package org.omnomnom.dnd.sim.domain.combat;

import java.util.ArrayList;
import java.util.List;
import org.omnomnom.dnd.sim.domain.core.DamageType;

/**
 * Damage as it comes at a creature: as rolled and after any halving by a saving throw, before what the creature's own
 * defenses make of it.
 *
 * @param components an amount of each type, in the order they were rolled; two of them can have one type
 * @param critical it comes of a Critical Hit
 */
record Damage(List<Component> components, boolean critical) {

    record Component(DamageType type, int amount) {}

    Damage {
        components = List.copyOf(components);
    }

    static Damage of(DamageType type, int amount) {
        return new Damage(List.of(new Component(type, amount)), false);
    }

    /** What is left of it on a successful save for half: half of each component, rounded down. */
    Damage halved() {
        List<Component> half = new ArrayList<>();
        components.forEach(component -> half.add(new Component(component.type(), component.amount() / 2)));
        return new Damage(half, critical);
    }
}
