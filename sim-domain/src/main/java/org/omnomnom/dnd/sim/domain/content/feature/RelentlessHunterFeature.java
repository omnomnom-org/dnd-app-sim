package org.omnomnom.dnd.sim.domain.content.feature;

import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.Feature;
import org.omnomnom.dnd.sim.domain.combat.ResourceIds;

/**
 * Relentless Hunter (Ranger). The seed: "Taking damage can't break your Concentration on Hunter's Mark." Dropping to 0 Hit
 * Points or becoming Incapacitated still does.
 */
public final class RelentlessHunterFeature implements Feature {

    @Override
    public String id() {
        return "relentless-hunter";
    }

    @Override
    public boolean keepsConcentration(Combatant self, String spellId) {
        return ResourceIds.HUNTERS_MARK.equals(spellId);
    }
}
