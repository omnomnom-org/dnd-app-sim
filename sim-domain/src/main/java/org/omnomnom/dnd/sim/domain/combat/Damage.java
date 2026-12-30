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

    /** It with {@code amount} taken off: off the first component, and what that has not got off the next. No component comes below 0. */
    Damage less(int amount) {
        if (amount == 0) {
            return this;
        }
        List<Component> left = new ArrayList<>();
        int still = amount;
        for (Component component : components) {
            int off = Math.min(still, component.amount());
            left.add(new Component(component.type(), component.amount() - off));
            still -= off;
        }
        return new Damage(left, critical);
    }

    static final Damage NONE = new Damage(List.of(), false);

    /**
     * What comes at a creature that has saved against it, or failed to.
     *
     * @param halfOnSuccess a success halves it; else a success avoids it
     * @param evades the creature takes nothing where others take half, and half where others take it all (Evasion). Against damage
     *     that a success avoids that is nothing
     */
    Damage afterSave(boolean saved, boolean halfOnSuccess, boolean evades) {
        if (!halfOnSuccess) {
            return saved ? NONE : this;
        }
        if (evades) {
            return saved ? NONE : halved();
        }
        return saved ? halved() : this;
    }

    /** What is left of it on a successful save for half: half of each component, rounded down. */
    Damage halved() {
        List<Component> half = new ArrayList<>();
        components.forEach(component -> half.add(new Component(component.type(), component.amount() / 2)));
        return new Damage(half, critical);
    }
}
