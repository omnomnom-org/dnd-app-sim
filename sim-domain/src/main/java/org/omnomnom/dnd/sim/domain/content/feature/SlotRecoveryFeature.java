package org.omnomnom.dnd.sim.domain.content.feature;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.Feature;
import org.omnomnom.dnd.sim.domain.combat.ResourceIds;

/**
 * Arcane Recovery (wizard) and, by the same rule, the second half of Natural Recovery (druid of the Circle of the Land, from
 * level 6). The seed, Arcane Recovery: "When you finish a Short Rest, you can choose expended spell slots to recover. The spell
 * slots can have a combined level equal to no more than half your Wizard level (round up), and none of the slots can be level 6
 * or higher. ... Once you use this feature, you can't do so again until you finish a Long Rest."
 *
 * <p>The caster picks the highest expended slot that fits first, then the next. As it can do so once a day, it holds the
 * feature until this pick comes to the full combined level, or until the day's last Short Rest, where it takes what the pick
 * is. So it may wait although smaller slots would make up the full amount: at level 11, where 6 levels can come back, with slots
 * of level 5, 4 and 2 expended the pick is the 5 alone, and it is held. The slot that Mage Armor took before the first fight is
 * not among those it can get back: the hero is built without it.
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
    public void onShortRest(Combatant self, boolean lastOfTheDay) {
        if (self.resourceCount(ResourceIds.SLOT_RECOVERY) == 0) {
            return;
        }
        List<Integer> back = levelsToGetBack(self);
        int combined = back.stream().mapToInt(Integer::intValue).sum();
        if (combined == combinedLevel || lastOfTheDay && combined > 0) {
            self.spendResource(ResourceIds.SLOT_RECOVERY);
            back.forEach(self::regainSlot);
        }
    }

    /** The levels of the slots it would get back now, the highest first. */
    private List<Integer> levelsToGetBack(Combatant self) {
        List<Integer> back = new ArrayList<>();
        int left = combinedLevel;
        for (int level = HIGHEST; level >= 1; level--) {
            int slots = Math.min(self.slotsExpended(level), left / level);
            back.addAll(Collections.nCopies(slots, level));
            left -= slots * level;
        }
        return back;
    }
}
