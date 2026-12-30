package org.omnomnom.dnd.sim.domain.combat;

import java.util.List;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.Condition;

/**
 * A save-or-suffer effect a feature imposes on a target it hits. The encounter resolves the save against {@code dc}
 * and, on a failure, applies the condition until the start of the attacker's next turn, attributing it to the attacker
 * for the control metric. That is how long the one feature with such an effect lasts, Stunning Strike.
 *
 * @param onSuccess what the target has all the same when it makes the save, until that moment as well; each is an effect of its own
 */
public record HitEffect(Ability save, int dc, Condition condition, List<Limits> onSuccess) {

    public HitEffect {
        onSuccess = List.copyOf(onSuccess);
    }

    /** One that does nothing to a target that makes the save. */
    public HitEffect(Ability save, int dc, Condition condition) {
        this(save, dc, condition, List.of());
    }
}
