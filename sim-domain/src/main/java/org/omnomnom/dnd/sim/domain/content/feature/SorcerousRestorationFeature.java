package org.omnomnom.dnd.sim.domain.content.feature;

import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.Feature;
import org.omnomnom.dnd.sim.domain.combat.ResourceIds;

/**
 * Sorcerous Restoration (sorcerer, level 5): "When you finish a Short Rest, you can regain expended Sorcery Points, but no more
 * than a number equal to half your Sorcerer level (round down). Once you use this feature, you can't do so again until you finish
 * a Long Rest." The sorcerer holds it until it has expended as many as it can regain, and uses it at the day's last Short Rest in
 * any case.
 */
public final class SorcerousRestorationFeature implements Feature {

    private final int points;

    /** @param level the sorcerer's level */
    public SorcerousRestorationFeature(int level) {
        this.points = level / 2;
    }

    @Override
    public String id() {
        return ResourceIds.SORCEROUS_RESTORATION;
    }

    @Override
    public void onShortRest(Combatant self, boolean lastOfTheDay) {
        int spent = self.resourceSpent(ResourceIds.SORCERY);
        boolean worthIt = spent >= points || lastOfTheDay && spent > 0;
        if (worthIt && self.spendResource(ResourceIds.SORCEROUS_RESTORATION)) {
            self.regainResource(ResourceIds.SORCERY, points);
        }
    }
}
