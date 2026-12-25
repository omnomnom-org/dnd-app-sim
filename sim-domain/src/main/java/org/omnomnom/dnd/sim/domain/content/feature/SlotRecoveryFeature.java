package org.omnomnom.dnd.sim.domain.content.feature;

import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.Feature;
import org.omnomnom.dnd.sim.domain.combat.ResourceIds;

/**
 * Arcane Recovery (wizard) and, by the same rule, the second half of Natural Recovery (druid of the Circle of the Land, from
 * level 6). The seed, Arcane Recovery: "When you finish a Short Rest, you can choose expended spell slots to recover. The spell
 * slots can have a combined level equal to no more than half your Wizard level (round up), and none of the slots can be level 6
 * or higher. ... Once you use this feature, you can't do so again until you finish a Long Rest."
 *
 * <p>The caster does so at the first Short Rest at which a slot is expended, and takes back the highest that fits first, then
 * the next. What is left over of the combined level is lost, as the feature is used once. The slot that Mage Armor took before
 * the first fight is not among those it can get back: the hero is built without it.
 */
public final class SlotRecoveryFeature implements Feature {

    /** "none of the slots can be level 6 or higher" */
    private static final int HIGHEST = 5;

    private final int combinedLevel;

    /** @param level the caster's level in its class */
    public SlotRecoveryFeature(int level) {
        this.combinedLevel = (level + 1) / 2;
    }

    @Override
    public String id() {
        return ResourceIds.SLOT_RECOVERY;
    }

    @Override
    public void onShortRest(Combatant self) {
        if (self.resourceCount(ResourceIds.SLOT_RECOVERY) == 0) {
            return;
        }
        int left = combinedLevel;
        for (int level = HIGHEST; level >= 1; level--) {
            while (level <= left && self.regainSlot(level)) {
                left -= level;
            }
        }
        if (left < combinedLevel) {
            self.spendResource(ResourceIds.SLOT_RECOVERY);
        }
    }
}
