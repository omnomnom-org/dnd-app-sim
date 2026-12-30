package org.omnomnom.dnd.sim.domain.content.feature;

import java.util.Optional;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.Feature;
import org.omnomnom.dnd.sim.domain.combat.SaveReroll;
import org.omnomnom.dnd.sim.domain.combat.SavingThrow;

/**
 * Countercharm (Bard, level 7+). The seed: "If you or a creature within 30 feet of you fails a saving throw against an effect that applies
 * the Charmed or Frightened condition, you can take a Reaction to cause the save to be rerolled, and the new roll has Advantage." The
 * bard does it for its own side.
 */
public final class CountercharmFeature implements Feature {

    private static final int RANGE_FT = 30;
    private static final Optional<SaveReroll> AGAIN = Optional.of(new SaveReroll("Countercharm", 0, true));

    @Override
    public String id() {
        return "countercharm";
    }

    @Override
    public Optional<SaveReroll> rerollsForAnAlly(Combatant self, SavingThrow save, int distanceFt) {
        return save.mindAtStake() && distanceFt <= RANGE_FT ? AGAIN : Optional.empty();
    }
}
