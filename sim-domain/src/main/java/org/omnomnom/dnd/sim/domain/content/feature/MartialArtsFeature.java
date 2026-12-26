package org.omnomnom.dnd.sim.domain.content.feature;

import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.Feature;
import org.omnomnom.dnd.sim.domain.combat.ResourceIds;

/**
 * Martial Arts and Flurry of Blows (Monk): one free bonus-action unarmed strike each turn, or, when the monk can spare
 * a Focus point, Flurry of Blows for the strikes its level gives in place of that one. To avoid starving Stunning
 * Strike (which also costs Focus), the monk flurries only on a turn it begins with more than one point, keeping one in
 * reserve. It pays when it makes the first of the strikes, so a turn on which nobody comes in reach of one costs no point;
 * and if a save of the same turn has cost it the last point by then (Disciplined Survivor), that strike is the only one.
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
    /** The strikes of this turn are a Flurry of Blows, and none has been made, so its Focus Point is not spent yet. */
    private boolean flurryToPay;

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
        strikesThisTurn = strikesOnItsTurn(self);
        flurryToPay = mayFlurry(self);
    }

    @Override
    public int strikesOnItsTurn(Combatant self) {
        if (self.hasOnlyOneOfActionAndBonusAction()) {
            return 0;
        }
        return mayFlurry(self) ? flurryStrikes : 1;
    }

    private static boolean mayFlurry(Combatant self) {
        return !self.hasOnlyOneOfActionAndBonusAction() && self.resourceCount(ResourceIds.FOCUS) > 1;
    }

    @Override
    public int bonusAttackActions(Combatant self) {
        return strikesThisTurn;
    }

    @Override
    public int onBonusStrike(Combatant self) {
        boolean paid = !flurryToPay || self.spendResource(ResourceIds.FOCUS, 1);
        flurryToPay = false;
        return paid ? 0 : flurryStrikes - 1;
    }
}
