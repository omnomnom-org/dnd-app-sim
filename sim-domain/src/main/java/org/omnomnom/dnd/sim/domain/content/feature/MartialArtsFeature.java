package org.omnomnom.dnd.sim.domain.content.feature;

import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.Feature;
import org.omnomnom.dnd.sim.domain.combat.ResourceIds;

/**
 * Martial Arts and Flurry of Blows (Monk): one free bonus-action unarmed strike each turn, or, when the monk can spare
 * a Focus point, Flurry of Blows for the strikes its level gives in place of that one. To avoid starving Stunning
 * Strike (which also costs Focus), the monk flurries only while it holds more than one point, keeping one in reserve.
 *
 * <p>The seed's text: "Bonus Unarmed Strike. You can make an Unarmed Strike as a Bonus Action." (Martial Arts);
 * "Flurry of Blows. You can expend 1 Focus Point to make two Unarmed Strikes as a Bonus Action." (Monk's Focus);
 * "You can expend 1 Focus Point to use Flurry of Blows and make three Unarmed Strikes with it instead of two."
 * (Heightened Focus). Either way they are the monk's Bonus Action, so there are none on a turn on which it "can take
 * either an action or a Bonus Action, not both": it keeps its action.
 */
public final class MartialArtsFeature implements Feature {

    private final int flurryStrikes;
    private int strikesThisTurn = 1;

    /** @param flurryStrikes the Unarmed Strikes a Flurry of Blows makes at the monk's level */
    public MartialArtsFeature(int flurryStrikes) {
        this.flurryStrikes = flurryStrikes;
    }

    @Override
    public String id() {
        return "martial-arts";
    }

    @Override
    public void onTurnStart(Combatant self) {
        if (self.hasOnlyOneOfActionAndBonusAction()) {
            strikesThisTurn = 0;
            return;
        }
        // Flurry if we can keep a point in reserve for Stunning Strike.
        boolean flurry = self.resourceCount(ResourceIds.FOCUS) > 1 && self.spendResource(ResourceIds.FOCUS, 1);
        strikesThisTurn = flurry ? flurryStrikes : 1;
    }

    @Override
    public int bonusAttackActions(Combatant self) {
        return strikesThisTurn;
    }
}
