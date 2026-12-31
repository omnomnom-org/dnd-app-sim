package org.omnomnom.dnd.sim.domain.content.feature;

import org.omnomnom.dnd.sim.domain.combat.AttackProfile;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.Feature;
import org.omnomnom.dnd.sim.domain.combat.OutgoingAttackMods;
import org.omnomnom.dnd.sim.domain.combat.ResourceIds;

/**
 * Precise Hunter (Ranger). The seed: "You have Advantage on attack rolls against the creature currently marked by your
 * Hunter's Mark."
 */
public final class PreciseHunterFeature implements Feature {

    @Override
    public String id() {
        return "precise-hunter";
    }

    @Override
    public OutgoingAttackMods outgoingAttack(Combatant self, Combatant target, AttackProfile weapon) {
        boolean marked = ResourceIds.HUNTERS_MARK.equals(self.concentratingOn()) && target.id().equals(self.markedTarget());
        return marked ? new OutgoingAttackMods(true, false, 0) : OutgoingAttackMods.NONE;
    }
}
