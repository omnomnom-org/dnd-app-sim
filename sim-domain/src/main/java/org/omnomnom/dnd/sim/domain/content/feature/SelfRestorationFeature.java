package org.omnomnom.dnd.sim.domain.content.feature;

import java.util.Set;
import org.omnomnom.dnd.sim.domain.combat.Feature;
import org.omnomnom.dnd.sim.domain.core.Condition;

/**
 * Self-Restoration (Monk, level 10+). The seed: "Through sheer force of will, you can remove one of the following conditions from
 * yourself at the end of each of your turns: Charmed, Frightened, or Poisoned." The other half, going without food and drink, is nothing
 * to a fight.
 */
public final class SelfRestorationFeature implements Feature {

    private static final Set<Condition> CONDITIONS = Set.of(Condition.CHARMED, Condition.FRIGHTENED, Condition.POISONED);

    @Override
    public String id() {
        return "self-restoration";
    }

    @Override
    public Set<Condition> removesOneAfterItsTurn() {
        return CONDITIONS;
    }
}
