package org.omnomnom.dnd.sim.domain.content.monster;

import java.util.List;
import java.util.Set;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.Feature;
import org.omnomnom.dnd.sim.domain.core.DamageType;

/**
 * Regeneration: the creature regains Hit Points at the start of each of its turns. A troll's stops for its next turn
 * once it takes Acid or Fire damage.
 *
 * <p>It works only while the creature stands. A creature at 0 Hit Points is out of the fight in this engine, so a
 * troll that has been dropped stays down: the stat block has it rise again unless it was burned, and the simulator
 * takes the burning as done.
 */
final class RegenerationFeature implements Feature {

    static final String ID = "regeneration";

    private final int amount;
    private final Set<DamageType> stoppedBy;
    private boolean stopped;

    RegenerationFeature(int amount, List<DamageType> stoppedBy) {
        this.amount = amount;
        this.stoppedBy = Set.copyOf(stoppedBy);
    }

    @Override
    public String id() {
        return ID;
    }

    @Override
    public void onDamageTaken(Combatant self, DamageType type, int dealt) {
        if (stoppedBy.contains(type)) {
            stopped = true;
        }
    }

    @Override
    public int startOfTurnHealing(Combatant self) {
        boolean works = !stopped;
        stopped = false;
        return works && self.isConscious() ? amount : 0;
    }
}
