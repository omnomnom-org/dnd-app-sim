package org.omnomnom.dnd.sim.domain.combat;

import java.util.List;

/**
 * One thing a creature may do with a legendary action: make one attack, optionally after a move ("The dragon moves up
 * to half its Speed, and it makes one Rend attack"), or use an action that forces saving throws for damage from where
 * it stands. Legendary options that do anything else are not modelled.
 *
 * @param name the option's name in the stat block
 * @param attacks the profiles the attack may be made with; empty when the option is a save action
 * @param moveFt how far the creature may move before attacking, in feet (0 for none, and for a save action)
 * @param provokes whether that move provokes opportunity attacks (a teleport does not)
 * @param saveAction the save action the option uses in place of an attack, costing a legendary action; null when the
 *     option is an attack. If it has the name of one of the creature's own save actions, the two share their uses and
 *     the creatures immune to them
 * @param oncePerRound the option cannot be taken again until the start of the creature's own next turn
 */
public record LegendaryOption(
        String name, List<AttackProfile> attacks, int moveFt, boolean provokes, SaveAction saveAction, boolean oncePerRound) {

    public LegendaryOption {
        attacks = List.copyOf(attacks);
        if (attacks.isEmpty() == (saveAction == null)) {
            throw new IllegalArgumentException("a legendary option needs attack profiles or a save action, and not both");
        }
        if (saveAction != null && saveAction.cost() != SaveAction.Cost.LEGENDARY) {
            throw new IllegalArgumentException("the save action of a legendary option costs a legendary action");
        }
        if (saveAction != null && moveFt != 0) {
            throw new IllegalArgumentException("a legendary option that is a save action is used without a move");
        }
    }

    /** An option that makes one attack and may be taken any number of times a round. */
    public LegendaryOption(String name, List<AttackProfile> attacks, int moveFt, boolean provokes) {
        this(name, attacks, moveFt, provokes, null, false);
    }

    /** An option that uses {@code saveAction} from where the creature stands, under the action's own name. */
    public static LegendaryOption of(SaveAction saveAction, boolean oncePerRound) {
        return new LegendaryOption(saveAction.name(), List.of(), 0, false, saveAction, oncePerRound);
    }
}
