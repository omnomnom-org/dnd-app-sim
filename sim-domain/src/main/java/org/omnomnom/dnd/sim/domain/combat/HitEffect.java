package org.omnomnom.dnd.sim.domain.combat;

import java.util.List;
import org.omnomnom.dnd.sim.domain.combat.spell.Spell;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.core.Size;

/**
 * A save-or-suffer effect a feature imposes on a target it hits. The encounter resolves the save against {@code dc}
 * and, on a failure, applies the condition, attributing it to the attacker for the control metric. It lasts until the
 * start of the attacker's next turn (Stunning Strike), unless a spell is cast with the hit, which says what a failure brings.
 *
 * @param onSuccess what the target has all the same when it makes the save, until the start of the attacker's next turn; each is
 *     an effect of its own
 * @param onFailure what a failed save of the spell cast with the hit brings (Ensnaring Strike); null for no such spell
 */
public record HitEffect(Ability save, int dc, Condition condition, List<Limits> onSuccess, OnFailure onFailure) {

    /**
     * @param spell the spell cast with the hit: the effect goes by its name, and lasts with the concentration on it
     * @param ending when the effect ends if nothing ends it before
     * @param limits what it does to its bearer beside the condition
     * @param advantageFrom creatures of this size and larger save with Advantage
     */
    public record OnFailure(Spell spell, Ending ending, Limits limits, Size advantageFrom) {}

    public HitEffect {
        onSuccess = List.copyOf(onSuccess);
    }

    /** One that lasts until the start of the attacker's next turn. */
    public HitEffect(Ability save, int dc, Condition condition, List<Limits> onSuccess) {
        this(save, dc, condition, onSuccess, null);
    }

    /** One that does nothing to a target that makes the save. */
    public HitEffect(Ability save, int dc, Condition condition) {
        this(save, dc, condition, List.of());
    }
}
